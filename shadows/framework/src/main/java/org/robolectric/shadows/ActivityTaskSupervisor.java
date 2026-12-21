package org.robolectric.shadows;

import static android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK;
import static android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP;
import static android.content.Intent.FLAG_ACTIVITY_FORWARD_RESULT;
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
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build.VERSION_CODES;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.AndroidRuntimeException;
import android.view.Display;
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
import org.robolectric.shadow.api.Shadow;

/**
 * Manages tasks, launch modes, intent flags, and activity results for the app's own activities when
 * {@code robolectric.startRealActivities} is true.
 *
 * <p>Delegates task hierarchy storage, ordering, and visibility to {@link ActivityTaskContainer},
 * which matches the AOSP container model for the current API level.
 *
 * <p>Lifecycle transitions are posted to the main looper so {@code startActivity} and {@code
 * finish} do not re-enter the caller's lifecycle callback.
 */
final class ActivityTaskSupervisor {
  // ActivityInfo.LAUNCH_SINGLE_INSTANCE_PER_TASK was added in API 31.
  private static final int LAUNCH_SINGLE_INSTANCE_PER_TASK = 4;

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
      task =
          createTask(
              effectiveAffinity(activityInfo),
              component,
              activityInfo.launchMode == LAUNCH_SINGLE_INSTANCE,
              displayId);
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
          ActivityRecord toShow = topVisibleRecord();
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
      String affinity, ComponentName rootComponent, boolean singleInstance, int displayId) {
    Task task = new Task(nextTaskId++, affinity, rootComponent, singleInstance, displayId);
    container.addTask(task);
    return task;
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
    int targetDisplayId =
        sourceRecord != null ? sourceRecord.task.displayId : Display.DEFAULT_DISPLAY;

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
        || sourceRecord.activityInfo.launchMode == LAUNCH_SINGLE_INSTANCE) {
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

    if (isSingleInstance) {
      ActivityRecord existing = findActivityAcrossTasks(component);
      if (existing != null) {
        targetTask = existing.task;
        reuseRecord = existing;
      } else {
        targetTask = createTask(affinity, component, /* singleInstance= */ true, targetDisplayId);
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
            multipleTask ? null : findTaskByAffinity(affinity, sourceRecord, targetDisplayId);
        if (targetTask != null) {
          if (clearTask) {
            addTaskActivitiesTopDown(targetTask, toDestroy);
          }
        } else {
          targetTask =
              createTask(affinity, component, /* singleInstance= */ false, targetDisplayId);
        }
      }
    } else if (isSingleInstancePerTask) {
      targetTask = multipleTask ? null : findTaskByRoot(component);
      if (targetTask == null) {
        targetTask = createTask(affinity, component, /* singleInstance= */ false, targetDisplayId);
      } else {
        reuseRecord =
            applyTaskInternalFlags(
                targetTask, component, clearTask, clearTop, isSingleTop, reorderToFront, toDestroy);
      }
    } else if (newTask) {
      targetTask =
          multipleTask ? null : findTaskByAffinity(affinity, sourceRecord, targetDisplayId);
      if (targetTask == null) {
        targetTask = createTask(affinity, component, /* singleInstance= */ false, targetDisplayId);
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
    } else {
      targetTask = sourceRecord.task;
      reuseRecord =
          applyTaskInternalFlags(
              targetTask, component, clearTask, clearTop, isSingleTop, reorderToFront, toDestroy);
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

    if (previousTopResumed != null && !previousTopResumed.destroyed) {
      deactivateFocus(previousTopResumed);
      pauseRecord(previousTopResumed, userLeaving, /* deactivateFocus= */ false);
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
      finalizeCoveredRecord(previousTopResumed, reuseRecord, toDestroy);
      finalizeCoveredRecord(previousTargetTaskTop, reuseRecord, toDestroy);
      container.computeVisibility();
      reconcileVisibility(reuseRecord, toDestroy);
      destroyAll(toDestroy);
      return;
    }

    String className =
        activityInfo.targetActivity != null ? activityInfo.targetActivity : activityInfo.name;
    Activity activity = (Activity) Shadow.newInstanceOf(className);
    ActivityController<? extends Activity> controller;
    creatingInternally = true;
    try {
      controller = ActivityController.of(activity, intent, options);
    } finally {
      creatingInternally = false;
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
        container.computeVisibility();
        ActivityRecord nextTop = topVisibleRecord();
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

    finalizeCoveredRecord(previousTopResumed, newRecord, toDestroy);
    finalizeCoveredRecord(previousTargetTaskTop, newRecord, toDestroy);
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
      container.computeVisibility();
      ActivityRecord newTop = topVisibleRecord();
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
      }
    }
  }

  private void finalizeCoveredRecord(
      @Nullable ActivityRecord record,
      ActivityRecord currentForeground,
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
    } else {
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
  private ActivityRecord topVisibleRecord() {
    List<Task> all = container.allTasksBottomToTop();
    for (int i = all.size() - 1; i >= 0; i--) {
      Task task = all.get(i);
      if (!task.movedToBack) {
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
  private Task findTaskByAffinity(
      String affinity, @Nullable ActivityRecord sourceRecord, int displayId) {
    if (affinity.isEmpty()) {
      return null;
    }
    if (sourceRecord != null
        && !sourceRecord.task.singleInstance
        && sourceRecord.task.displayId == displayId
        && affinity.equals(sourceRecord.task.affinity)) {
      return sourceRecord.task;
    }
    List<Task> all = container.allTasksBottomToTop();
    for (int i = all.size() - 1; i >= 0; i--) {
      Task task = all.get(i);
      if (!task.singleInstance && task.displayId == displayId && affinity.equals(task.affinity)) {
        return task;
      }
    }
    return null;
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

  static final class Task {
    final int taskId;
    final String affinity;
    final ComponentName rootComponent;
    final boolean singleInstance;
    final int displayId;
    boolean visible = true;
    boolean movedToBack = false;
    final List<ActivityRecord> activities = new ArrayList<>();

    Task(
        int taskId,
        String affinity,
        ComponentName rootComponent,
        boolean singleInstance,
        int displayId) {
      this.taskId = taskId;
      this.affinity = affinity;
      this.rootComponent = rootComponent;
      this.singleInstance = singleInstance;
      this.displayId = displayId;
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
