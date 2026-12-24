package org.robolectric.shadows;

import static android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK;
import static android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP;
import static android.content.Intent.FLAG_ACTIVITY_FORWARD_RESULT;
import static android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK;
import static android.content.Intent.FLAG_ACTIVITY_NEW_TASK;
import static android.content.Intent.FLAG_ACTIVITY_NO_HISTORY;
import static android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT;
import static android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP;
import static android.content.pm.ActivityInfo.LAUNCH_SINGLE_INSTANCE;
import static android.content.pm.ActivityInfo.LAUNCH_SINGLE_TASK;
import static android.content.pm.ActivityInfo.LAUNCH_SINGLE_TOP;
import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.S;
import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.os.Looper;
import android.util.AndroidRuntimeException;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.junit.rules.SetSystemPropertyRule;

@RunWith(AndroidJUnit4.class)
public class ActivityTaskSupervisorTest {
  @Rule public SetSystemPropertyRule setSystemPropertyRule = new SetSystemPropertyRule();

  private static final List<String> events = new ArrayList<>();
  private static final List<Activity> instances = new ArrayList<>();
  private static final List<String> receivedResults = new ArrayList<>();
  private static final List<Intent> receivedNewIntents = new ArrayList<>();
  private static Consumer<Activity> nextActivityAction;

  private Application app;

  @Before
  public void setUp() {
    setSystemPropertyRule.set("robolectric.startRealActivities", "true");
    app = ApplicationProvider.getApplicationContext();
    events.clear();
    instances.clear();
    receivedResults.clear();
    receivedNewIntents.clear();
    nextActivityAction = null;
    registerActivity(ActivityA.class, ActivityInfo.LAUNCH_MULTIPLE, null, 0);
    registerActivity(ActivityB.class, ActivityInfo.LAUNCH_MULTIPLE, null, 0);
    registerActivity(ActivityC.class, ActivityInfo.LAUNCH_MULTIPLE, null, 0);
    registerActivity(SingleTopActivity.class, LAUNCH_SINGLE_TOP, null, 0);
    registerActivity(SingleTaskActivity.class, LAUNCH_SINGLE_TASK, null, 0);
    registerActivity(SingleTaskOtherAffinityActivity.class, LAUNCH_SINGLE_TASK, "other.task", 0);
    registerActivity(SingleInstanceActivity.class, LAUNCH_SINGLE_INSTANCE, "single.instance", 0);
    registerActivity(
        SingleInstancePerTaskActivity.class, /* LAUNCH_SINGLE_INSTANCE_PER_TASK */
        4,
        "per.task",
        0);
    registerActivity(
        NoHistoryActivity.class, ActivityInfo.LAUNCH_MULTIPLE, null, ActivityInfo.FLAG_NO_HISTORY);
    registerActivity(TrampolineActivity.class, ActivityInfo.LAUNCH_MULTIPLE, null, 0);
    registerActivity(
        OtherAffinityActivity.class, ActivityInfo.LAUNCH_MULTIPLE, "other.affinity", 0);
  }

  private void registerActivity(
      Class<? extends Activity> activityClass, int launchMode, String taskAffinity, int flags) {
    ComponentName component = new ComponentName(app, activityClass);
    ActivityInfo info = shadowOf(app.getPackageManager()).addActivityIfNotPresent(component);
    info.launchMode = launchMode;
    info.taskAffinity = taskAffinity;
    info.flags |= flags;
  }

  private static void idle() {
    shadowOf(Looper.getMainLooper()).idle();
  }

  private static <T extends Activity> T lastInstanceOf(Class<T> activityClass) {
    for (int i = instances.size() - 1; i >= 0; i--) {
      if (activityClass.isInstance(instances.get(i))) {
        return activityClass.cast(instances.get(i));
      }
    }
    throw new AssertionError("No instance of " + activityClass.getSimpleName());
  }

