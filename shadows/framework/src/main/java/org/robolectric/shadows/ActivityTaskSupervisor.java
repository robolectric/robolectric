package org.robolectric.shadows;

import static android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK;
import static android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP;
import static android.content.Intent.FLAG_ACTIVITY_FORWARD_RESULT;
import static android.content.Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT;
import static android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK;
import static android.content.Intent.FLAG_ACTIVITY_NEW_TASK;
import static android.content.Intent.FLAG_ACTIVITY_NO_HISTORY;
import static android.content.Intent.FLAG_ACTIVITY_NO_USER_ACTION;
import static android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT;
import static android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP;
import static android.content.pm.ActivityInfo.LAUNCH_SINGLE_INSTANCE;
import static android.content.pm.ActivityInfo.LAUNCH_SINGLE_TASK;
import static android.content.pm.ActivityInfo.LAUNCH_SINGLE_TOP;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.hardware.display.DisplayManagerGlobal;
import android.os.Build.VERSION_CODES;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.AndroidRuntimeException;
import android.util.DisplayMetrics;
import android.util.Rational;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.View;
import android.view.ViewRootImpl;
import android.view.WindowManager;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.internal.WindowConfigurations;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.reflector.ForType;

/**
 * Manages tasks, launch modes, intent flags, multi-window/multi-display state, PiP, and activity
 * results for the app's own activities when {@code robolectric.startRealActivities} is true.
 *
 * <p>Delegates task hierarchy storage, ordering, visibility, and split-screen grouping to {@link
 * ActivityTaskContainer}, which matches the AOSP container model for the current API level.
 *
 * <p>Lifecycle transitions are posted to the main looper so {@code startActivity} and {@code
 * finish} do not re-enter the caller's lifecycle callback.
 */
final class ActivityTaskSupervisor {
  // ActivityInfo.LAUNCH_SINGLE_INSTANCE_PER_TASK was added in API 31.
  private static final int LAUNCH_SINGLE_INSTANCE_PER_TASK = 4;

  // WindowConfiguration.WINDOWING_MODE_* constants (hidden APIs).
  private static final int WINDOWING_MODE_PINNED = 2;
  private static final int WINDOWING_MODE_FREEFORM = 5;
  private static final int WINDOWING_MODE_MULTI_WINDOW = 6;

  private static final int PIP_MARGIN_PX = 16;

  enum WindowingMode {
    FULLSCREEN,
    MULTI_WINDOW,
    FREEFORM,
    PINNED
  }

  static boolean isEnabled() {
    return Boolean.getBoolean("robolectric.startRealActivities");
  }

  static ActivityTaskSupervisor create() {
    return new ActivityTaskSupervisor();
  }

  private final ActivityTaskContainer container;
  private final Map<Activity, ActivityRecord> recordsByActivity = new IdentityHashMap<>();
  private final Map<ActivityController<?>, ActivityRecord> recordsByController =
      new IdentityHashMap<>();
  private int nextTaskId = 1;
  private int pendingLaunches = 0;
  private boolean creatingInternally = false;
  @Nullable private ActivityRecord pausedPreviousForeground = null;
  @Nullable private ActivityRecord topResumedRecord = null;

  ActivityTaskSupervisor() {
    this(ActivityTaskContainer.create());
  }

  ActivityTaskSupervisor(ActivityTaskContainer container) {
    this.container = container;
  }

  private static boolean saveInstanceStateBeforeStop() {
    return RuntimeEnvironment.getApiLevel() < VERSION_CODES.P;
  }

  boolean tryStartActivity(
      Context who,
      @Nullable Activity callingActivity,
      @Nullable String resultWho,
      Intent intent,
      int requestCode,
      @Nullable Bundle options) {
    Application app = RuntimeEnvironment.getApplication();
    if (app == null) {
      return false;
    }
    ResolveInfo resolveInfo = app.getPackageManager().resolveActivity(intent, 0);
    if (resolveInfo == null
        || resolveInfo.activityInfo == null
        || !app.getPackageName().equals(resolveInfo.activityInfo.packageName)) {
      return false;
    }
    if (requestCode >= 0 && (intent.getFlags() & FLAG_ACTIVITY_FORWARD_RESULT) != 0) {
      throw new AndroidRuntimeException("FORWARD_RESULT_FLAG used while also requesting a result");
    }
    Intent intentCopy = new Intent(intent);
    Bundle optionsCopy = options != null ? new Bundle(options) : null;
    ActivityInfo activityInfo = resolveInfo.activityInfo;
    ActivityRecord sourceRecord =
        callingActivity != null ? recordsByActivity.get(callingActivity) : null;
    ActivityRecord forwardedResultTo = null;
    String forwardedResultWho = null;
    int forwardedRequestCode = requestCode;
    if (requestCode >= 0) {
      forwardedResultTo = sourceRecord;
      forwardedResultWho = resultWho;
    } else if ((intentCopy.getFlags() & FLAG_ACTIVITY_FORWARD_RESULT) != 0
        && sourceRecord != null
        && sourceRecord.resultTo != null) {
      // Transfer synchronously so a trampoline finishing in onCreate does not send RESULT_CANCELED.
      forwardedResultTo = sourceRecord.resultTo;
      forwardedRequestCode = sourceRecord.requestCode;
      forwardedResultWho = sourceRecord.resultWho;
      sourceRecord.resultTo = null;
      sourceRecord.requestCode = -1;
      sourceRecord.resultWho = null;
    }
    ActivityRecord finalResultTo = forwardedResultTo;
    String finalResultWho = forwardedResultWho;
    int finalRequestCode = forwardedRequestCode;
    pendingLaunches++;
    mainHandler()
        .post(() -> {
          pendingLaunches--;
          performStartActivity(
              sourceRecord,
              finalResultTo,
              finalResultWho,
              finalRequestCode,
              activityInfo,
              intentCopy,
              optionsCopy);
        });
    return true;
  }

  void registerExternalActivity(ActivityController<?> controller) {
    if (creatingInternally) {
      return;
    }
    Activity activity = controller.get();
    ActivityRecord existing = recordsByController.get(controller);
    if (existing != null) {
      // ActivityController#recreate() reuses the controller for a new Activity instance.
      Iterator<Map.Entry<Activity, ActivityRecord>> it = recordsByActivity.entrySet().iterator();
      while (it.hasNext()) {
        if (it.next().getValue() == existing) {
          it.remove();
        }
      }
      recordsByActivity.put(activity, existing);
      if (existing.task.bounds != null && !existing.task.bounds.isEmpty()) {
        applyActivityBounds(activity, existing.task.bounds);
      }
      return;
    }

    Application app = RuntimeEnvironment.getApplication();
    ComponentName component =
        new ComponentName(app.getPackageName(), activity.getClass().getName());
    ActivityInfo activityInfo = resolveActivityInfo(app, component);
    int displayId = getActivityDisplayId(activity);
    Task topOnDisplay = container.topTaskOnDisplay(displayId);
    Task task;
    if (topOnDisplay == null
        || activityInfo.launchMode == LAUNCH_SINGLE_INSTANCE
        || topOnDisplay.singleInstance) {
      WindowingMode mode =
          activity.isInPictureInPictureMode()
              ? WindowingMode.PINNED
              : (activity.isInMultiWindowMode()
                  ? WindowingMode.MULTI_WINDOW
                  : WindowingMode.FULLSCREEN);
      task =
          createTask(
              effectiveAffinity(activityInfo),
              component,
              activityInfo.launchMode == LAUNCH_SINGLE_INSTANCE,
              displayId,
              mode,
              /* bounds= */ null);
      task.explicitMultiWindow = mode == WindowingMode.MULTI_WINDOW;
    } else {
      task = topOnDisplay;
    }
    ActivityRecord record =
        new ActivityRecord(controller, component, activityInfo, controller.getIntent(), task);
    record.noHistory = (activityInfo.flags & ActivityInfo.FLAG_NO_HISTORY) != 0;
    task.activities.add(record);
    recordsByActivity.put(activity, record);
    recordsByController.put(controller, record);
    topResumedRecord = record;
    if (task.bounds != null && !task.bounds.isEmpty()) {
      applyActivityBounds(activity, task.bounds);
    }
  }

