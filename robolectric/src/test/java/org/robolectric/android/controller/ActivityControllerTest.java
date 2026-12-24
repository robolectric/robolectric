package org.robolectric.android.controller;

import static android.content.pm.PackageManager.PERMISSION_DENIED;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.O_MR1;
import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.S;
import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.annotation.LooperMode.Mode.LEGACY;
import static org.robolectric.shadows.ShadowLooper.shadowMainLooper;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.Dialog;
import android.app.Fragment;
import android.app.WindowConfiguration;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build.VERSION_CODES;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewRootImpl;
import android.view.Window;
import android.view.WindowManager;
import android.view.WindowManagerGlobal;
import android.widget.LinearLayout;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.R;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.junit.rules.SetSystemPropertyRule;
import org.robolectric.shadows.ActivityReflector;
import org.robolectric.shadows.ShadowDisplayManager;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowWindowManagerImpl;
import org.robolectric.util.Scheduler;

@RunWith(AndroidJUnit4.class)
public class ActivityControllerTest {
  @Rule public SetSystemPropertyRule setSystemPropertyRule = new SetSystemPropertyRule();

  private static final List<String> transcript = new ArrayList<>();
  private final ComponentName componentName =
      new ComponentName("org.robolectric", MyActivity.class.getName());
  private final ActivityController<MyActivity> controller =
      Robolectric.buildActivity(MyActivity.class);

  @Before
  public void setUp() throws Exception {
    transcript.clear();
  }

  @Test
  public void canCreateActivityNotListedInManifest() {
    Activity activity = Robolectric.setupActivity(Activity.class);
    assertThat(activity).isNotNull();
    assertThat(activity.getThemeResId()).isEqualTo(R.style.Theme_Robolectric);
  }