  @Test
  public void disabledByDefault_onlyRecordsIntent() {
    setSystemPropertyRule.set("robolectric.startRealActivities", "false");
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    events.clear();

    a.startActivity(new Intent(a, ActivityB.class));
    idle();

    assertThat(events).isEmpty();
    assertThat(shadowOf(a).getNextStartedActivity().getComponent().getClassName())
        .isEqualTo(ActivityB.class.getName());
  }

  @Test
  public void startAndFinish_runsLifecycleAndRecordsIntent() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    assertThat(a.isTaskRoot()).isTrue();
    int taskId = a.getTaskId();
    assertThat(taskId).isGreaterThan(0);
    events.clear();

    a.startActivity(new Intent(a, ActivityB.class));
    idle();

    ActivityB b = lastInstanceOf(ActivityB.class);
    assertThat(b.getTaskId()).isEqualTo(taskId);
    assertThat(b.isTaskRoot()).isFalse();
    assertThat(shadowOf(a).getNextStartedActivity().getComponent().getClassName())
        .isEqualTo(ActivityB.class.getName());
    assertThat(lifecycleEvents())
        .containsExactly(
            "A:onUserLeaveHint", "A:onPause", "B:onCreate", "B:onStart", "B:onResume", "A:onStop")
        .inOrder();

    events.clear();
    b.finish();
    idle();