  void onActivityDestroyed(Activity activity) {
    if (activity.isChangingConfigurations()) {
      return;
    }
    ActivityRecord record = recordsByActivity.get(activity);
    if (record == null) {
      return;
    }
    detachFromTaskAndMaps(record);
  }

  void finish(Activity activity) {
    ActivityRecord record = recordsByActivity.get(activity);
    if (record == null || record.finishing || record.destroyed) {
      return;
    }
    record.finishing = true;
    mainHandler().post(() -> performFinish(Collections.singletonList(record)));
  }

  void finishAffinity(Activity activity) {
    ActivityRecord record = recordsByActivity.get(activity);
    if (record == null || record.destroyed) {
      return;
    }
    String affinity = effectiveAffinity(record.activityInfo);
    List<ActivityRecord> toFinish = new ArrayList<>();
    int startIndex = record.task.activities.indexOf(record);
    if (startIndex < 0) {
      return;
    }
    for (int i = startIndex; i >= 0; i--) {
      ActivityRecord candidate = record.task.activities.get(i);
      if (i < startIndex
          && (affinity.isEmpty() || !affinity.equals(effectiveAffinity(candidate.activityInfo)))) {
        break;
      }
      candidate.finishing = true;
      reflector(ActivityReflector.class, candidate.activity()).setFinished(true);
      toFinish.add(candidate);
    }
    mainHandler().post(() -> performFinish(toFinish));
  }

  void finishAndRemoveTask(Activity activity) {
    ActivityRecord record = recordsByActivity.get(activity);
    if (record == null || record.destroyed) {
      return;
    }
    if (!record.task.isRoot(record)) {
      finish(activity);
      return;
    }
    List<ActivityRecord> toFinish = new ArrayList<>();
    for (int i = record.task.activities.size() - 1; i >= 0; i--) {
      ActivityRecord candidate = record.task.activities.get(i);
      candidate.finishing = true;
      reflector(ActivityReflector.class, candidate.activity()).setFinished(true);
      toFinish.add(candidate);
    }
    mainHandler().post(() -> performFinish(toFinish));
  }

  int getTaskId(Activity activity) {
    ActivityRecord record = recordsByActivity.get(activity);
    return record != null ? record.task.taskId : 0;
  }

  boolean isTaskRoot(Activity activity) {
    ActivityRecord record = recordsByActivity.get(activity);
    return record == null || record.task.isRoot(record);
  }

  boolean isTracked(Activity activity) {
    return recordsByActivity.containsKey(activity);
  }

  boolean isInMultiWindowMode(Activity activity) {
    ActivityRecord record = recordsByActivity.get(activity);
    return record != null && record.task.isInMultiWindowMode();
  }

  boolean isInPictureInPictureMode(Activity activity) {
    ActivityRecord record = recordsByActivity.get(activity);
    return record != null && record.task.isInPictureInPictureMode();
  }

  void setTaskMultiWindowMode(Activity activity, boolean inMultiWindow) {
    ActivityRecord record = recordsByActivity.get(activity);
    if (record == null) {
      return;
    }
    record.task.windowingMode =
        inMultiWindow ? WindowingMode.MULTI_WINDOW : WindowingMode.FULLSCREEN;
    record.task.explicitMultiWindow = inMultiWindow;
    if (!inMultiWindow) {
      record.task.bounds = null;
      applyTaskBounds(record.task, null);
    }
    for (ActivityRecord r : record.task.activities) {
      Shadow.<ShadowActivity>extract(r.activity()).updateMultiWindowState(inMultiWindow, false);
    }
  }

  void enterPictureInPictureMode(Activity activity) {
    ActivityRecord record = recordsByActivity.get(activity);
    if (record == null || record.destroyed || record.task.windowingMode == WindowingMode.PINNED) {
      return;
    }
    Task sourceTask = record.task;
    Object pipParams =
        RuntimeEnvironment.getApiLevel() >= VERSION_CODES.O
            ? Shadow.<ShadowActivity>extract(activity).getPictureInPictureParams()
            : null;
    Rect pipBounds = computePipBounds(sourceTask.displayId, pipParams);
    Task pipTask;
    if (sourceTask.activities.size() > 1) {
      sourceTask.activities.remove(record);
      pipTask =
          createTask(
              effectiveAffinity(record.activityInfo),
              record.component,
              /* singleInstance= */ false,
              sourceTask.displayId,
              WindowingMode.PINNED,
              pipBounds);
      record.task = pipTask;
      pipTask.activities.add(record);
    } else {
      sourceTask.windowingMode = WindowingMode.PINNED;
      sourceTask.bounds = pipBounds;
      pipTask = sourceTask;
    }
    Shadow.<ShadowActivity>extract(record.activity()).updateMultiWindowState(true, true);
    applyTaskBounds(pipTask, pipBounds);
    mainHandler()
        .post(() -> {
          if (record.destroyed) {
            return;
          }
          deactivateFocus(record);
          if (!container.isMultiResumeEnabled()) {
            pauseRecord(record, /* userLeaving= */ false, /* deactivateFocus= */ false);
          }
          Configuration pipConfig =
              computeConfigurationForBounds(record.activity(), pipTask.displayId, pipTask.bounds);
          dispatchMultiWindowModeChanged(record, true, pipConfig);
          dispatchPictureInPictureModeChanged(record, true, pipConfig);
          container.computeVisibility();
          ActivityRecord nextTop = topNonPinnedRecordOnDisplay(pipTask.displayId);
          if (nextTop != null && !nextTop.destroyed) {
            container.moveTaskToFront(nextTop.task);
            // Keep the PiP task visually above fullscreen tasks in list order.
            container.moveTaskToFront(pipTask);
            focusOrResumeRecord(nextTop, /* newIntent= */ null);
            topResumedRecord = nextTop;
          }
          reconcileVisibility(topResumedRecord, Collections.emptyList());
        });
  }

  boolean moveTaskToBack(Activity activity, boolean nonRoot) {
    ActivityRecord record = recordsByActivity.get(activity);
    if (record == null) {
      return false;
    }
    if (!nonRoot && !record.task.isRoot(record)) {
      return false;
    }
    Task taskToBack = record.task;
    taskToBack.movedToBack = true;
    container.sendTaskToBack(taskToBack);
    ActivityRecord toHide = taskToBack.top();
    mainHandler()
        .post(() -> {
          container.computeVisibility();
          if (toHide != null && !toHide.destroyed) {
            deactivateFocus(toHide);
            pauseRecord(toHide, /* userLeaving= */ false, /* deactivateFocus= */ false);
          }
          ActivityRecord toShow = topNonPinnedRecord();
          if (toShow != null
              && !toShow.destroyed
              && toShow != toHide
              && !toShow.task.movedToBack
              && toShow.task.visible) {
            focusOrResumeRecord(toShow, /* newIntent= */ null);
            topResumedRecord = toShow;
          }
          if (toHide != null && !toHide.destroyed && !toHide.task.visible) {
            stopRecord(toHide);
          }
          reconcileVisibility(topResumedRecord, Collections.emptyList());
        });
    return true;
  }