  public static class TestDelayedPostActivity extends Activity {
    AtomicBoolean wasRun1 = new AtomicBoolean(false);
    AtomicBoolean wasRun2 = new AtomicBoolean(false);
    Runnable r1 = () -> wasRun1.set(true);
    Runnable r2 = () -> wasRun2.set(true);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
      super.onCreate(savedInstanceState);
      Handler h = new Handler();
      h.post(r1);
      h.postDelayed(r2, 60000);
    }
  }

  @Test
  @LooperMode(LEGACY)
  @Config(maxSdk = BAKLAVA)
  public void pendingTasks_areRunEagerly_whenActivityIsStarted_andSchedulerUnPaused() {
    final Scheduler s = Robolectric.getForegroundThreadScheduler();
    final long startTime = s.getCurrentTime();
    TestDelayedPostActivity activity = Robolectric.setupActivity(TestDelayedPostActivity.class);
    assertWithMessage("immediate task").that(activity.wasRun1.get()).isTrue();
    assertWithMessage("currentTime").that(s.getCurrentTime()).isEqualTo(startTime);
  }

  @Test
  @LooperMode(LEGACY)
  @Config(maxSdk = BAKLAVA)
  public void delayedTasks_areNotRunEagerly_whenActivityIsStarted_andSchedulerUnPaused() {
    // Regression test for issue #1509
    final Scheduler s = Robolectric.getForegroundThreadScheduler();
    final long startTime = s.getCurrentTime();
    TestDelayedPostActivity activity = Robolectric.setupActivity(TestDelayedPostActivity.class);
    assertWithMessage("before flush").that(activity.wasRun2.get()).isFalse();
    assertWithMessage("currentTime before flush").that(s.getCurrentTime()).isEqualTo(startTime);
    s.advanceToLastPostedRunnable();
    assertWithMessage("after flush").that(activity.wasRun2.get()).isTrue();
    assertWithMessage("currentTime after flush")
        .that(s.getCurrentTime())
        .isEqualTo(startTime + 60000);
  }

  @Test
  public void shouldSetIntent() {
    MyActivity myActivity = controller.create().get();
    assertThat(myActivity.getIntent()).isNotNull();
    assertThat(myActivity.getIntent().getComponent()).isEqualTo(componentName);
  }

  @Test
  public void shouldSetIntentComponentWithCustomIntentWithoutComponentSet() {
    MyActivity myActivity =
        Robolectric.buildActivity(MyActivity.class, new Intent(Intent.ACTION_VIEW)).create().get();
    assertThat(myActivity.getIntent().getAction()).isEqualTo(Intent.ACTION_VIEW);
    assertThat(myActivity.getIntent().getComponent()).isEqualTo(componentName);
  }

  @Test
  public void shouldSetIntentForGivenActivityInstance() {
    ActivityController<MyActivity> activityController =
        ActivityController.of(new MyActivity()).create();
    assertThat(activityController.get().getIntent()).isNotNull();
  }

  @Test
  @LooperMode(LEGACY)
  @Config(maxSdk = BAKLAVA)
  public void whenLooperIsNotPaused_shouldCreateWithMainLooperPaused() {
    ShadowLooper.unPauseMainLooper();
    controller.create();
    assertThat(shadowOf(Looper.getMainLooper()).isPaused()).isFalse();
    assertThat(transcript).containsAtLeast("finishedOnCreate", "onCreate");
  }

  @Test
  public void whenLooperIsAlreadyPaused_shouldCreateWithMainLooperPaused() {
    shadowMainLooper().pause();
    controller.create();
    assertThat(transcript).contains("finishedOnCreate");
    shadowMainLooper().idle();
    assertThat(transcript).contains("onCreate");
  }

  @Test
  public void visible_addsTheDecorViewToTheWindowManager() {
    controller.create().visible();
    assertThat(controller.get().getWindow().getDecorView().getParent().getClass())
        .isEqualTo(ViewRootImpl.class);
  }

  @Test
  public void start_callsPerformStartWhilePaused() {
    controller.create().start();
    assertThat(transcript).containsAtLeast("finishedOnStart", "onStart");
  }

  @Test
  public void stop_callsPerformStopWhilePaused() {
    controller.create().start().stop();
    assertThat(transcript).containsAtLeast("finishedOnStop", "onStop");
  }

  @Test
  public void restart_callsPerformRestartWhilePaused() {
    controller.create().start().stop().restart();
    assertThat(transcript).containsAtLeast("finishedOnRestart", "onRestart");
  }

  @Test
  public void pause_callsPerformPauseWhilePaused() {
    controller.create().pause();
    assertThat(transcript).containsAtLeast("finishedOnPause", "onPause");
  }

  @Test
  public void resume_callsPerformResumeWhilePaused() {
    controller.create().start().resume();
    assertThat(transcript).containsAtLeast("finishedOnResume", "onResume");
  }

  @Test
  public void destroy_callsPerformDestroyWhilePaused() {
    controller.create().destroy();
    assertThat(transcript).containsAtLeast("finishedOnDestroy", "onDestroy");
  }

  @Test
  public void destroy_cleansUpWindowManagerState() {
    WindowManager windowManager = controller.get().getWindowManager();
    ShadowWindowManagerImpl shadowWindowManager =
        ((ShadowWindowManagerImpl) shadowOf(windowManager));
    controller.create().start().resume().visible();
    assertThat(shadowWindowManager.getViews())
        .contains(controller.get().getWindow().getDecorView());
    controller.pause().stop().destroy();
    assertThat(shadowWindowManager.getViews())
        .doesNotContain(controller.get().getWindow().getDecorView());
  }

  @Test
  public void destroy_removesUndismissedDialogs() {
    controller.create().start().resume().visible();
    Dialog dialog = new Dialog(controller.get());
    dialog.show();
    shadowMainLooper().idle();
    View dialogDecorView = dialog.getWindow().getDecorView();
    assertThat(dialogDecorView.isAttachedToWindow()).isTrue();

    controller.pause().stop().destroy();
    shadowMainLooper().idle();

    assertThat(dialogDecorView.isAttachedToWindow()).isFalse();
    assertThat(WindowManagerGlobal.getInstance().getViewRootNames()).isEmpty();
  }

  @Test
  public void destroy_withUndismissedDialog_logsNoError() {
    controller.create().start().resume().visible();
    new Dialog(controller.get()).show();
    shadowMainLooper().idle();

    controller.pause().stop().destroy();
    shadowMainLooper().idle();

    assertThat(
            ShadowLog.getLogs().stream()
                .filter(log -> log.type >= Log.ERROR)
                .map(log -> log.tag + ": " + log.msg)
                .collect(Collectors.toList()))
        .isEmpty();
  }

  @Test
  public void destroy_keepsOtherActivitiesDialogs() {
    ActivityController<Activity> other = Robolectric.buildActivity(Activity.class).setup();
    Dialog otherDialog = new Dialog(other.get());
    otherDialog.show();
    shadowMainLooper().idle();

    controller.setup().pause().stop().destroy();
    shadowMainLooper().idle();

    assertThat(otherDialog.getWindow().getDecorView().isAttachedToWindow()).isTrue();
    assertThat(otherDialog.isShowing()).isTrue();
  }

  @Test
  public void postCreate_callsOnPostCreateWhilePaused() {
    controller.create().postCreate(new Bundle());
    assertThat(transcript).containsAtLeast("finishedOnPostCreate", "onPostCreate");
  }

  @Test
  public void postResume_callsOnPostResumeWhilePaused() {
    controller.create().postResume();
    assertThat(transcript).containsAtLeast("finishedOnPostResume", "onPostResume");
  }

  @Test
  public void restoreInstanceState_callsPerformRestoreInstanceStateWhilePaused() {
    controller.create().restoreInstanceState(new Bundle());
    assertThat(transcript)
        .containsAtLeast("finishedOnRestoreInstanceState", "onRestoreInstanceState");
  }

  @Test
  public void newIntent_callsOnNewIntentWhilePaused() {
    controller.create().newIntent(new Intent(Intent.ACTION_VIEW));
    assertThat(transcript).containsAtLeast("finishedOnNewIntent", "onNewIntent");
  }

  @Test
  public void userLeaving_callsPerformUserLeavingWhilePaused() {
    controller.create().userLeaving();
    assertThat(transcript).containsAtLeast("finishedOnUserLeaveHint", "onUserLeaveHint");
  }

  @Test
  public void setup_callsLifecycleMethodsAndMakesVisible() {
    controller.setup();
    assertThat(transcript)
        .containsAtLeast("onCreate", "onStart", "onPostCreate", "onResume", "onPostResume");
    assertThat(controller.get().getWindow().getDecorView().getParent().getClass())
        .isEqualTo(ViewRootImpl.class);
  }

  @Test
  public void setupWithBundle_callsLifecycleMethodsAndMakesVisible() {
    controller.setup(new Bundle());
    assertThat(transcript)
        .containsAtLeast(
            "onCreate",
            "onStart",
            "onRestoreInstanceState",
            "onPostCreate",
            "onResume",
            "onPostResume");
    assertThat(controller.get().getWindow().getDecorView().getParent().getClass())
        .isEqualTo(ViewRootImpl.class);
  }

  @Test
  public void attach_shouldWork() {
    MyActivity activity = Robolectric.buildActivity(MyActivity.class).create().get();
    assertThat(activity).isNotNull();
  }

  @Test
  public void configurationChange_callsLifecycleMethodsAndAppliesConfig() {
    Configuration config =
        new Configuration(
            ApplicationProvider.getApplicationContext().getResources().getConfiguration());
    final float newFontScale = config.fontScale *= 2;

    controller.setup();
    transcript.clear();
    controller.configurationChange(config);
    assertThat(transcript)
        .containsAtLeast(
            "onPause",
            "onStop",
            "onDestroy",
            "onCreate",
            "onStart",
            "onRestoreInstanceState",
            "onPostCreate",
            "onResume",
            "onPostResume");
    assertThat(controller.get().getResources().getConfiguration().fontScale)
        .isEqualTo(newFontScale);
  }

  @Test
  public void configurationChange_callsOnConfigurationChangedAndAppliesConfigWhenAllManaged() {
    Configuration config =
        new Configuration(
            ApplicationProvider.getApplicationContext().getResources().getConfiguration());
    final float newFontScale = config.fontScale *= 2;

    ActivityController<ConfigAwareActivity> configController =
        Robolectric.buildActivity(ConfigAwareActivity.class).setup();
    transcript.clear();
    configController.configurationChange(config);
    assertThat(transcript).containsAtLeast("onConfigurationChanged", "View.onConfigurationChanged");
    assertThat(configController.get().getResources().getConfiguration().fontScale)
        .isEqualTo(newFontScale);
  }

  @Config(minSdk = P)
  @Test
  public void configurationChange_windowConfigurationChanges_doesNotRecreateActivity() {
    Configuration config =
        new Configuration(
            ApplicationProvider.getApplicationContext().getResources().getConfiguration());
    WindowConfiguration windowConfiguration = config.windowConfiguration;
    windowConfiguration.setWindowingMode(WindowConfiguration.WINDOWING_MODE_FULLSCREEN);

    ActivityController<ConfigAwareActivity> controller =
        Robolectric.buildActivity(ConfigAwareActivity.class).setup();
    transcript.clear();
    controller.configurationChange(config);

    assertThat(transcript).containsAtLeast("onConfigurationChanged", "View.onConfigurationChanged");
    assertThat(
            controller
                .get()
                .getResources()
                .getConfiguration()
                .windowConfiguration
                .getWindowingMode())
        .isEqualTo(WindowConfiguration.WINDOWING_MODE_FULLSCREEN);
  }

  @Test
  @Config(maxSdk = O_MR1)
  public void configurationChange_callsLifecycleMethodsAndAppliesConfigWhenAnyNonManaged_beforeP() {
    configurationChange_callsLifecycleMethodsAndAppliesConfigWhenAnyNonManaged(
        "onSaveInstanceState", "onStop");
  }

  @Test
  @Config(minSdk = P)
  public void configurationChange_callsLifecycleMethodsAndAppliesConfigWhenAnyNonManaged_fromP() {
    configurationChange_callsLifecycleMethodsAndAppliesConfigWhenAnyNonManaged(
        "onStop", "onSaveInstanceState");
  }

  @Test
  @Config(qualifiers = "sw600dp")
  public void noArgsConfigurationChange_appliesChangedSystemConfiguration() {
    ActivityController<ConfigAwareActivity> configController =
        Robolectric.buildActivity(ConfigAwareActivity.class).setup();
    RuntimeEnvironment.setQualifiers("sw800dp");
    configController.configurationChange();
    assertThat(configController.get().newConfig.smallestScreenWidthDp).isEqualTo(800);
  }

  @Test
  @Config(minSdk = VERSION_CODES.O)
  public void noArgsConfigurationChange_onNonDefaultDisplay_whenManaged_keepsTheActivity() {
    int displayId = ShadowDisplayManager.addDisplay("w960dp-h540dp-land-xhdpi");
    ActivityController<ConfigAwareActivity> configController =
        Robolectric.buildActivity(
                ConfigAwareActivity.class,
                null,
                ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle())
            .setup();
    ConfigAwareActivity activity = configController.get();

    RuntimeEnvironment.setFontScale(2f);
    configController.configurationChange();

    assertThat(configController.get()).isSameInstanceAs(activity);
    assertThat(activity.newConfig.fontScale).isEqualTo(2f);
  }

  @Test
  @Config(minSdk = VERSION_CODES.O)
  public void noArgsConfigurationChange_afterRecreateWithAppOverrideConfig_keepsTheActivity() {
    setSystemPropertyRule.set("robolectric.createActivityContexts", "true");
    ActivityController<NightOverrideActivity> nightController =
        Robolectric.buildActivity(NightOverrideActivity.class).setup();
    nightController.recreate();
    NightOverrideActivity activity = nightController.get();

    // The global configuration hasn't changed, so the activity must not be recreated, even though
    // the configuration it applied to itself (e.g. AppCompat's local night mode) differs from it.
    nightController.configurationChange();

    assertThat(nightController.get()).isSameInstanceAs(activity);
  }

  @Test
  public void configurationChange_whenRecreated_showsTheNewActivity() {
    ActivityController<MyActivity> configController =
        Robolectric.buildActivity(MyActivity.class).setup();
    MyActivity activity = configController.get();

    RuntimeEnvironment.setQualifiers("+land");
    AtomicBoolean postedTaskRan = new AtomicBoolean(false);
    new Handler(Looper.getMainLooper()).post(() -> postedTaskRan.set(true));
    configController.configurationChange();

    View decorView = configController.get().getWindow().getDecorView();
    assertThat(configController.get()).isNotSameInstanceAs(activity);
    assertThat(decorView.isAttachedToWindow()).isFalse();
    assertThat(postedTaskRan.get()).isFalse();

    shadowMainLooper().idle();
    assertThat(decorView.isAttachedToWindow()).isTrue();
    assertThat(decorView.getWidth()).isGreaterThan(decorView.getHeight());
    assertThat(postedTaskRan.get()).isTrue();
  }

  @Test
  @Config(qualifiers = "port")
  public void configurationChange_whenRecreatedActivityFinishes_doesNotShowIt() {
    ActivityController<FinishingOnRecreationActivity> configController =
        Robolectric.buildActivity(FinishingOnRecreationActivity.class).setup();

    RuntimeEnvironment.setQualifiers("+land");
    configController.configurationChange();
    shadowMainLooper().idle();

    assertThat(configController.get().isFinishing()).isTrue();
    assertThat(configController.get().isDestroyed()).isTrue();
    assertThat(configController.get().getWindow().getDecorView().isAttachedToWindow()).isFalse();
    assertThat(configController.get().resumed).isFalse();
  }

  @Test
  @Config(qualifiers = "port")
  public void configurationChange_whenActivityFinishesOnResume_doesNotShowIt() {
    ActivityController<FinishingOnResumeActivity> configController =
        Robolectric.buildActivity(FinishingOnResumeActivity.class).setup();

    RuntimeEnvironment.setQualifiers("+land");
    configController.configurationChange();
    shadowMainLooper().idle();

    assertThat(configController.get().isFinishing()).isTrue();
    assertThat(configController.get().isDestroyed()).isTrue();
    assertThat(configController.get().getWindow().getDecorView().isAttachedToWindow()).isFalse();
    assertThat(configController.get().receivedTopResumed).isFalse();
  }

  @Test
  @Config(minSdk = VERSION_CODES.O, qualifiers = "port")
  public void configurationChange_whenStopped_defersRecreationUntilRestart() {
    ActivityController<MyActivity> configController =
        Robolectric.buildActivity(MyActivity.class).setup();
    configController.pause().stop();
    MyActivity activity = configController.get();
    transcript.clear();

    RuntimeEnvironment.setQualifiers("+land");
    configController.configurationChange();

    assertThat(configController.get()).isSameInstanceAs(activity);
    assertThat(transcript).isEmpty();

    configController.restart();
    assertThat(configController.get()).isNotSameInstanceAs(activity);
    assertThat(configController.get().getResources().getConfiguration().orientation)
        .isEqualTo(Configuration.ORIENTATION_LANDSCAPE);
    assertThat(configController.get().getWindow().getDecorView().isAttachedToWindow()).isFalse();
    assertThat(transcript).doesNotContain("onResume");

    configController.resume().visible();
    assertThat(configController.get().getWindow().getDecorView().isAttachedToWindow()).isTrue();
  }

  @Test
  @Config(qualifiers = "port")
  public void configurationChange_withLegacyFlag_resumesRecreatedActivityWithoutWindow() {
    setSystemPropertyRule.set("robolectric.useLegacyConfigurationChange", "true");
    ActivityController<MyActivity> configController =
        Robolectric.buildActivity(MyActivity.class).setup();
    MyActivity activity = configController.get();

    RuntimeEnvironment.setQualifiers("+land");
    configController.configurationChange();
    shadowMainLooper().idle();

    assertThat(configController.get()).isNotSameInstanceAs(activity);
    assertThat(configController.get().isResumed()).isTrue();
    assertThat(configController.get().getWindow().getDecorView().isAttachedToWindow()).isFalse();
  }

  @Test
  @Config(minSdk = VERSION_CODES.O, qualifiers = "port")
  public void configurationChange_withLegacyFlag_whenStopped_recreatesRightAway() {
    setSystemPropertyRule.set("robolectric.useLegacyConfigurationChange", "true");
    ActivityController<MyActivity> configController =
        Robolectric.buildActivity(MyActivity.class).setup();
    configController.pause().stop();
    MyActivity activity = configController.get();

    RuntimeEnvironment.setQualifiers("+land");
    configController.configurationChange();

    assertThat(configController.get()).isNotSameInstanceAs(activity);
    assertThat(configController.get().isResumed()).isTrue();
  }

  @Test
  @Config(qualifiers = "port")
  public void configurationChange_withLegacyFlag_doesNotDestroyFinishingRecreatedActivity() {
    setSystemPropertyRule.set("robolectric.useLegacyConfigurationChange", "true");
    ActivityController<FinishingOnRecreationActivity> configController =
        Robolectric.buildActivity(FinishingOnRecreationActivity.class).setup();

    RuntimeEnvironment.setQualifiers("+land");
    configController.configurationChange();

    assertThat(configController.get().isFinishing()).isTrue();
    assertThat(configController.get().isDestroyed()).isFalse();
  }

  @Test
  @Config(minSdk = Q, qualifiers = "port")
  public void configurationChange_withLegacyFlag_whenNotTopResumed_reportsTopResumed() {
    setSystemPropertyRule.set("robolectric.useLegacyConfigurationChange", "true");
    ActivityController<TopResumedActivity> configController =
        Robolectric.buildActivity(TopResumedActivity.class).setup().topActivityResumed(false);

    RuntimeEnvironment.setQualifiers("+land");
    configController.configurationChange();

    assertThat(configController.get().receivedTopResumed).isTrue();
  }

  @Test
  @Config(qualifiers = "port")
  public void configurationChange_whenStopped_recreatedActivityHasWindowWhenResumed() {
    ActivityController<MyActivity> configController =
        Robolectric.buildActivity(MyActivity.class).setup();
    configController.pause().stop();
    MyActivity activity = configController.get();

    RuntimeEnvironment.setQualifiers("+land");
    configController.configurationChange();
    configController.restart().resume();
    shadowMainLooper().idle();

    assertThat(configController.get()).isNotSameInstanceAs(activity);
    assertThat(configController.get().getWindow().getDecorView().isAttachedToWindow()).isTrue();
  }

  @Test
  @Config(minSdk = VERSION_CODES.O, qualifiers = "port")
  public void configurationChange_whenStopped_isAppliedByStart() {
    ActivityController<MyActivity> configController =
        Robolectric.buildActivity(MyActivity.class).setup();
    configController.pause().stop();
    MyActivity activity = configController.get();

    RuntimeEnvironment.setQualifiers("+land");
    configController.configurationChange();
    configController.start();

    assertThat(configController.get()).isNotSameInstanceAs(activity);
    assertThat(configController.get().getResources().getConfiguration().orientation)
        .isEqualTo(Configuration.ORIENTATION_LANDSCAPE);
  }

  @Test
  @Config(minSdk = VERSION_CODES.O, qualifiers = "port")
  public void configurationChange_whenStopped_isAppliedByResume() {
    ActivityController<MyActivity> configController =
        Robolectric.buildActivity(MyActivity.class).setup();
    configController.pause().stop();
    MyActivity activity = configController.get();

    RuntimeEnvironment.setQualifiers("+land");
    configController.configurationChange();
    configController.resume();

    assertThat(configController.get()).isNotSameInstanceAs(activity);
    assertThat(configController.get().isResumed()).isTrue();
  }

  @Test
  @Config(minSdk = VERSION_CODES.O, qualifiers = "port")
  public void configurationChange_whenStoppedAndRecreatedActivityFinishes_doesNotResumeIt() {
    ActivityController<FinishingOnRecreationActivity> configController =
        Robolectric.buildActivity(FinishingOnRecreationActivity.class).setup();
    configController.pause().stop();

    RuntimeEnvironment.setQualifiers("+land");
    configController.configurationChange().restart();

    assertThat(configController.get().isFinishing()).isTrue();
    assertThat(configController.get().isDestroyed()).isTrue();
    assertThat(configController.get().resumed).isFalse();
    assertThat(configController.get().getWindow().getDecorView().isAttachedToWindow()).isFalse();
  }

  @Test
  @Config(maxSdk = VERSION_CODES.N_MR1, qualifiers = "port")
  public void configurationChange_whenStopped_doesNotShowRecreatedActivity() {
    ActivityController<MyActivity> configController =
        Robolectric.buildActivity(MyActivity.class).setup();
    configController.pause().stop();

    RuntimeEnvironment.setQualifiers("+land");
    configController.configurationChange();

    assertThat(configController.get().getWindow().getDecorView().isAttachedToWindow()).isFalse();
    assertThat(configController.get().isResumed()).isFalse();
  }

  @Test
  @Config(minSdk = Q, qualifiers = "port")
  public void configurationChange_topResumedCallbackPrecedesWindowAttachment() {
    ActivityController<TopResumedActivity> configController =
        Robolectric.buildActivity(TopResumedActivity.class).setup();

    RuntimeEnvironment.setQualifiers("+land");
    configController.configurationChange();
    shadowMainLooper().idle();

    assertThat(configController.get().receivedTopResumed).isTrue();
    assertThat(configController.get().attachedWhenTopResumed).isFalse();
    assertThat(configController.get().getWindow().getDecorView().isAttachedToWindow()).isTrue();
  }

  @Test
  @Config(minSdk = Q, qualifiers = "port")
  public void configurationChange_whenNotTopResumed_doesNotReportTopResumed() {
    ActivityController<TopResumedActivity> configController =
        Robolectric.buildActivity(TopResumedActivity.class).setup().topActivityResumed(false);

    RuntimeEnvironment.setQualifiers("+land");
    configController.configurationChange();

    assertThat(configController.get().receivedTopResumed).isFalse();
  }

  public static class FinishingOnRecreationActivity extends Activity {
    boolean resumed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
      super.onCreate(savedInstanceState);
      if (savedInstanceState != null) {
        finish();
      }
    }

    @Override
    protected void onResume() {
      super.onResume();
      resumed = true;
    }
  }

  public static class TopResumedActivity extends Activity {
    boolean receivedTopResumed;
    boolean attachedWhenTopResumed;

    @Override
    public void onTopResumedActivityChanged(boolean isTopResumedActivity) {
      super.onTopResumedActivityChanged(isTopResumedActivity);
      if (isTopResumedActivity) {
        receivedTopResumed = true;
        attachedWhenTopResumed = getWindow().getDecorView().isAttachedToWindow();
      }
    }
  }

  public static class FinishingOnResumeActivity extends TopResumedActivity {
    boolean recreated;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
      super.onCreate(savedInstanceState);
      recreated = savedInstanceState != null;
    }

    @Override
    protected void onResume() {
      super.onResume();
      if (recreated) {
        finish();
      }
    }
  }

  @Test
  @Config(qualifiers = "land")
  public void configurationChange_restoresTheme() {
    Configuration config =
        new Configuration(
            ApplicationProvider.getApplicationContext().getResources().getConfiguration());
    config.orientation = Configuration.ORIENTATION_PORTRAIT;

    controller.get().setTheme(android.R.style.Theme_Black);
    controller.setup();
    transcript.clear();
    controller.configurationChange(config);
    int restoredTheme = shadowOf((ContextThemeWrapper) controller.get()).callGetThemeResId();
    assertThat(restoredTheme).isEqualTo(android.R.style.Theme_Black);
  }

  @Test
  @Config(qualifiers = "land")
  public void configurationChange_reattachesRetainedFragments() {
    Configuration config =
        new Configuration(
            ApplicationProvider.getApplicationContext().getResources().getConfiguration());
    config.orientation = Configuration.ORIENTATION_PORTRAIT;

    ActivityController<NonConfigStateActivity> configController =
        Robolectric.buildActivity(NonConfigStateActivity.class).setup();
    NonConfigStateActivity activity = configController.get();
    Fragment retainedFragment = activity.retainedFragment;
    Fragment otherFragment = activity.nonRetainedFragment;
    configController.configurationChange(config);
    activity = configController.get();

    assertThat(activity.retainedFragment).isNotNull();
    assertThat(activity.retainedFragment).isSameInstanceAs(retainedFragment);
    assertThat(activity.nonRetainedFragment).isNotNull();
    assertThat(activity.nonRetainedFragment).isNotSameInstanceAs(otherFragment);
  }

  @Test
  public void isChangingConfiguration() {
    try (ActivityController<ConfigChangeActivity> controller =
        Robolectric.buildActivity(ConfigChangeActivity.class)) {

      controller.recreate();

      assertThat(transcript).containsExactly("onPause true", "onStop true", "onDestroy true");
    }
  }

  /**
   * An activity that applies a night mode override configuration to itself, like AppCompat does for
   * {@code AppCompatDelegate#setLocalNightMode}, and doesn't handle uiMode changes.
   */
  public static class NightOverrideActivity extends Activity {
    @Override
    protected void attachBaseContext(Context newBase) {
      super.attachBaseContext(newBase);
      Configuration overrideConfig = new Configuration();
      overrideConfig.uiMode =
          Configuration.UI_MODE_NIGHT_YES
              | (newBase.getResources().getConfiguration().uiMode
                  & ~Configuration.UI_MODE_NIGHT_MASK);
      applyOverrideConfiguration(overrideConfig);
    }
  }

  private static class ConfigChangeActivity extends Activity {

    @Override
    public void onPause() {
      super.onPause();
      transcript.add("onPause " + isChangingConfigurations());
    }

    @Override
    public void onStop() {
      super.onStop();
      transcript.add("onStop " + isChangingConfigurations());
    }

    @Override
    public void onDestroy() {
      super.onDestroy();
      transcript.add("onDestroy " + isChangingConfigurations());
    }
  }

  @Test
  public void windowFocusChanged() {
    controller.setup();
    assertThat(transcript).doesNotContain("finishedOnWindowFocusChanged");
    assertThat(controller.get().hasWindowFocus()).isFalse();

    transcript.clear();

    controller.windowFocusChanged(true);
    assertThat(transcript).containsExactly("finishedOnWindowFocusChanged");
    assertThat(controller.get().hasWindowFocus()).isTrue();
  }

  @Test
  @Config(minSdk = VERSION_CODES.Q)
  public void onTopActivityResumedCalledWithSetup() {
    controller.setup();
    assertThat(transcript).contains("finishedOnTopResumedActivityChanged");
  }

  @Test
  @Config(maxSdk = VERSION_CODES.P)
  public void onTopActivityResumedNotCalledWithSetupPreQ() {
    controller.setup();
    assertThat(transcript).doesNotContain("finishedOnTopResumedActivityChanged");
  }

  @Test
  public void close_transitionsActivityStateToDestroyed() {
    Robolectric.buildActivity(MyActivity.class).close();
    assertThat(transcript).isEmpty();

    Robolectric.buildActivity(MyActivity.class).create().close();
    assertThat(transcript)
        .containsExactly("onCreate", "finishedOnCreate", "onDestroy", "finishedOnDestroy");
    transcript.clear();

    Robolectric.buildActivity(MyActivity.class).create().start().close();
    assertThat(transcript)
        .containsExactly(
            "onCreate",
            "finishedOnCreate",
            "onStart",
            "finishedOnStart",
            "onStop",
            "finishedOnStop",
            "onDestroy",
            "finishedOnDestroy");
    transcript.clear();

    Robolectric.buildActivity(MyActivity.class).setup().close();
    List<String> expectedStringList = new ArrayList<>();
    expectedStringList.add("onCreate");
    expectedStringList.add("finishedOnCreate");
    expectedStringList.add("onStart");
    expectedStringList.add("finishedOnStart");
    expectedStringList.add("onPostCreate");
    expectedStringList.add("finishedOnPostCreate");
    expectedStringList.add("onResume");
    expectedStringList.add("finishedOnResume");
    expectedStringList.add("onPostResume");
    expectedStringList.add("finishedOnPostResume");
    if (RuntimeEnvironment.getApiLevel() >= Q) {
      expectedStringList.add("finishedOnTopResumedActivityChanged");
    }
    expectedStringList.add("onPause");
    expectedStringList.add("finishedOnPause");
    expectedStringList.add("onStop");
    expectedStringList.add("finishedOnStop");
    expectedStringList.add("onDestroy");
    expectedStringList.add("finishedOnDestroy");
    assertThat(transcript).containsExactly(expectedStringList.toArray());
  }

  @Test
  public void close_tryWithResources_getsDestroyed() {
    try (ActivityController<MyActivity> ignored =
        Robolectric.buildActivity(MyActivity.class).setup()) {
      // no-op
    }
    List<String> expectedStringList = new ArrayList<>();
    expectedStringList.add("onCreate");
    expectedStringList.add("finishedOnCreate");
    expectedStringList.add("onStart");
    expectedStringList.add("finishedOnStart");
    expectedStringList.add("onPostCreate");
    expectedStringList.add("finishedOnPostCreate");
    expectedStringList.add("onResume");
    expectedStringList.add("finishedOnResume");
    expectedStringList.add("onPostResume");
    expectedStringList.add("finishedOnPostResume");
    if (RuntimeEnvironment.getApiLevel() >= Q) {
      expectedStringList.add("finishedOnTopResumedActivityChanged");
    }
    expectedStringList.add("onPause");
    expectedStringList.add("finishedOnPause");
    expectedStringList.add("onStop");
    expectedStringList.add("finishedOnStop");
    expectedStringList.add("onDestroy");
    expectedStringList.add("finishedOnDestroy");
    assertThat(transcript).containsExactly(expectedStringList.toArray());
  }

  @Test
  @Config(minSdk = S)
  public void shareableActivityToken_populatedAndPreservedAcrossRecreation() {
    try (ActivityController<MyActivity> firstController =
            Robolectric.buildActivity(MyActivity.class).setup();
        ActivityController<MyActivity> secondController =
            Robolectric.buildActivity(MyActivity.class).setup()) {
      IBinder firstToken = shareableToken(firstController.get());
      IBinder secondToken = shareableToken(secondController.get());

      assertThat(firstToken).isNotNull();
      assertThat(secondToken).isNotNull();
      assertThat(firstToken).isNotEqualTo(secondToken);

      firstController.recreate();
      assertThat(shareableToken(firstController.get())).isSameInstanceAs(firstToken);

      Configuration config =
          new Configuration(
              ApplicationProvider.getApplicationContext().getResources().getConfiguration());
      config.fontScale *= 2;
      firstController.configurationChange(config);
      assertThat(shareableToken(firstController.get())).isSameInstanceAs(firstToken);
    }
  }

  private void configurationChange_callsLifecycleMethodsAndAppliesConfigWhenAnyNonManaged(
      String secondExpected, String thirdExpected) {
    Configuration config =
        new Configuration(
            ApplicationProvider.getApplicationContext().getResources().getConfiguration());
    final float newFontScale = config.fontScale *= 2;
    final int newOrientation = config.orientation = (config.orientation + 1) % 3;

    ActivityController<ConfigAwareActivity> configController =
        Robolectric.buildActivity(ConfigAwareActivity.class).setup();
    transcript.clear();
    configController.configurationChange(config);
    assertThat(transcript)
        .containsAtLeast(
            "onPause",
            secondExpected,
            thirdExpected,
            "onDestroy",
            "onCreate",
            "onStart",
            "onResume")
        .inOrder();
    assertThat(configController.get().getResources().getConfiguration().fontScale)
        .isEqualTo(newFontScale);
    assertThat(configController.get().getResources().getConfiguration().orientation)
        .isEqualTo(newOrientation);
  }

  public static class MyActivity extends Activity {
    @Override
    protected void onRestoreInstanceState(@Nonnull Bundle savedInstanceState) {
      super.onRestoreInstanceState(savedInstanceState);
      transcribeWhilePaused("onRestoreInstanceState");
      transcript.add("finishedOnRestoreInstanceState");
    }

    @Override
    protected void onSaveInstanceState(@Nonnull Bundle outState) {
      super.onSaveInstanceState(outState);
      transcribeWhilePaused("onSaveInstanceState");
      transcript.add("finishedOnSaveInstanceState");
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
      super.onCreate(savedInstanceState);
      getWindow().requestFeature(Window.FEATURE_ACTION_BAR);
      setContentView(
          new LinearLayout(this) {
            @Override
            protected void onConfigurationChanged(Configuration configuration) {
              super.onConfigurationChanged(configuration);
              transcribeWhilePaused("View.onConfigurationChanged");
            }
          });
      transcribeWhilePaused("onCreate");
      transcript.add("finishedOnCreate");
    }

    @Override
    protected void onPostCreate(Bundle savedInstanceState) {
      super.onPostCreate(savedInstanceState);
      transcribeWhilePaused("onPostCreate");
      transcript.add("finishedOnPostCreate");
    }

    @Override
    protected void onPostResume() {
      super.onPostResume();
      transcribeWhilePaused("onPostResume");
      transcript.add("finishedOnPostResume");
    }

    @Override
    protected void onDestroy() {
      super.onDestroy();
      transcribeWhilePaused("onDestroy");
      transcript.add("finishedOnDestroy");
    }

    @Override
    protected void onStart() {
      super.onStart();
      transcribeWhilePaused("onStart");
      transcript.add("finishedOnStart");
    }

    @Override
    protected void onStop() {
      super.onStop();
      transcribeWhilePaused("onStop");
      transcript.add("finishedOnStop");
    }

    @Override
    protected void onResume() {
      super.onResume();
      transcribeWhilePaused("onResume");
      transcript.add("finishedOnResume");
    }

    @Override
    protected void onRestart() {
      super.onRestart();
      transcribeWhilePaused("onRestart");
      transcript.add("finishedOnRestart");
    }

    @Override
    protected void onPause() {
      super.onPause();
      transcribeWhilePaused("onPause");
      transcript.add("finishedOnPause");
    }

    @Override
    protected void onNewIntent(Intent intent) {
      super.onNewIntent(intent);
      transcribeWhilePaused("onNewIntent");
      transcript.add("finishedOnNewIntent");
    }

    @Override
    protected void onUserLeaveHint() {
      super.onUserLeaveHint();
      transcribeWhilePaused("onUserLeaveHint");
      transcript.add("finishedOnUserLeaveHint");
    }

    @Override
    public void onConfigurationChanged(@Nonnull Configuration newConfig) {
      super.onConfigurationChanged(newConfig);
      transcribeWhilePaused("onConfigurationChanged");
      transcript.add("finishedOnConfigurationChanged");
    }

    @Override
    public void onWindowFocusChanged(boolean newFocus) {
      super.onWindowFocusChanged(newFocus);
      transcript.add("finishedOnWindowFocusChanged");
    }

    @Override
    public void onTopResumedActivityChanged(boolean isTopResumedActivity) {
      super.onTopResumedActivityChanged(isTopResumedActivity);
      transcript.add("finishedOnTopResumedActivityChanged");
    }

    private void transcribeWhilePaused(final String event) {
      runOnUiThread(() -> transcript.add(event));
    }
  }

  @Test
  public void launch_grantsUriPermissionsFromIntentDataAndClipData() {
    Uri dataUri = Uri.parse("content://com.example.provider/doc/1");
    Uri clipUri = Uri.parse("content://com.example.provider/doc/2");
    Uri nestedClipUri = Uri.parse("content://com.example.provider/doc/3");
    Uri unrelatedUri = Uri.parse("content://com.example.provider/doc/other");

    Intent launchIntent =
        new Intent(Intent.ACTION_VIEW, dataUri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    ClipData clipData = ClipData.newRawUri("clip", clipUri);
    clipData.addItem(new ClipData.Item(new Intent(Intent.ACTION_VIEW, nestedClipUri)));
    launchIntent.setClipData(clipData);

    MyActivity activity = Robolectric.buildActivity(MyActivity.class, launchIntent).setup().get();

    assertThat(
            activity.checkUriPermission(
                dataUri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
    assertThat(
            activity.checkUriPermission(
                clipUri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
    assertThat(
            activity.checkUriPermission(
                nestedClipUri,
                Process.myPid(),
                Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
    assertThat(
            activity.checkUriPermission(
                dataUri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
    assertThat(
            activity.checkUriPermission(
                unrelatedUri,
                Process.myPid(),
                Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  public void newIntent_grantsUriPermissionsFromIntent() {
    Uri newIntentUri = Uri.parse("content://com.example.provider/doc/4");
    ActivityController<MyActivity> activityController =
        Robolectric.buildActivity(MyActivity.class).setup();
    MyActivity activity = activityController.get();

    activityController.newIntent(
        new Intent(Intent.ACTION_VIEW, newIntentUri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));

    assertThat(
            activity.checkUriPermission(
                newIntentUri,
                Process.myPid(),
                Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
    assertThat(
            activity.checkUriPermission(
                newIntentUri,
                Process.myPid(),
                Process.myUid(),
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  public void launch_withoutGrantFlags_doesNotGrantUriPermission() {
    Uri dataUri = Uri.parse("content://com.example.provider/doc/ungranted");
    Intent launchIntent = new Intent(Intent.ACTION_VIEW, dataUri);

    MyActivity activity = Robolectric.buildActivity(MyActivity.class, launchIntent).setup().get();

    assertThat(
            activity.checkUriPermission(
                dataUri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  public static class ConfigAwareActivity extends MyActivity {

    Configuration newConfig;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
      super.onCreate(savedInstanceState);
      if (savedInstanceState != null) {
        assertThat(savedInstanceState.getSerializable("test")).isNotNull();
      }
    }

    @Override
    public void onSaveInstanceState(@Nonnull Bundle outState) {
      super.onSaveInstanceState(outState);
      outState.putSerializable("test", new Exception());
    }

    @Override
    public void onConfigurationChanged(@Nonnull Configuration newConfig) {
      this.newConfig = new Configuration(newConfig);
      super.onConfigurationChanged(newConfig);
    }
  }

  public static final class NonConfigStateActivity extends Activity {
    Fragment retainedFragment;
    Fragment nonRetainedFragment;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
      super.onCreate(savedInstanceState);
      if (savedInstanceState == null) {
        retainedFragment = new Fragment();
        retainedFragment.setRetainInstance(true);
        nonRetainedFragment = new Fragment();
        getFragmentManager()
            .beginTransaction()
            .add(android.R.id.content, retainedFragment, "retained")
            .add(android.R.id.content, nonRetainedFragment, "non-retained")
            .commit();
      } else {
        retainedFragment = getFragmentManager().findFragmentByTag("retained");
        nonRetainedFragment = getFragmentManager().findFragmentByTag("non-retained");
      }
    }
  }

  private static IBinder shareableToken(Activity activity) {
    return reflector(ActivityReflector.class, activity).getShareableActivityTokenField();
  }
}