    assertThat(lifecycleEvents())
        .containsExactly(
            "B:onPause", "A:onRestart", "A:onStart", "A:onResume", "B:onStop", "B:onDestroy")
        .inOrder();
  }

  @Test
  public void trampoline_launchedFromContext_startsTargetAndFinishes() {
    nextActivityAction =
        trampoline -> {
          trampoline.startActivity(new Intent(trampoline, ActivityB.class));
          trampoline.finish();
        };

    app.startActivity(new Intent(app, TrampolineActivity.class).addFlags(FLAG_ACTIVITY_NEW_TASK));
    idle();

    ActivityB b = lastInstanceOf(ActivityB.class);
    assertThat(b.isTaskRoot()).isTrue();
    assertThat(lifecycleEvents())
        .containsExactly(
            "Trampoline:onCreate", "Trampoline:onDestroy", "B:onCreate", "B:onStart", "B:onResume")
        .inOrder();
  }

  @Test
  public void trampoline_launchedViaBuildActivitySetup_startsTargetAndFinishes() {
    nextActivityAction =
        trampoline -> {
          trampoline.startActivity(new Intent(trampoline, ActivityB.class));
          trampoline.finish();
        };

    Robolectric.buildActivity(TrampolineActivity.class).setup();
    idle();

    ActivityB b = lastInstanceOf(ActivityB.class);
    assertThat(b.isTaskRoot()).isTrue();
    assertThat(events).contains("Trampoline:onDestroy");
    assertThat(events).contains("B:onResume");
  }

  @Test
  public void trampoline_launchedViaStartActivitySync_startsTargetAndFinishes() {
    nextActivityAction =
        trampoline -> {
          trampoline.startActivity(new Intent(trampoline, ActivityB.class));
          trampoline.finish();
        };

    InstrumentationRegistry.getInstrumentation()
        .startActivitySync(
            new Intent(app, TrampolineActivity.class).addFlags(FLAG_ACTIVITY_NEW_TASK));
    idle();

    ActivityB b = lastInstanceOf(ActivityB.class);
    assertThat(b.isFinishing()).isFalse();
    assertThat(events).contains("Trampoline:onDestroy");
    assertThat(events).contains("B:onResume");
  }

  @Test
  public void trampoline_midStack_doesNotResumeCallerBeforeTarget() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    events.clear();
    nextActivityAction =
        trampoline -> {
          trampoline.startActivity(new Intent(trampoline, ActivityB.class));
          trampoline.finish();
        };

    a.startActivity(new Intent(a, TrampolineActivity.class));
    idle();

    assertThat(lifecycleEvents())
        .containsExactly(
            "A:onUserLeaveHint",
            "A:onPause",
            "Trampoline:onCreate",
            "Trampoline:onDestroy",
            "B:onCreate",
            "B:onStart",
            "B:onResume",
            "A:onStop")
        .inOrder();

    events.clear();
    lastInstanceOf(ActivityB.class).finish();
    idle();

    assertThat(lifecycleEvents())
        .containsExactly(
            "B:onPause", "A:onRestart", "A:onStart", "A:onResume", "B:onStop", "B:onDestroy")
        .inOrder();
  }

  @Test
  public void trampoline_forwardResult_deliversToOriginalCaller() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    nextActivityAction =
        trampoline -> {
          trampoline.startActivity(
              new Intent(trampoline, ActivityB.class).addFlags(FLAG_ACTIVITY_FORWARD_RESULT));
          trampoline.finish();
        };

    a.startActivityForResult(new Intent(a, TrampolineActivity.class), 42);
    idle();

    ActivityB b = lastInstanceOf(ActivityB.class);
    assertThat(b.getCallingActivity()).isEqualTo(new ComponentName(app, ActivityA.class));
    b.setResult(Activity.RESULT_OK, new Intent().putExtra("k", "v"));
    b.finish();
    idle();

    assertThat(receivedResults).containsExactly("A:42:-1:v");
  }

  @Test
  public void singleTop_topMatchDeliversNewIntent_nonTopCreatesNewInstance() {
    SingleTopActivity first = Robolectric.buildActivity(SingleTopActivity.class).setup().get();
    events.clear();

    first.startActivity(new Intent(first, SingleTopActivity.class).putExtra("n", 1));
    idle();

    assertThat(lifecycleEvents())
        .containsExactly("SingleTop:onPause", "SingleTop:onNewIntent", "SingleTop:onResume")
        .inOrder();
    assertThat(receivedNewIntents).hasSize(1);
    assertThat(receivedNewIntents.get(0).getIntExtra("n", -1)).isEqualTo(1);
    assertThat(instances).hasSize(1);

    first.startActivity(new Intent(first, ActivityA.class));
    idle();
    ActivityA a = lastInstanceOf(ActivityA.class);

    a.startActivity(new Intent(a, SingleTopActivity.class));
    idle();
    assertThat(instances).hasSize(3);
    assertThat(lastInstanceOf(SingleTopActivity.class)).isNotSameInstanceAs(first);

    // FLAG_ACTIVITY_SINGLE_TOP on standard activity when on top.
    SingleTopActivity top = lastInstanceOf(SingleTopActivity.class);
    top.startActivity(new Intent(top, ActivityB.class));
    idle();
    ActivityB b = lastInstanceOf(ActivityB.class);
    receivedNewIntents.clear();
    events.clear();

    b.startActivity(
        new Intent(b, ActivityB.class).addFlags(FLAG_ACTIVITY_SINGLE_TOP).putExtra("n", 2));
    idle();
    assertThat(lifecycleEvents())
        .containsExactly("B:onPause", "B:onNewIntent", "B:onResume")
        .inOrder();
    assertThat(receivedNewIntents.get(0).getIntExtra("n", -1)).isEqualTo(2);
  }

  @Test
  public void singleTask_relaunchDeepLink_clearsAboveAndDeliversNewIntent() {
    SingleTaskActivity root = Robolectric.buildActivity(SingleTaskActivity.class).setup().get();
    root.startActivity(new Intent(root, ActivityA.class));
    idle();
    ActivityA a = lastInstanceOf(ActivityA.class);
    a.startActivity(new Intent(a, ActivityB.class));
    idle();
    events.clear();

    app.startActivity(
        new Intent(app, SingleTaskActivity.class)
            .addFlags(FLAG_ACTIVITY_NEW_TASK)
            .putExtra("deep", "link"));
    idle();

    assertThat(receivedNewIntents).hasSize(1);
    assertThat(receivedNewIntents.get(0).getStringExtra("deep")).isEqualTo("link");
    assertThat(lastInstanceOf(SingleTaskActivity.class)).isSameInstanceAs(root);
    assertThat(lifecycleEvents())
        .containsExactly(
            "B:onUserLeaveHint",
            "B:onPause",
            "SingleTask:onRestart",
            "SingleTask:onStart",
            "SingleTask:onNewIntent",
            "SingleTask:onResume",
            "B:onStop",
            "B:onDestroy",
            "A:onDestroy")
        .inOrder();
  }

  @Test
  public void singleTask_differentAffinity_usesSeparateTaskAndReturnsOnFinish() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    int taskA = a.getTaskId();

    a.startActivity(new Intent(a, SingleTaskOtherAffinityActivity.class));
    idle();

    SingleTaskOtherAffinityActivity other = lastInstanceOf(SingleTaskOtherAffinityActivity.class);
    assertThat(other.getTaskId()).isNotEqualTo(taskA);
    assertThat(other.isTaskRoot()).isTrue();

    other.startActivity(new Intent(other, SingleTaskActivity.class));
    idle();
    SingleTaskActivity st = lastInstanceOf(SingleTaskActivity.class);
    assertThat(st.getTaskId()).isEqualTo(taskA);

    // Relaunching SingleTaskOtherAffinityActivity brings its task back to front.
    receivedNewIntents.clear();
    st.startActivity(new Intent(st, SingleTaskOtherAffinityActivity.class));
    idle();
    assertThat(receivedNewIntents).hasSize(1);

    // Finishing it returns to taskA (SingleTaskActivity).
    events.clear();
    other.finish();
    idle();
    assertThat(events).contains("SingleTask:onResume");
    assertThat(events).contains("SingleTaskOtherAffinity:onDestroy");
  }

  @Test
  public void singleInstance_runsInOwnTaskAndRelaunchBringsToFront() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    int taskA = a.getTaskId();

    a.startActivity(new Intent(a, SingleInstanceActivity.class));
    idle();
    SingleInstanceActivity single = lastInstanceOf(SingleInstanceActivity.class);
    assertThat(single.getTaskId()).isNotEqualTo(taskA);
    assertThat(single.isTaskRoot()).isTrue();

    single.startActivity(new Intent(single, ActivityB.class));
    idle();
    ActivityB b = lastInstanceOf(ActivityB.class);
    assertThat(b.getTaskId()).isNotEqualTo(single.getTaskId());

    receivedNewIntents.clear();
    b.startActivity(new Intent(b, SingleInstanceActivity.class));
    idle();
    assertThat(receivedNewIntents).hasSize(1);
    assertThat(lastInstanceOf(SingleInstanceActivity.class)).isSameInstanceAs(single);
  }

  @Test
  public void clearTop_withoutSingleTop_recreatesTarget() {
    ActivityA firstA = Robolectric.buildActivity(ActivityA.class).setup().get();
    firstA.startActivity(new Intent(firstA, ActivityB.class));
    idle();
    ActivityB b = lastInstanceOf(ActivityB.class);
    b.startActivity(new Intent(b, ActivityC.class));
    idle();
    events.clear();

    lastInstanceOf(ActivityC.class)
        .startActivity(new Intent(app, ActivityA.class).addFlags(FLAG_ACTIVITY_CLEAR_TOP));
    idle();

    ActivityA secondA = lastInstanceOf(ActivityA.class);
    assertThat(secondA).isNotSameInstanceAs(firstA);
    assertThat(secondA.isTaskRoot()).isTrue();
    assertThat(events).contains("C:onDestroy");
    assertThat(events).contains("B:onDestroy");
    assertThat(events).contains("A:onDestroy");
    assertThat(events).contains("A:onCreate");
    assertThat(events).contains("A:onResume");
  }

  @Test
  public void clearTop_withSingleTop_reusesTargetAndDeliversNewIntent() {
    ActivityA firstA = Robolectric.buildActivity(ActivityA.class).setup().get();
    firstA.startActivity(new Intent(firstA, ActivityB.class));
    idle();
    lastInstanceOf(ActivityB.class).startActivity(new Intent(app, ActivityC.class));
    idle();
    events.clear();

    lastInstanceOf(ActivityC.class)
        .startActivity(
            new Intent(app, ActivityA.class)
                .addFlags(FLAG_ACTIVITY_CLEAR_TOP | FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("reused", true));
    idle();

    assertThat(lastInstanceOf(ActivityA.class)).isSameInstanceAs(firstA);
    assertThat(receivedNewIntents).hasSize(1);
    assertThat(receivedNewIntents.get(0).getBooleanExtra("reused", false)).isTrue();
    assertThat(events).contains("C:onDestroy");
    assertThat(events).contains("B:onDestroy");
    assertThat(events).doesNotContain("A:onDestroy");
  }

  @Test
  public void clearTop_targetNotInTask_launchesNewInstance() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    events.clear();

    a.startActivity(new Intent(a, ActivityB.class).addFlags(FLAG_ACTIVITY_CLEAR_TOP));
    idle();

    assertThat(events).contains("B:onCreate");
    assertThat(events).contains("B:onResume");
    assertThat(lastInstanceOf(ActivityB.class).isTaskRoot()).isFalse();
  }

  @Test
  public void newTaskClearTask_destroysAllAndLaunchesNewRoot() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    a.startActivity(new Intent(a, ActivityB.class));
    idle();
    events.clear();

    lastInstanceOf(ActivityB.class)
        .startActivity(
            new Intent(app, ActivityC.class)
                .addFlags(FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK));
    idle();

    ActivityC c = lastInstanceOf(ActivityC.class);
    assertThat(c.isTaskRoot()).isTrue();
    assertThat(events).contains("A:onDestroy");
    assertThat(events).contains("B:onDestroy");
    assertThat(events).contains("C:onResume");
  }

  @Test
  public void reorderToFront_movesExistingToTopWithoutDestroyingOthers() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    a.startActivity(new Intent(a, ActivityB.class));
    idle();
    ActivityB b = lastInstanceOf(ActivityB.class);
    b.startActivity(new Intent(b, ActivityC.class));
    idle();
    events.clear();

    lastInstanceOf(ActivityC.class)
        .startActivity(new Intent(app, ActivityA.class).addFlags(FLAG_ACTIVITY_REORDER_TO_FRONT));
    idle();

    assertThat(receivedNewIntents).hasSize(1);
    assertThat(events).doesNotContain("B:onDestroy");
    assertThat(events).doesNotContain("C:onDestroy");
    assertThat(events).contains("A:onNewIntent");

    events.clear();
    a.finish();
    idle();
    assertThat(events).contains("C:onResume");
  }

  @Test
  public void noHistory_flagAndManifestAttribute_destroyWhenCovered() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();

    a.startActivity(new Intent(a, ActivityB.class).addFlags(FLAG_ACTIVITY_NO_HISTORY));
    idle();
    ActivityB b = lastInstanceOf(ActivityB.class);
    events.clear();

    b.startActivity(new Intent(b, ActivityC.class));
    idle();
    assertThat(events).contains("B:onDestroy");

    ActivityC c = lastInstanceOf(ActivityC.class);
    c.startActivity(new Intent(c, NoHistoryActivity.class));
    idle();
    NoHistoryActivity noHistory = lastInstanceOf(NoHistoryActivity.class);
    events.clear();

    noHistory.startActivity(new Intent(noHistory, ActivityB.class));
    idle();
    assertThat(events).contains("NoHistory:onDestroy");
  }

  @Test
  public void startActivityForResult_deliversResultBeforeResume_andNewTaskCancelsImmediately() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    a.startActivityForResult(new Intent(a, ActivityB.class), 7);
    idle();

    ActivityB b = lastInstanceOf(ActivityB.class);
    assertThat(b.getCallingActivity()).isEqualTo(new ComponentName(app, ActivityA.class));
    assertThat(b.getCallingPackage()).isEqualTo(app.getPackageName());

    events.clear();
    b.setResult(Activity.RESULT_OK, new Intent().putExtra("k", "ok"));
    b.finish();
    idle();

    assertThat(receivedResults).containsExactly("A:7:-1:ok");
    assertThat(events.indexOf("A:onActivityResult")).isLessThan(events.indexOf("A:onResume"));

    receivedResults.clear();
    a.startActivityForResult(new Intent(a, ActivityB.class).addFlags(FLAG_ACTIVITY_NEW_TASK), 9);
    idle();

    assertThat(receivedResults).containsExactly("A:9:0:null");
  }

  @Test
  public void finishAffinity_andFinishAndRemoveTask_andMoveTaskToBack() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    a.startActivity(new Intent(a, OtherAffinityActivity.class));
    idle();
    OtherAffinityActivity other = lastInstanceOf(OtherAffinityActivity.class);
    other.startActivity(new Intent(other, ActivityB.class));
    idle();
    ActivityB b = lastInstanceOf(ActivityB.class);
    b.startActivity(new Intent(b, ActivityC.class));
    idle();
    events.clear();

    // C and B share default affinity; OtherAffinity stops affinity propagation.
    lastInstanceOf(ActivityC.class).finishAffinity();
    idle();
    assertThat(events).contains("C:onDestroy");
    assertThat(events).contains("B:onDestroy");
    assertThat(events).doesNotContain("OtherAffinity:onDestroy");
    assertThat(events).contains("OtherAffinity:onResume");

    // Non-root finishAndRemoveTask only finishes that activity.
    events.clear();
    other.finishAndRemoveTask();
    idle();
    assertThat(events).contains("OtherAffinity:onDestroy");
    assertThat(events).doesNotContain("A:onDestroy");
    assertThat(events).contains("A:onResume");

    // moveTaskToBack(false) on non-root fails; on root stops the task.
    a.startActivity(new Intent(a, ActivityB.class));
    idle();
    ActivityB b2 = lastInstanceOf(ActivityB.class);
    assertThat(b2.moveTaskToBack(false)).isFalse();
    assertThat(a.moveTaskToBack(false)).isTrue();
    idle();
    assertThat(events).contains("B:onStop");

    // Root finishAndRemoveTask clears the entire task.
    events.clear();
    a.finishAndRemoveTask();
    idle();
    assertThat(events).contains("A:onDestroy");
    assertThat(events).contains("B:onDestroy");
  }

  @Test
  public void recreate_preservesTaskIdAndMembership() {
    ActivityController<ActivityA> controller = Robolectric.buildActivity(ActivityA.class).setup();
    int taskId = controller.get().getTaskId();
    controller.recreate();
    idle();

    assertThat(controller.get().getTaskId()).isEqualTo(taskId);
    assertThat(controller.get().isTaskRoot()).isTrue();
  }

  @Test
  public void externalIntent_andActivityMonitorBlocking_doNotLaunch() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    events.clear();

    a.startActivity(new Intent().setClassName("com.example.external", "com.example.Other"));
    idle();
    assertThat(events).isEmpty();

    Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    Instrumentation.ActivityMonitor monitor =
        instrumentation.addMonitor(
            (String) null, new Instrumentation.ActivityResult(Activity.RESULT_OK, null), true);
    try {
      a.startActivityForResult(new Intent(a, ActivityB.class), 1);
      idle();
      assertThat(events).containsExactly("A:onActivityResult");
      assertThat(receivedResults).containsExactly("A:1:-1:null");
    } finally {
      instrumentation.removeMonitor(monitor);
    }
  }

  @Test
  public void create_selectsImplementationByApiLevel() {
    ActivityTaskContainer container = ActivityTaskContainer.create();
    int apiLevel = RuntimeEnvironment.getApiLevel();
    if (apiLevel >= S) {
      assertThat(container).isInstanceOf(TaskDisplayAreaContainer.class);
      assertThat(container.isMultiResumeEnabled()).isTrue();
      assertThat(container.supportsSingleInstancePerTask()).isTrue();
    } else if (apiLevel >= Q) {
      assertThat(container).isInstanceOf(ActivityStackContainer.class);
      assertThat(container.isMultiResumeEnabled()).isTrue();
      assertThat(container.supportsSingleInstancePerTask()).isFalse();
    } else {
      assertThat(container).isInstanceOf(ActivityStackContainer.class);
      assertThat(container.isMultiResumeEnabled()).isFalse();
      assertThat(container.supportsSingleInstancePerTask()).isFalse();
    }
  }

  @Test
  public void stop_savesInstanceStateInApiOrder() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    events.clear();

    a.startActivity(new Intent(a, ActivityB.class));
    idle();

    int saveIndex = events.indexOf("A:onSaveInstanceState");
    int stopIndex = events.indexOf("A:onStop");
    assertThat(saveIndex).isAtLeast(0);
    assertThat(stopIndex).isAtLeast(0);
    if (RuntimeEnvironment.getApiLevel() < P) {
      assertThat(saveIndex).isLessThan(stopIndex);
    } else {
      assertThat(stopIndex).isLessThan(saveIndex);
    }
  }

  @Test
  public void singleTopSelfRelaunch_deliversTopResumedAroundPauseAndResume() {
    SingleTopActivity top = Robolectric.buildActivity(SingleTopActivity.class).setup().get();
    events.clear();

    top.startActivity(new Intent(top, SingleTopActivity.class).putExtra("n", 1));
    idle();

    if (RuntimeEnvironment.getApiLevel() >= Q) {
      assertThat(events)
          .containsExactly(
              "SingleTop:topResumed=false",
              "SingleTop:onPause",
              "SingleTop:onNewIntent",
              "SingleTop:onResume",
              "SingleTop:topResumed=true")
          .inOrder();
    } else {
      assertThat(events)
          .containsExactly("SingleTop:onPause", "SingleTop:onNewIntent", "SingleTop:onResume")
          .inOrder();
    }
  }

  @Test
  public void newTask_relaunchingBackgroundTaskRoot_bringsToFrontWithoutDuplicate() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    a.startActivity(new Intent(a, ActivityB.class));
    idle();
    ActivityB b = lastInstanceOf(ActivityB.class);

    // Launch a separate task so [A, B] moves to background.
    b.startActivity(new Intent(b, OtherAffinityActivity.class).addFlags(FLAG_ACTIVITY_NEW_TASK));
    idle();
    events.clear();
    int instancesBefore = instances.size();

    lastInstanceOf(OtherAffinityActivity.class)
        .startActivity(new Intent(app, ActivityA.class).addFlags(FLAG_ACTIVITY_NEW_TASK));
    idle();

    assertThat(instances).hasSize(instancesBefore);
    assertThat(events).contains("B:onResume");
    assertThat(events).doesNotContain("A:onCreate");
  }

  @Test
  public void forwardResult_withRequestCode_throwsAndroidRuntimeException() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();

    AndroidRuntimeException thrown =
        assertThrows(
            AndroidRuntimeException.class,
            () ->
                a.startActivityForResult(
                    new Intent(a, ActivityB.class).addFlags(FLAG_ACTIVITY_FORWARD_RESULT), 1));
    assertThat(thrown).hasMessageThat().contains("FORWARD_RESULT_FLAG");
  }

  @Test
  @Config(minSdk = S)
  public void singleInstancePerTask_reusesTaskByRootUnlessMultipleTask() {
    SingleInstancePerTaskActivity first =
        Robolectric.buildActivity(SingleInstancePerTaskActivity.class).setup().get();
    int firstTaskId = first.getTaskId();

    first.startActivity(new Intent(first, ActivityB.class));
    idle();
    ActivityB b = lastInstanceOf(ActivityB.class);
    assertThat(b.getTaskId()).isEqualTo(firstTaskId);

    b.startActivity(new Intent(b, SingleInstancePerTaskActivity.class));
    idle();
    assertThat(lastInstanceOf(SingleInstancePerTaskActivity.class).getTaskId())
        .isEqualTo(firstTaskId);

    b.startActivity(
        new Intent(b, SingleInstancePerTaskActivity.class).addFlags(FLAG_ACTIVITY_MULTIPLE_TASK));
    idle();
    assertThat(lastInstanceOf(SingleInstancePerTaskActivity.class).getTaskId())
        .isNotEqualTo(firstTaskId);
  }

  private static List<String> lifecycleEvents() {
    List<String> filtered = new ArrayList<>();
    for (String event : events) {
      if (!event.endsWith(":onSaveInstanceState") && !event.contains(":topResumed=")) {
        filtered.add(event);
      }
    }
    return filtered;
  }

  private abstract static class RecordingActivity extends Activity {
    private final String name;

    RecordingActivity(String name) {
      this.name = name;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
      super.onCreate(savedInstanceState);
      instances.add(this);
      events.add(name + ":onCreate");
      if (nextActivityAction != null) {
        Consumer<Activity> action = nextActivityAction;
        nextActivityAction = null;
        action.accept(this);
      }
    }

    @Override
    protected void onRestart() {
      super.onRestart();
      events.add(name + ":onRestart");
    }

    @Override
    protected void onStart() {
      super.onStart();
      events.add(name + ":onStart");
    }

    @Override
    protected void onNewIntent(Intent intent) {
      super.onNewIntent(intent);
      receivedNewIntents.add(intent);
      events.add(name + ":onNewIntent");
    }

    @Override
    protected void onResume() {
      super.onResume();
      events.add(name + ":onResume");
    }

    @Override
    protected void onUserLeaveHint() {
      super.onUserLeaveHint();
      events.add(name + ":onUserLeaveHint");
    }

    @Override
    protected void onPause() {
      super.onPause();
      events.add(name + ":onPause");
    }

    @Override
    protected void onStop() {
      super.onStop();
      events.add(name + ":onStop");
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
      super.onSaveInstanceState(outState);
      events.add(name + ":onSaveInstanceState");
    }

    @Override
    public void onTopResumedActivityChanged(boolean isTopResumedActivity) {
      super.onTopResumedActivityChanged(isTopResumedActivity);
      events.add(name + ":topResumed=" + isTopResumedActivity);
    }

    @Override
    protected void onDestroy() {
      super.onDestroy();
      events.add(name + ":onDestroy");
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
      super.onActivityResult(requestCode, resultCode, data);
      events.add(name + ":onActivityResult");
      String val = data != null ? data.getStringExtra("k") : null;
      receivedResults.add(name + ":" + requestCode + ":" + resultCode + ":" + val);
    }
  }

  public static class ActivityA extends RecordingActivity {
    public ActivityA() {
      super("A");
    }
  }

  public static class ActivityB extends RecordingActivity {
    public ActivityB() {
      super("B");
    }
  }

  public static class ActivityC extends RecordingActivity {
    public ActivityC() {
      super("C");
    }
  }

  public static class SingleTopActivity extends RecordingActivity {
    public SingleTopActivity() {
      super("SingleTop");
    }
  }

  public static class SingleTaskActivity extends RecordingActivity {
    public SingleTaskActivity() {
      super("SingleTask");
    }
  }

  public static class SingleTaskOtherAffinityActivity extends RecordingActivity {
    public SingleTaskOtherAffinityActivity() {
      super("SingleTaskOtherAffinity");
    }
  }

  public static class SingleInstanceActivity extends RecordingActivity {
    public SingleInstanceActivity() {
      super("SingleInstance");
    }
  }

  public static class SingleInstancePerTaskActivity extends RecordingActivity {
    public SingleInstancePerTaskActivity() {
      super("SingleInstancePerTask");
    }
  }

  public static class NoHistoryActivity extends RecordingActivity {
    public NoHistoryActivity() {
      super("NoHistory");
    }
  }

  public static class TrampolineActivity extends RecordingActivity {
    public TrampolineActivity() {
      super("Trampoline");
    }
  }

  public static class OtherAffinityActivity extends RecordingActivity {
    public OtherAffinityActivity() {
      super("OtherAffinity");
    }
  }
}