  private Task createTask(
      String affinity,
      ComponentName rootComponent,
      boolean singleInstance,
      int displayId,
      WindowingMode windowingMode,
      @Nullable Rect bounds) {
    Task task =
        new Task(nextTaskId++, affinity, rootComponent, singleInstance, displayId, windowingMode);
    if (bounds != null && !bounds.isEmpty()) {
      task.bounds = new Rect(bounds);
    }
    container.addTask(task);
    return task;
  }

  private void exitSplitScreenIfNeeded() {
    for (Task soleTask : container.exitSplitScreenIfNeeded()) {
      applyTaskBounds(soleTask, null);
      for (ActivityRecord r : soleTask.activities) {
        Shadow.<ShadowActivity>extract(r.activity()).updateMultiWindowState(false, false);
      }
      ActivityRecord top = soleTask.top();
      if (top != null && !top.destroyed) {
        Configuration newConfig =
            computeConfigurationForBounds(top.activity(), soleTask.displayId, /* bounds= */ null);
        dispatchMultiWindowModeChanged(top, false, newConfig);
      }
    }
  }

  private void performStartActivity(
      @Nullable ActivityRecord sourceRecord,
      @Nullable ActivityRecord resultTo,
      @Nullable String effectiveResultWho,
      int effectiveRequestCode,
      ActivityInfo activityInfo,
      Intent intent,
      @Nullable Bundle options) {
    ComponentName component = new ComponentName(activityInfo.packageName, activityInfo.name);
    String affinity = effectiveAffinity(activityInfo);
    int originalFlags = intent.getFlags();
    int flags = originalFlags;
    int launchMode = activityInfo.launchMode;

    int requestedDisplayId = Display.INVALID_DISPLAY;
    Rect launchBounds = null;
    int requestedWindowingMode = 0;
    if (options != null) {
      ActivityOptions activityOptions = ActivityOptions.fromBundle(options);
      if (RuntimeEnvironment.getApiLevel() >= VERSION_CODES.O) {
        int displayId = activityOptions.getLaunchDisplayId();
        if (displayId != Display.INVALID_DISPLAY && isDisplayPresent(displayId)) {
          requestedDisplayId = displayId;
        }
      }
      Rect rawBounds = activityOptions.getLaunchBounds();
      if (rawBounds != null && !rawBounds.isEmpty()) {
        launchBounds = new Rect(rawBounds);
      }
      if (RuntimeEnvironment.getApiLevel() >= VERSION_CODES.P) {
        requestedWindowingMode =
            reflector(ActivityOptionsReflector.class, activityOptions).getLaunchWindowingMode();
      }
    }

    int targetDisplayId =
        requestedDisplayId != Display.INVALID_DISPLAY
            ? requestedDisplayId
            : (sourceRecord != null ? sourceRecord.task.displayId : Display.DEFAULT_DISPLAY);
    boolean crossDisplay = sourceRecord != null && sourceRecord.task.displayId != targetDisplayId;
    boolean launchAdjacent = (flags & FLAG_ACTIVITY_LAUNCH_ADJACENT) != 0;

    boolean isSingleTop =
        launchMode == LAUNCH_SINGLE_TOP || (flags & FLAG_ACTIVITY_SINGLE_TOP) != 0;
    boolean isSingleTask = launchMode == LAUNCH_SINGLE_TASK;
    boolean isSingleInstance = launchMode == LAUNCH_SINGLE_INSTANCE;
    boolean isSingleInstancePerTask =
        container.supportsSingleInstancePerTask() && launchMode == LAUNCH_SINGLE_INSTANCE_PER_TASK;

    boolean cancelsResult =
        (originalFlags & FLAG_ACTIVITY_NEW_TASK) != 0
            || isSingleTask
            || isSingleInstance
            || isSingleInstancePerTask
            || (sourceRecord != null
                && sourceRecord.activityInfo.launchMode == LAUNCH_SINGLE_INSTANCE);

    if (isSingleTask
        || isSingleInstance
        || isSingleInstancePerTask
        || sourceRecord == null
        || sourceRecord.activityInfo.launchMode == LAUNCH_SINGLE_INSTANCE
        || crossDisplay
        || launchBounds != null) {
      flags |= FLAG_ACTIVITY_NEW_TASK;
    }

    boolean newTask = (flags & FLAG_ACTIVITY_NEW_TASK) != 0;
    boolean multipleTask = (flags & FLAG_ACTIVITY_MULTIPLE_TASK) != 0;
    boolean clearTask = newTask && (flags & FLAG_ACTIVITY_CLEAR_TASK) != 0;
    boolean clearTop = (flags & FLAG_ACTIVITY_CLEAR_TOP) != 0;
    boolean reorderToFront = (flags & FLAG_ACTIVITY_REORDER_TO_FRONT) != 0;
    boolean userLeaving = (flags & FLAG_ACTIVITY_NO_USER_ACTION) == 0;
    boolean noHistory =
        (flags & FLAG_ACTIVITY_NO_HISTORY) != 0
            || (activityInfo.flags & ActivityInfo.FLAG_NO_HISTORY) != 0;

    WindowingMode targetWindowingMode;
    if (launchBounds != null || requestedWindowingMode == WINDOWING_MODE_FREEFORM) {
      targetWindowingMode = WindowingMode.FREEFORM;
    } else if ((launchAdjacent && newTask)
        || requestedWindowingMode == WINDOWING_MODE_MULTI_WINDOW) {
      targetWindowingMode = WindowingMode.MULTI_WINDOW;
    } else if (requestedWindowingMode == WINDOWING_MODE_PINNED) {
      targetWindowingMode = WindowingMode.PINNED;
    } else {
      targetWindowingMode = WindowingMode.FULLSCREEN;
    }

    if (resultTo != null && cancelsResult) {
      PendingResult canceled =
          new PendingResult(
              effectiveResultWho, effectiveRequestCode, Activity.RESULT_CANCELED, null);
      deliverOrQueueResult(resultTo, canceled);
      resultTo = null;
      effectiveRequestCode = -1;
      effectiveResultWho = null;
    }

    ActivityRecord previousTopResumed = topResumedRecord;
    if (previousTopResumed == null || previousTopResumed.destroyed) {
      previousTopResumed = currentForegroundRecord();
    }
    if (previousTopResumed == null || previousTopResumed.destroyed) {
      previousTopResumed = pausedPreviousForeground;
    }

    Task targetTask;
    ActivityRecord reuseRecord = null;
    boolean deliverNewIntent = true;
    List<ActivityRecord> toDestroy = new ArrayList<>();
    Task excludeTask =
        (launchAdjacent && newTask && sourceRecord != null) ? sourceRecord.task : null;

    if (isSingleInstance) {
      ActivityRecord existing = findActivityAcrossTasks(component);
      if (existing != null) {
        targetTask = existing.task;
        reuseRecord = existing;
      } else {
        targetTask =
            createTask(
                affinity,
                component,
                /* singleInstance= */ true,
                targetDisplayId,
                targetWindowingMode,
                launchBounds);
      }
    } else if (isSingleTask) {
      ActivityRecord existing = findActivityAcrossTasks(component);
      if (existing != null) {
        targetTask = existing.task;
        if (clearTask) {
          addTaskActivitiesTopDown(targetTask, toDestroy);
        } else {
          addActivitiesAboveTopDown(targetTask, existing, toDestroy);
          reuseRecord = existing;
        }
      } else {
        targetTask =
            multipleTask
                ? null
                : findTaskByAffinity(
                    affinity,
                    sourceRecord,
                    targetDisplayId,
                    excludeTask,
                    targetWindowingMode,
                    launchBounds);
        if (targetTask != null) {
          if (clearTask) {
            addTaskActivitiesTopDown(targetTask, toDestroy);
          }
        } else {
          targetTask =
              createTask(
                  affinity,
                  component,
                  /* singleInstance= */ false,
                  targetDisplayId,
                  targetWindowingMode,
                  launchBounds);
        }
      }
    } else if (isSingleInstancePerTask) {
      targetTask = multipleTask ? null : findTaskByRoot(component);
      if (targetTask == null) {
        targetTask =
            createTask(
                affinity,
                component,
                /* singleInstance= */ false,
                targetDisplayId,
                targetWindowingMode,
                launchBounds);
      } else {
        reuseRecord =
            applyTaskInternalFlags(
                targetTask, component, clearTask, clearTop, isSingleTop, reorderToFront, toDestroy);
      }
    } else if (newTask) {
      ActivityRecord pinned = multipleTask ? null : findPinnedActivity(component);
      if (pinned != null) {
        targetTask = pinned.task;
        reuseRecord = pinned;
      } else {
        targetTask =
            multipleTask
                ? null
                : findTaskByAffinity(
                    affinity,
                    sourceRecord,
                    targetDisplayId,
                    excludeTask,
                    targetWindowingMode,
                    launchBounds);
        if (targetTask == null) {
          targetTask =
              createTask(
                  affinity,
                  component,
                  /* singleInstance= */ false,
                  targetDisplayId,
                  targetWindowingMode,
                  launchBounds);
        } else {
          Task topOnTargetDisplay = container.topTaskOnDisplay(targetDisplayId);
          boolean isBackgroundTask =
              (sourceRecord == null || targetTask != sourceRecord.task)
                  && targetTask != topOnTargetDisplay
                  && targetTask.rootComponent.equals(component);
          if (isBackgroundTask && !clearTask && !clearTop && !reorderToFront) {
            reuseRecord = targetTask.top();
            deliverNewIntent =
                isSingleTop && reuseRecord != null && reuseRecord.component.equals(component);
          } else {
            reuseRecord =
                applyTaskInternalFlags(
                    targetTask,
                    component,
                    clearTask,
                    clearTop,
                    isSingleTop,
                    reorderToFront,
                    toDestroy);
          }
        }
      }
    } else {
      targetTask = sourceRecord.task;
      reuseRecord =
          applyTaskInternalFlags(
              targetTask, component, clearTask, clearTop, isSingleTop, reorderToFront, toDestroy);
    }

    // Handle split-screen transition when launching adjacent from a task on the same display.
    if (launchAdjacent
        && newTask
        && sourceRecord != null
        && sourceRecord.task.displayId == targetDisplayId
        && targetTask != sourceRecord.task) {
      Rect[] splitBounds = computeSplitBounds(targetDisplayId);
      boolean sourceWasFullscreen = sourceRecord.task.windowingMode == WindowingMode.FULLSCREEN;
      boolean targetHadNoBounds =
          targetTask.windowingMode == WindowingMode.MULTI_WINDOW && targetTask.bounds == null;
      container.attachSplitScreenPair(sourceRecord.task, targetTask, targetDisplayId, splitBounds);
      if (sourceWasFullscreen) {
        applyTaskBounds(sourceRecord.task, sourceRecord.task.bounds);
        for (ActivityRecord r : sourceRecord.task.activities) {
          Shadow.<ShadowActivity>extract(r.activity()).updateMultiWindowState(true, false);
        }
        Configuration sourceConfig =
            computeConfigurationForBounds(
                sourceRecord.activity(), targetDisplayId, sourceRecord.task.bounds);
        dispatchMultiWindowModeChanged(sourceRecord, true, sourceConfig);
      }
      if (targetHadNoBounds) {
        applyTaskBounds(targetTask, targetTask.bounds);
      }
    }

    // Expanding a PiP activity restores its task to fullscreen.
    if (reuseRecord != null && reuseRecord.task.windowingMode == WindowingMode.PINNED) {
      Task expandingTask = reuseRecord.task;
      expandingTask.windowingMode = WindowingMode.FULLSCREEN;
      expandingTask.bounds = null;
      applyTaskBounds(expandingTask, null);
      for (ActivityRecord r : expandingTask.activities) {
        Shadow.<ShadowActivity>extract(r.activity()).updateMultiWindowState(false, false);
      }
      Configuration expandedConfig =
          computeConfigurationForBounds(
              reuseRecord.activity(), expandingTask.displayId, /* bounds= */ null);
      dispatchPictureInPictureModeChanged(reuseRecord, false, expandedConfig);
      dispatchMultiWindowModeChanged(reuseRecord, false, expandedConfig);
    }

    if (reuseRecord != null && reuseRecord == previousTopResumed) {
      pausedPreviousForeground = null;
      Stage stage = getStage(reuseRecord.activity());
      if (stage == Stage.RESUMED) {
        reuseRecord.controller.topActivityResumed(false);
        reuseRecord.controller.pause();
      } else if (stage == Stage.STOPPED) {
        reuseRecord.controller.restart();
      } else if (stage == Stage.CREATED || stage == Stage.RESTARTED) {
        reuseRecord.controller.start();
      }
      if (deliverNewIntent) {
        reuseRecord.intent = intent;
        reuseRecord.controller.newIntent(intent);
      }
      deliverPendingResults(reuseRecord);
      reuseRecord.controller.resume();
      reuseRecord.controller.postResume();
      attachWindowIfNeeded(reuseRecord.activity());
      if (stage != Stage.RESUMED) {
        dispatchWindowFocusChanged(reuseRecord.activity(), true);
      }
      reuseRecord.controller.topActivityResumed(true);
      topResumedRecord = reuseRecord;
      destroyAll(toDestroy);
      return;
    }

    ActivityRecord previousTargetTaskTop = targetTask.top();
    container.moveTaskToFront(targetTask);
    container.computeVisibility();
    boolean previousRemainsVisible =
        previousTopResumed != null
            && !previousTopResumed.destroyed
            && !toDestroy.contains(previousTopResumed)
            && previousTopResumed.task != targetTask
            && previousTopResumed.task.visible;

    if (previousTopResumed != null && !previousTopResumed.destroyed) {
      deactivateFocus(previousTopResumed);
      if (!previousRemainsVisible || !container.isMultiResumeEnabled()) {
        pauseRecord(previousTopResumed, userLeaving, /* deactivateFocus= */ false);
      }
    }
    if (previousTargetTaskTop != null
        && previousTargetTaskTop != previousTopResumed
        && !previousTargetTaskTop.destroyed
        && !toDestroy.contains(previousTargetTaskTop)) {
      pauseRecord(previousTargetTaskTop, userLeaving, /* deactivateFocus= */ false);
    }

    for (ActivityRecord record : toDestroy) {
      detachFromTaskAndMaps(record);
    }

    if (reuseRecord != null) {
      pausedPreviousForeground = null;
      resumeRecord(reuseRecord, deliverNewIntent ? intent : null);
      topResumedRecord = reuseRecord;
      finalizeCoveredRecord(previousTopResumed, reuseRecord, previousRemainsVisible, toDestroy);
      finalizeCoveredRecord(previousTargetTaskTop, reuseRecord, false, toDestroy);
      container.computeVisibility();
      reconcileVisibility(reuseRecord, toDestroy);
      destroyAll(toDestroy);
      return;
    }

    String className =
        activityInfo.targetActivity != null ? activityInfo.targetActivity : activityInfo.name;
    Activity activity = (Activity) Shadow.newInstanceOf(className);
    Bundle effectiveOptions = buildLaunchOptions(targetTask, options);
    ActivityController<? extends Activity> controller;
    creatingInternally = true;
    try {
      controller = ActivityController.of(activity, intent, effectiveOptions);
    } finally {
      creatingInternally = false;
    }
    Shadow.<ShadowActivity>extract(activity)
        .updateMultiWindowState(
            targetTask.isInMultiWindowMode(), targetTask.isInPictureInPictureMode());
    if (targetTask.bounds != null && !targetTask.bounds.isEmpty()) {
      applyActivityBounds(activity, targetTask.bounds);
    }
    ActivityRecord newRecord =
        new ActivityRecord(controller, component, activityInfo, intent, targetTask);
    newRecord.noHistory = noHistory;
    newRecord.resultTo = resultTo;
    newRecord.resultWho = effectiveResultWho;
    newRecord.requestCode = effectiveRequestCode;
    if (resultTo != null) {
      Shadow.<ShadowActivity>extract(activity).setCallingActivity(resultTo.component);
    }
    targetTask.activities.add(newRecord);
    recordsByActivity.put(activity, newRecord);
    recordsByController.put(controller, newRecord);

    controller.create();

    if (activity.isFinishing()) {
      queueResultIfNeeded(newRecord);
      detachFromTaskAndMaps(newRecord);
      destroyRecord(newRecord);
      destroyAll(toDestroy);
      if (pendingLaunches == 0) {
        pausedPreviousForeground = null;
        exitSplitScreenIfNeeded();
        container.computeVisibility();
        ActivityRecord nextTop = topNonPinnedRecord();
        if (nextTop != null && !nextTop.destroyed) {
          focusOrResumeRecord(nextTop, /* newIntent= */ null);
          topResumedRecord = nextTop;
        }
        reconcileVisibility(topResumedRecord, Collections.emptyList());
      } else {
        pausedPreviousForeground =
            previousTopResumed != null
                    && !previousTopResumed.destroyed
                    && !toDestroy.contains(previousTopResumed)
                ? previousTopResumed
                : null;
      }
      return;
    }

    pausedPreviousForeground = null;
    controller.start();
    controller.postCreate(null);
    controller.resume();
    controller.postResume();
    attachWindowIfNeeded(activity);
    dispatchWindowFocusChanged(activity, true);
    controller.topActivityResumed(true);
    topResumedRecord = newRecord;

    finalizeCoveredRecord(previousTopResumed, newRecord, previousRemainsVisible, toDestroy);
    finalizeCoveredRecord(previousTargetTaskTop, newRecord, false, toDestroy);
    container.computeVisibility();
    reconcileVisibility(newRecord, toDestroy);
    destroyAll(toDestroy);
  }

  @Nullable
  private ActivityRecord applyTaskInternalFlags(
      Task targetTask,
      ComponentName component,
      boolean clearTask,
      boolean clearTop,
      boolean isSingleTop,
      boolean reorderToFront,
      List<ActivityRecord> toDestroy) {
    if (clearTask) {
      addTaskActivitiesTopDown(targetTask, toDestroy);
      return null;
    }
    if (clearTop) {
      ActivityRecord existing = targetTask.findTopDown(component);
      if (existing != null) {
        addActivitiesAboveTopDown(targetTask, existing, toDestroy);
        if (isSingleTop) {
          return existing;
        }
        toDestroy.add(existing);
        return null;
      }
      return null;
    }
    if (isSingleTop && !targetTask.isEmpty() && targetTask.top().component.equals(component)) {
      return targetTask.top();
    }
    if (reorderToFront) {
      ActivityRecord existing = targetTask.findTopDown(component);
      if (existing != null) {
        targetTask.activities.remove(existing);
        targetTask.activities.add(existing);
        return existing;
      }
    }
    return null;
  }

  private void performFinish(List<ActivityRecord> requested) {
    List<ActivityRecord> toFinish = new ArrayList<>();
    for (ActivityRecord record : requested) {
      if (!record.destroyed && !toFinish.contains(record)) {
        toFinish.add(record);
      }
    }
    if (toFinish.isEmpty()) {
      return;
    }

    for (ActivityRecord record : toFinish) {
      queueResultIfNeeded(record);
    }

    ActivityRecord foreground = topResumedRecord;
    if (foreground == null || foreground.destroyed) {
      foreground = currentForegroundRecord();
    }
    if (foreground != null && toFinish.contains(foreground)) {
      deactivateFocus(foreground);
      pauseRecord(foreground, /* userLeaving= */ false, /* deactivateFocus= */ false);
    }

    for (ActivityRecord record : toFinish) {
      detachFromTaskAndMaps(record);
    }

    if (pendingLaunches == 0) {
      exitSplitScreenIfNeeded();
      container.computeVisibility();
      ActivityRecord newTop = topNonPinnedRecord();
      if (newTop != null && !newTop.destroyed) {
        focusOrResumeRecord(newTop, /* newIntent= */ null);
        topResumedRecord = newTop;
      }
      reconcileVisibility(topResumedRecord, Collections.emptyList());
    }

    destroyAll(toFinish);
  }

  private void reconcileVisibility(
      @Nullable ActivityRecord currentTopResumed, List<ActivityRecord> toDestroy) {
    for (Task task : new ArrayList<>(container.allTasksBottomToTop())) {
      ActivityRecord top = task.top();
      if (top == null || top.destroyed || toDestroy.contains(top) || top == currentTopResumed) {
        continue;
      }
      Stage stage = getStage(top.activity());
      if (!task.visible) {
        if (stage == Stage.RESUMED || stage == Stage.PAUSED || stage == Stage.STARTED) {
          stopRecord(top);
        }
      } else if (container.isMultiResumeEnabled()) {
        if (stage == Stage.STOPPED) {
          top.controller.restart();
          top.controller.resume();
          top.controller.postResume();
          attachWindowIfNeeded(top.activity());
        } else if (stage == Stage.PAUSED) {
          top.controller.resume();
          top.controller.postResume();
          attachWindowIfNeeded(top.activity());
        } else if (stage == Stage.CREATED || stage == Stage.RESTARTED) {
          top.controller.start();
          top.controller.resume();
          top.controller.postResume();
          attachWindowIfNeeded(top.activity());
        }
      } else {
        if (stage == Stage.RESUMED) {
          pauseRecord(top, /* userLeaving= */ false, /* deactivateFocus= */ false);
        } else if (stage == Stage.STOPPED) {
          top.controller.restart();
          top.controller.resume();
          attachWindowIfNeeded(top.activity());
          top.controller.pause();
        } else if (stage == Stage.CREATED || stage == Stage.RESTARTED) {
          top.controller.start();
          top.controller.resume();
          attachWindowIfNeeded(top.activity());
          top.controller.pause();
        }
      }
    }
  }

  private void finalizeCoveredRecord(
      @Nullable ActivityRecord record,
      ActivityRecord currentForeground,
      boolean remainsVisible,
      List<ActivityRecord> toDestroy) {
    if (record == null
        || record == currentForeground
        || record.destroyed
        || toDestroy.contains(record)) {
      return;
    }
    if (record.finishing || record.activity().isFinishing() || record.noHistory) {
      queueResultIfNeeded(record);
      detachFromTaskAndMaps(record);
      destroyRecord(record);
    } else if (!remainsVisible) {
      stopRecord(record);
    }
  }

  private void deactivateFocus(ActivityRecord record) {
    if (record == topResumedRecord) {
      topResumedRecord = null;
    }
    if (getStage(record.activity()) == Stage.RESUMED) {
      record.controller.topActivityResumed(false);
      dispatchWindowFocusChanged(record.activity(), false);
    }
  }

  private void pauseRecord(ActivityRecord record, boolean userLeaving, boolean deactivateFocus) {
    Stage stage = getStage(record.activity());
    if (stage == Stage.RESUMED) {
      if (deactivateFocus) {
        if (record == topResumedRecord) {
          topResumedRecord = null;
        }
        record.controller.topActivityResumed(false);
      }
      if (userLeaving) {
        record.controller.userLeaving();
      }
      if (deactivateFocus) {
        dispatchWindowFocusChanged(record.activity(), false);
      }
      record.controller.pause();
    }
  }

  private void stopRecord(ActivityRecord record) {
    Stage stage = getStage(record.activity());
    if (stage == Stage.RESUMED) {
      pauseRecord(record, /* userLeaving= */ false, /* deactivateFocus= */ true);
      stage = getStage(record.activity());
    }
    if (stage == Stage.PAUSED || stage == Stage.STARTED) {
      boolean shouldSaveState = !record.finishing && !record.activity().isFinishing();
      if (shouldSaveState && saveInstanceStateBeforeStop()) {
        record.controller.saveInstanceState(new Bundle());
      }
      record.controller.stop();
      if (shouldSaveState && !saveInstanceStateBeforeStop()) {
        record.controller.saveInstanceState(new Bundle());
      }
      if (reflector(ActivityReflector.class, record.activity()).getWindowAdded()) {
        record.activity().getWindow().getDecorView().setVisibility(View.INVISIBLE);
      }
    }
  }

  private void focusOrResumeRecord(ActivityRecord record, @Nullable Intent newIntent) {
    Stage stage = getStage(record.activity());
    if (stage == Stage.RESUMED && newIntent == null) {
      deliverPendingResults(record);
      attachWindowIfNeeded(record.activity());
      dispatchWindowFocusChanged(record.activity(), true);
      record.controller.topActivityResumed(true);
      return;
    }
    resumeRecord(record, newIntent);
  }

  private void resumeRecord(ActivityRecord record, @Nullable Intent newIntent) {
    Activity activity = record.activity();
    Stage stage = getStage(activity);
    if (stage == Stage.RESUMED && newIntent != null) {
      record.controller.pause();
    } else if (stage == Stage.STOPPED) {
      // ActivityController#restart() calls performRestart(start=true), which already calls onStart.
      record.controller.restart();
    } else if (stage == Stage.CREATED || stage == Stage.RESTARTED) {
      record.controller.start();
    }
    if (newIntent != null) {
      record.intent = newIntent;
      record.controller.newIntent(newIntent);
    }
    deliverPendingResults(record);
    record.controller.resume();
    record.controller.postResume();
    attachWindowIfNeeded(activity);
    dispatchWindowFocusChanged(activity, true);
    record.controller.topActivityResumed(true);
  }

  private void destroyAll(List<ActivityRecord> records) {
    for (ActivityRecord record : records) {
      destroyRecord(record);
    }
  }

  private void destroyRecord(ActivityRecord record) {
    Activity activity = record.activity();
    Stage stage = getStage(activity);
    if (stage == Stage.RESUMED) {
      if (record == topResumedRecord) {
        topResumedRecord = null;
      }
      record.controller.topActivityResumed(false);
      record.controller.pause();
      stage = Stage.PAUSED;
    }
    if (stage == Stage.PAUSED || stage == Stage.STARTED) {
      record.controller.stop();
    }
    detachFromTaskAndMaps(record);
    if (stage != Stage.DESTROYED) {
      record.controller.destroy();
    }
  }

  private void queueResultIfNeeded(ActivityRecord record) {
    if (record.resultTo == null || record.resultTo.destroyed) {
      return;
    }
    ShadowActivity shadowActivity = Shadow.extract(record.activity());
    PendingResult result =
        new PendingResult(
            record.resultWho,
            record.requestCode,
            shadowActivity.getResultCode(),
            shadowActivity.getResultIntent());
    record.resultTo.pendingResults.add(result);
    record.resultTo = null;
    record.requestCode = -1;
    record.resultWho = null;
  }

  private static void deliverOrQueueResult(ActivityRecord target, PendingResult result) {
    if (target.destroyed) {
      return;
    }
    Stage stage = getStage(target.activity());
    if (stage == Stage.RESUMED || stage == Stage.PAUSED) {
      Shadow.<ShadowActivity>extract(target.activity())
          .internalCallDispatchActivityResult(
              result.who, result.requestCode, result.resultCode, result.data);
    } else {
      target.pendingResults.add(result);
    }
  }

  private static void deliverPendingResults(ActivityRecord record) {
    if (record.pendingResults.isEmpty()) {
      return;
    }
    List<PendingResult> pending = new ArrayList<>(record.pendingResults);
    record.pendingResults.clear();
    ShadowActivity shadowActivity = Shadow.extract(record.activity());
    for (PendingResult result : pending) {
      shadowActivity.internalCallDispatchActivityResult(
          result.who, result.requestCode, result.resultCode, result.data);
    }
  }

  private void detachFromTaskAndMaps(ActivityRecord record) {
    record.destroyed = true;
    record.task.activities.remove(record);
    if (record.task.isEmpty()) {
      container.removeEmptyTask(record.task);
    }
    recordsByActivity.remove(record.activity());
    recordsByController.remove(record.controller);
    if (pausedPreviousForeground == record) {
      pausedPreviousForeground = null;
    }
    if (topResumedRecord == record) {
      topResumedRecord = null;
    }
  }

  @Nullable
  private ActivityRecord topRecord() {
    List<Task> all = container.allTasksBottomToTop();
    for (int i = all.size() - 1; i >= 0; i--) {
      ActivityRecord top = all.get(i).top();
      if (top != null) {
        return top;
      }
    }
    return null;
  }

  @Nullable
  private ActivityRecord topNonPinnedRecord() {
    List<Task> all = container.allTasksBottomToTop();
    for (int i = all.size() - 1; i >= 0; i--) {
      Task task = all.get(i);
      if (!task.movedToBack && task.windowingMode != WindowingMode.PINNED) {
        ActivityRecord top = task.top();
        if (top != null) {
          return top;
        }
      }
    }
    return null;
  }

  @Nullable
  private ActivityRecord topNonPinnedRecordOnDisplay(int displayId) {
    List<Task> all = container.allTasksBottomToTop();
    for (int i = all.size() - 1; i >= 0; i--) {
      Task task = all.get(i);
      if (task.displayId == displayId
          && !task.movedToBack
          && task.windowingMode != WindowingMode.PINNED) {
        ActivityRecord top = task.top();
        if (top != null) {
          return top;
        }
      }
    }
    return null;
  }

  @Nullable
  private ActivityRecord currentForegroundRecord() {
    ActivityRecord top = topRecord();
    if (top == null) {
      return null;
    }
    Stage stage = getStage(top.activity());
    return (stage == Stage.RESUMED || stage == Stage.PAUSED) ? top : null;
  }

  @Nullable
  private ActivityRecord findActivityAcrossTasks(ComponentName component) {
    List<Task> all = container.allTasksBottomToTop();
    for (int i = all.size() - 1; i >= 0; i--) {
      ActivityRecord found = all.get(i).findTopDown(component);
      if (found != null) {
        return found;
      }
    }
    return null;
  }

  @Nullable
  private ActivityRecord findPinnedActivity(ComponentName component) {
    List<Task> all = container.allTasksBottomToTop();
    for (int i = all.size() - 1; i >= 0; i--) {
      Task task = all.get(i);
      if (task.windowingMode == WindowingMode.PINNED) {
        ActivityRecord found = task.findTopDown(component);
        if (found != null) {
          return found;
        }
      }
    }
    return null;
  }

  @Nullable
  private Task findTaskByAffinity(
      String affinity,
      @Nullable ActivityRecord sourceRecord,
      int displayId,
      @Nullable Task excludeTask,
      WindowingMode targetWindowingMode,
      @Nullable Rect launchBounds) {
    if (affinity.isEmpty()) {
      return null;
    }
    if (sourceRecord != null
        && sourceRecord.task != excludeTask
        && !sourceRecord.task.singleInstance
        && sourceRecord.task.displayId == displayId
        && matchesWindowingMode(sourceRecord.task, targetWindowingMode, launchBounds)
        && affinity.equals(sourceRecord.task.affinity)) {
      return sourceRecord.task;
    }
    List<Task> all = container.allTasksBottomToTop();
    for (int i = all.size() - 1; i >= 0; i--) {
      Task task = all.get(i);
      if (task != excludeTask
          && !task.singleInstance
          && task.displayId == displayId
          && matchesWindowingMode(task, targetWindowingMode, launchBounds)
          && affinity.equals(task.affinity)) {
        return task;
      }
    }
    return null;
  }

  private static boolean matchesWindowingMode(
      Task task, WindowingMode targetMode, @Nullable Rect launchBounds) {
    if (targetMode == WindowingMode.FREEFORM) {
      if (task.windowingMode != WindowingMode.FREEFORM) {
        return false;
      }
      if (launchBounds != null) {
        return launchBounds.equals(task.bounds);
      }
    }
    return true;
  }

  @Nullable
  private Task findTaskByRoot(ComponentName rootComponent) {
    List<Task> all = container.allTasksBottomToTop();
    for (int i = all.size() - 1; i >= 0; i--) {
      Task task = all.get(i);
      if (rootComponent.equals(task.rootComponent)) {
        return task;
      }
    }
    return null;
  }

  private static void addTaskActivitiesTopDown(Task task, List<ActivityRecord> out) {
    for (int i = task.activities.size() - 1; i >= 0; i--) {
      out.add(task.activities.get(i));
    }
  }

  private static void addActivitiesAboveTopDown(
      Task task, ActivityRecord target, List<ActivityRecord> out) {
    int targetIndex = task.activities.indexOf(target);
    for (int i = task.activities.size() - 1; i > targetIndex; i--) {
      out.add(task.activities.get(i));
    }
  }

  private static ActivityInfo resolveActivityInfo(Application app, ComponentName component) {
    try {
      return app.getPackageManager().getActivityInfo(component, 0);
    } catch (PackageManager.NameNotFoundException e) {
      ActivityInfo info = new ActivityInfo();
      info.packageName = component.getPackageName();
      info.name = component.getClassName();
      return info;
    }
  }

  private static String effectiveAffinity(ActivityInfo activityInfo) {
    if (activityInfo.taskAffinity != null) {
      return activityInfo.taskAffinity;
    }
    if (activityInfo.applicationInfo != null && activityInfo.applicationInfo.taskAffinity != null) {
      return activityInfo.applicationInfo.taskAffinity;
    }
    return activityInfo.packageName != null ? activityInfo.packageName : "";
  }

  private static int getActivityDisplayId(Activity activity) {
    Display display = activity.getWindowManager().getDefaultDisplay();
    return display != null ? display.getDisplayId() : Display.DEFAULT_DISPLAY;
  }

  private static boolean isDisplayPresent(int displayId) {
    return DisplayManagerGlobal.getInstance().getDisplayInfo(displayId) != null;
  }

  @Nullable
  private static Rect[] computeSplitBounds(int displayId) {
    DisplayInfo displayInfo = DisplayManagerGlobal.getInstance().getDisplayInfo(displayId);
    if (displayInfo == null || displayInfo.logicalWidth <= 0 || displayInfo.logicalHeight <= 0) {
      return null;
    }
    if (displayInfo.logicalWidth >= displayInfo.logicalHeight) {
      int half = displayInfo.logicalWidth / 2;
      return new Rect[] {
        new Rect(0, 0, half, displayInfo.logicalHeight),
        new Rect(half, 0, displayInfo.logicalWidth, displayInfo.logicalHeight)
      };
    } else {
      int half = displayInfo.logicalHeight / 2;
      return new Rect[] {
        new Rect(0, 0, displayInfo.logicalWidth, half),
        new Rect(0, half, displayInfo.logicalWidth, displayInfo.logicalHeight)
      };
    }
  }

  @Nullable
  private static Rect computePipBounds(int displayId, @Nullable Object pipParams) {
    DisplayInfo displayInfo = DisplayManagerGlobal.getInstance().getDisplayInfo(displayId);
    if (displayInfo == null || displayInfo.logicalWidth <= 0 || displayInfo.logicalHeight <= 0) {
      return null;
    }
    float aspectRatio = 16f / 9f;
    if (pipParams != null) {
      Rational rational = ReflectionHelpers.getField(pipParams, "mAspectRatio");
      if (rational != null && rational.floatValue() > 0f) {
        aspectRatio = rational.floatValue();
      }
    }
    int pipWidth = Math.max(1, displayInfo.logicalWidth / 3);
    int pipHeight = Math.max(1, Math.round(pipWidth / aspectRatio));
    if (pipHeight > displayInfo.logicalHeight / 2) {
      pipHeight = Math.max(1, displayInfo.logicalHeight / 2);
      pipWidth = Math.max(1, Math.round(pipHeight * aspectRatio));
    }
    int right = Math.max(pipWidth, displayInfo.logicalWidth - PIP_MARGIN_PX);
    int bottom = Math.max(pipHeight, displayInfo.logicalHeight - PIP_MARGIN_PX);
    return new Rect(right - pipWidth, bottom - pipHeight, right, bottom);
  }

  private static Configuration computeConfigurationForBounds(
      Activity activity, int displayId, @Nullable Rect bounds) {
    Application app = RuntimeEnvironment.getApplication();
    Configuration appConfig = new Configuration(app.getResources().getConfiguration());
    Configuration newConfig;
    if (RuntimeEnvironment.getApiLevel() >= VERSION_CODES.O) {
      if (bounds != null && !bounds.isEmpty()) {
        newConfig = new Configuration(appConfig);
        Configuration override =
            WindowConfigurations.getWindowOverrideConfiguration(displayId, bounds);
        if (override != null) {
          newConfig.updateFrom(override);
        }
      } else {
        newConfig = WindowConfigurations.getDisplayConfiguration(displayId, appConfig);
      }
      if (activity.getBaseContext() != app.getBaseContext()) {
        DisplayMetrics metrics =
            WindowConfigurations.getDisplayMetrics(
                displayId, activity.getResources().getDisplayMetrics());
        activity.getResources().updateConfiguration(newConfig, metrics);
        reflector(ActivityReflector.class, activity).getCurrentConfig().setTo(newConfig);
      }
    } else {
      newConfig = appConfig;
    }
    return newConfig;
  }

  @Nullable
  private static Bundle buildLaunchOptions(Task targetTask, @Nullable Bundle originalOptions) {
    boolean hasBounds = targetTask.bounds != null && !targetTask.bounds.isEmpty();
    boolean needsDisplay =
        RuntimeEnvironment.getApiLevel() >= VERSION_CODES.O
            && targetTask.displayId != Display.DEFAULT_DISPLAY;
    if (!hasBounds && !needsDisplay) {
      return originalOptions;
    }
    ActivityOptions opts =
        originalOptions != null
            ? ActivityOptions.fromBundle(originalOptions)
            : ActivityOptions.makeBasic();
    if (needsDisplay && opts.getLaunchDisplayId() == Display.INVALID_DISPLAY) {
      opts.setLaunchDisplayId(targetTask.displayId);
    }
    if (hasBounds && (opts.getLaunchBounds() == null || opts.getLaunchBounds().isEmpty())) {
      opts.setLaunchBounds(new Rect(targetTask.bounds));
    }
    return opts.toBundle();
  }

  private static void applyTaskBounds(Task task, @Nullable Rect bounds) {
    for (ActivityRecord r : task.activities) {
      applyActivityBounds(r.activity(), bounds);
    }
  }

  private static void applyActivityBounds(Activity activity, @Nullable Rect bounds) {
    IBinder token = reflector(ActivityReflector.class, activity).getToken();
    if (token != null) {
      ShadowWindowManagerGlobal.setActivityBounds(token, bounds);
    }
  }

  private static void dispatchMultiWindowModeChanged(
      ActivityRecord record, boolean inMultiWindow, Configuration newConfig) {
    Activity activity = record.activity();
    if (RuntimeEnvironment.getApiLevel() >= VERSION_CODES.O) {
      reflector(ActivityMultiWindowReflector.class, activity)
          .dispatchMultiWindowModeChanged(inMultiWindow, new Configuration(newConfig));
    } else {
      reflector(ActivityMultiWindowReflector.class, activity)
          .dispatchMultiWindowModeChanged(inMultiWindow);
    }
  }

  private static void dispatchPictureInPictureModeChanged(
      ActivityRecord record, boolean inPip, Configuration newConfig) {
    Activity activity = record.activity();
    if (RuntimeEnvironment.getApiLevel() >= VERSION_CODES.O) {
      reflector(ActivityMultiWindowReflector.class, activity)
          .dispatchPictureInPictureModeChanged(inPip, new Configuration(newConfig));
    } else {
      reflector(ActivityMultiWindowReflector.class, activity)
          .dispatchPictureInPictureModeChanged(inPip);
    }
  }

  private static void attachWindowIfNeeded(Activity activity) {
    activity.getWindow().getAttributes().type = WindowManager.LayoutParams.TYPE_BASE_APPLICATION;
    ActivityReflector activityReflector = reflector(ActivityReflector.class, activity);
    activityReflector.setDecor(activity.getWindow().getDecorView());
    activityReflector.makeVisible();
  }

  private static void dispatchWindowFocusChanged(Activity activity, boolean hasFocus) {
    ViewRootImpl root = activity.getWindow().getDecorView().getViewRootImpl();
    if (root != null) {
      Shadow.<ShadowViewRootImpl>extract(root).callWindowFocusChanged(hasFocus);
    }
  }

  @Nullable
  private static Stage getStage(Activity activity) {
    try {
      return ActivityLifecycleMonitorRegistry.getInstance().getLifecycleStageOf(activity);
    } catch (IllegalStateException e) {
      return null;
    }
  }

  private static Handler mainHandler() {
    return new Handler(Looper.getMainLooper());
  }

  @ForType(ActivityOptions.class)
  private interface ActivityOptionsReflector {
    int getLaunchWindowingMode();
  }

  @ForType(Activity.class)
  private interface ActivityMultiWindowReflector {
    // <= N_MR1
    void dispatchMultiWindowModeChanged(boolean isInMultiWindowMode);

    void dispatchPictureInPictureModeChanged(boolean isInPictureInPictureMode);

    // >= O
    void dispatchMultiWindowModeChanged(boolean isInMultiWindowMode, Configuration newConfig);

    void dispatchPictureInPictureModeChanged(
        boolean isInPictureInPictureMode, Configuration newConfig);
  }

  static final class Task {
    final int taskId;
    final String affinity;
    final ComponentName rootComponent;
    final boolean singleInstance;
    final int displayId;
    WindowingMode windowingMode;
    @Nullable Rect bounds;
    boolean visible = true;
    boolean movedToBack = false;
    boolean explicitMultiWindow = false;
    final List<ActivityRecord> activities = new ArrayList<>();

    Task(
        int taskId,
        String affinity,
        ComponentName rootComponent,
        boolean singleInstance,
        int displayId,
        WindowingMode windowingMode) {
      this.taskId = taskId;
      this.affinity = affinity;
      this.rootComponent = rootComponent;
      this.singleInstance = singleInstance;
      this.displayId = displayId;
      this.windowingMode = windowingMode;
    }

    boolean isInMultiWindowMode() {
      return windowingMode != WindowingMode.FULLSCREEN;
    }

    boolean isInPictureInPictureMode() {
      return windowingMode == WindowingMode.PINNED;
    }

    boolean isEmpty() {
      return activities.isEmpty();
    }

    @Nullable
    ActivityRecord top() {
      return activities.isEmpty() ? null : activities.get(activities.size() - 1);
    }

    @Nullable
    ActivityRecord root() {
      return activities.isEmpty() ? null : activities.get(0);
    }

    boolean isRoot(ActivityRecord record) {
      return root() == record;
    }

    @Nullable
    ActivityRecord findTopDown(ComponentName component) {
      for (int i = activities.size() - 1; i >= 0; i--) {
        ActivityRecord record = activities.get(i);
        if (record.component.equals(component)) {
          return record;
        }
      }
      return null;
    }
  }

  private static final class ActivityRecord {
    final ActivityController<? extends Activity> controller;
    final ComponentName component;
    final ActivityInfo activityInfo;
    Intent intent;
    Task task;
    @Nullable ActivityRecord resultTo;
    @Nullable String resultWho;
    int requestCode = -1;
    boolean noHistory;
    boolean finishing;
    boolean destroyed;
    final List<PendingResult> pendingResults = new ArrayList<>();

    ActivityRecord(
        ActivityController<? extends Activity> controller,
        ComponentName component,
        ActivityInfo activityInfo,
        Intent intent,
        Task task) {
      this.controller = controller;
      this.component = component;
      this.activityInfo = activityInfo;
      this.intent = intent;
      this.task = task;
    }

    Activity activity() {
      return controller.get();
    }
  }

  private static final class PendingResult {
    @Nullable final String who;
    final int requestCode;
    final int resultCode;
    @Nullable final Intent data;

    PendingResult(@Nullable String who, int requestCode, int resultCode, @Nullable Intent data) {
      this.who = who;
      this.requestCode = requestCode;
      this.resultCode = resultCode;
      this.data = data;
    }
  }
}
