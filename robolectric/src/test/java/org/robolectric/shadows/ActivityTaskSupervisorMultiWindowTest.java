package org.robolectric.shadows;

import static android.content.Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT;
import static android.content.Intent.FLAG_ACTIVITY_NEW_TASK;
import static android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT;
import static android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP;
import static android.content.pm.ActivityInfo.LAUNCH_SINGLE_TASK;
import static android.os.Build.VERSION_CODES.O;
import static android.os.Build.VERSION_CODES.Q;
import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Looper;
import android.view.Display;
import android.view.View;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.junit.rules.SetSystemPropertyRule;

@RunWith(AndroidJUnit4.class)
@Config(qualifiers = "w1280dp-h800dp-land-mdpi")
public class ActivityTaskSupervisorMultiWindowTest {
  @Rule public SetSystemPropertyRule setSystemPropertyRule = new SetSystemPropertyRule();

  private static final List<String> events = new ArrayList<>();
  private static final List<Activity> instances = new ArrayList<>();
  private static final List<Intent> receivedNewIntents = new ArrayList<>();
  private static Configuration lastMultiWindowConfig;
  private static Configuration lastPipConfig;

  private Application app;

  @Before
  public void setUp() {
    setSystemPropertyRule.set("robolectric.startRealActivities", "true");
    app = ApplicationProvider.getApplicationContext();
    events.clear();
    instances.clear();
    receivedNewIntents.clear();
    lastMultiWindowConfig = null;
    lastPipConfig = null;
    registerActivity(ActivityA.class, ActivityInfo.LAUNCH_MULTIPLE);
    registerActivity(ActivityB.class, ActivityInfo.LAUNCH_MULTIPLE);
    registerActivity(ActivityC.class, ActivityInfo.LAUNCH_MULTIPLE);
    registerActivity(SingleTaskActivity.class, LAUNCH_SINGLE_TASK);
  }

  private void registerActivity(Class<? extends Activity> activityClass, int launchMode) {
    ComponentName component = new ComponentName(app, activityClass);
    ActivityInfo info = shadowOf(app.getPackageManager()).addActivityIfNotPresent(component);
    info.launchMode = launchMode;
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
  public void splitScreen_adjacentLaunch_andFinishExitsSplitScreen() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    assertThat(a.isInMultiWindowMode()).isFalse();
    events.clear();

    a.startActivity(
        new Intent(a, ActivityB.class)
            .addFlags(FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_LAUNCH_ADJACENT));
    idle();

    ActivityB b = lastInstanceOf(ActivityB.class);
    assertThat(b.getTaskId()).isNotEqualTo(a.getTaskId());
    assertThat(a.isInMultiWindowMode()).isTrue();
    assertThat(b.isInMultiWindowMode()).isTrue();
    assertThat(events).contains("A:multiWindow=true");
    if (RuntimeEnvironment.getApiLevel() >= O) {
      assertThat(lastMultiWindowConfig).isNotNull();
      assertThat(lastMultiWindowConfig.screenWidthDp).isEqualTo(640);
    }
    assertThat(events).doesNotContain("A:onStop");
    if (RuntimeEnvironment.getApiLevel() >= Q) {
      assertThat(events).doesNotContain("A:onPause");
      assertThat(events).contains("A:topResumed=false");
      assertThat(events).contains("B:topResumed=true");
    } else {
      assertThat(events).contains("A:onPause");
    }

    // Launching C from A pushes C onto A's task, stopping A while keeping B visible.
    events.clear();
    a.startActivity(new Intent(a, ActivityC.class));
    idle();

    ActivityC c = lastInstanceOf(ActivityC.class);
    assertThat(c.getTaskId()).isEqualTo(a.getTaskId());
    assertThat(c.isInMultiWindowMode()).isTrue();
    assertThat(events).contains("A:onStop");
    assertThat(events).doesNotContain("B:onStop");
    if (RuntimeEnvironment.getApiLevel() >= Q) {
      assertThat(events).contains("B:topResumed=false");
      assertThat(events).contains("C:topResumed=true");
    }

    // Finishing B dismisses the adjacent task and exits split-screen for C.
    events.clear();
    b.finish();
    idle();

    assertThat(c.isInMultiWindowMode()).isFalse();
    assertThat(events).contains("C:multiWindow=false");
    if (RuntimeEnvironment.getApiLevel() >= O) {
      assertThat(lastMultiWindowConfig).isNotNull();
      assertThat(lastMultiWindowConfig.screenWidthDp).isEqualTo(1280);
    }
    assertThat(events).contains("B:onDestroy");
    assertThat(events).doesNotContain("C:onRestart");
    if (RuntimeEnvironment.getApiLevel() >= Q) {
      assertThat(events).contains("C:topResumed=true");
      assertThat(events).doesNotContain("C:onResume");
    } else {
      assertThat(events).contains("B:onStop");
    }
  }

  @Test
  public void freeform_launchBounds_appliesBoundsAndKeepsBothVisible() {
    SingleTaskActivity a = Robolectric.buildActivity(SingleTaskActivity.class).setup().get();
    Rect boundsA = new Rect(0, 0, 500, 400);
    Rect boundsB = new Rect(520, 0, 1120, 500);
    events.clear();

    a.startActivity(
        new Intent(a, ActivityB.class),
        ActivityOptions.makeBasic().setLaunchBounds(boundsB).toBundle());
    idle();

    ActivityB b = lastInstanceOf(ActivityB.class);
    assertThat(b.getTaskId()).isNotEqualTo(a.getTaskId());
    assertThat(b.isInMultiWindowMode()).isTrue();
    assertThat(events).doesNotContain("A:onStop");
    if (RuntimeEnvironment.getApiLevel() >= O) {
      Configuration configA = a.getResources().getConfiguration();
      Configuration configB = b.getResources().getConfiguration();
      assertThat(configA.screenWidthDp).isEqualTo(1280);
      assertThat(configB.screenWidthDp).isEqualTo(600);
      assertThat(configB.screenHeightDp).isEqualTo(500);
      assertThat(b.content.getWidth()).isEqualTo(600);
      assertThat(b.getWindow().getDecorView().getHeight()).isEqualTo(500);
    }

    // Launch another freeform window for C; B stays visible.
    events.clear();
    b.startActivity(
        new Intent(b, ActivityC.class),
        ActivityOptions.makeBasic().setLaunchBounds(boundsA).toBundle());
    idle();

    ActivityC c = lastInstanceOf(ActivityC.class);
    assertThat(c.isInMultiWindowMode()).isTrue();
    assertThat(events).doesNotContain("B:onStop");
    if (RuntimeEnvironment.getApiLevel() >= Q) {
      assertThat(events).doesNotContain("B:onPause");
      assertThat(events).contains("B:topResumed=false");
      assertThat(events).contains("C:topResumed=true");
    }

    // Relaunching SingleTaskActivity shifts topResumed back to A and delivers onNewIntent.
    events.clear();
    receivedNewIntents.clear();
    c.startActivity(new Intent(c, SingleTaskActivity.class).putExtra("refocus", true));
    idle();

    assertThat(receivedNewIntents).hasSize(1);
    assertThat(events).contains("SingleTask:onNewIntent");
    assertThat(events).contains("SingleTask:onResume");
    if (RuntimeEnvironment.getApiLevel() >= Q) {
      // Already-resumed non-top activity must pause before receiving onNewIntent.
      assertThat(events.indexOf("SingleTask:onPause"))
          .isLessThan(events.indexOf("SingleTask:onNewIntent"));
      assertThat(events.indexOf("SingleTask:onNewIntent"))
          .isLessThan(events.indexOf("SingleTask:onResume"));
    }
  }

  @Test
  @Config(minSdk = O)
  public void multiDisplay_launchOnSecondaryDisplay_inheritsAndReturnsFocus() {
    int secondaryDisplayId = ShadowDisplayManager.addDisplay("w1920dp-h1080dp-land-mdpi");
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    assertThat(a.getWindowManager().getDefaultDisplay().getDisplayId())
        .isEqualTo(Display.DEFAULT_DISPLAY);
    events.clear();

    Bundle options = ActivityOptions.makeBasic().setLaunchDisplayId(secondaryDisplayId).toBundle();
    a.startActivity(new Intent(a, ActivityB.class), options);
    idle();

    ActivityB b = lastInstanceOf(ActivityB.class);
    assertThat(b.getWindowManager().getDefaultDisplay().getDisplayId())
        .isEqualTo(secondaryDisplayId);
    assertThat(b.getTaskId()).isNotEqualTo(a.getTaskId());
    assertThat(events).doesNotContain("A:onStop");
    if (RuntimeEnvironment.getApiLevel() >= Q) {
      assertThat(events).doesNotContain("A:onPause");
      assertThat(events).contains("A:topResumed=false");
      assertThat(events).contains("B:topResumed=true");
    } else {
      assertThat(events).contains("A:onPause");
    }

    // Launching C from B inherits the secondary display and stops B; A stays untouched.
    events.clear();
    b.startActivity(new Intent(b, ActivityC.class));
    idle();

    ActivityC c = lastInstanceOf(ActivityC.class);
    assertThat(c.getWindowManager().getDefaultDisplay().getDisplayId())
        .isEqualTo(secondaryDisplayId);
    assertThat(c.getTaskId()).isEqualTo(b.getTaskId());
    assertThat(events).contains("B:onStop");
    assertThat(events).doesNotContain("A:onStop");

    // Finishing C and B returns focus to A on the default display.
    c.finish();
    idle();
    assertThat(events).contains("B:onRestart");

    events.clear();
    b.finish();
    idle();
    assertThat(events).contains("B:onDestroy");
    if (RuntimeEnvironment.getApiLevel() >= Q) {
      assertThat(events).contains("A:topResumed=true");
      assertThat(events).doesNotContain("A:onResume");
    } else {
      assertThat(events).contains("A:onResume");
    }
  }

  @Test
  public void pictureInPicture_movesToPinnedTaskAndExpandsBackToFullscreen() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    a.startActivity(new Intent(a, ActivityB.class));
    idle();
    ActivityB b = lastInstanceOf(ActivityB.class);
    events.clear();

    b.enterPictureInPictureMode();
    assertThat(b.isInPictureInPictureMode()).isTrue();
    assertThat(b.isInMultiWindowMode()).isTrue();
    idle();

    assertThat(b.getTaskId()).isNotEqualTo(a.getTaskId());
    assertThat(events).contains("B:multiWindow=true");
    assertThat(events).contains("B:pip=true");
    if (RuntimeEnvironment.getApiLevel() >= O) {
      assertThat(lastPipConfig).isNotNull();
      assertThat(lastPipConfig.screenWidthDp).isLessThan(1280);
      assertThat(lastPipConfig.screenHeightDp).isLessThan(800);
    }
    assertThat(events).doesNotContain("B:onStop");
    assertThat(events).contains("A:onResume");
    if (RuntimeEnvironment.getApiLevel() >= Q) {
      assertThat(events).contains("B:topResumed=false");
      assertThat(events).contains("A:topResumed=true");
    } else {
      assertThat(events).contains("B:onPause");
    }

    // Relaunching B expands it back to fullscreen and stops A.
    events.clear();
    a.startActivity(
        new Intent(a, ActivityB.class)
            .addFlags(
                FLAG_ACTIVITY_NEW_TASK
                    | FLAG_ACTIVITY_REORDER_TO_FRONT
                    | FLAG_ACTIVITY_SINGLE_TOP));
    idle();

    assertThat(b.isInPictureInPictureMode()).isFalse();
    assertThat(b.isInMultiWindowMode()).isFalse();
    assertThat(events).contains("B:pip=false");
    assertThat(events).contains("B:multiWindow=false");
    if (RuntimeEnvironment.getApiLevel() >= O) {
      assertThat(lastPipConfig).isNotNull();
      assertThat(lastPipConfig.screenWidthDp).isEqualTo(1280);
    }
    assertThat(events).contains("A:onStop");
    if (RuntimeEnvironment.getApiLevel() >= Q) {
      assertThat(events).contains("B:topResumed=true");
    }
  }

  @Test
  public void explicitMultiWindow_keepsTaskInMultiWindowAfterAdjacentFinishes() {
    ActivityA a = Robolectric.buildActivity(ActivityA.class).setup().get();
    shadowOf(a).setInMultiWindowMode(true);
    assertThat(a.isInMultiWindowMode()).isTrue();

    a.startActivity(
        new Intent(a, ActivityB.class)
            .addFlags(FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_LAUNCH_ADJACENT));
    idle();
    ActivityB b = lastInstanceOf(ActivityB.class);
    assertThat(b.isInMultiWindowMode()).isTrue();

    events.clear();
    b.finish();
    idle();

    assertThat(a.isInMultiWindowMode()).isTrue();
    assertThat(events).doesNotContain("A:multiWindow=false");
  }

  private abstract static class RecordingActivity extends Activity {
    private final String name;
    View content;

    RecordingActivity(String name) {
      this.name = name;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
      super.onCreate(savedInstanceState);
      instances.add(this);
      content = new View(this);
      setContentView(content);
      events.add(name + ":onCreate");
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
    protected void onDestroy() {
      super.onDestroy();
      events.add(name + ":onDestroy");
    }

    @Override
    public void onTopResumedActivityChanged(boolean isTopResumedActivity) {
      super.onTopResumedActivityChanged(isTopResumedActivity);
      events.add(name + ":topResumed=" + isTopResumedActivity);
    }

    @Override
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode, Configuration newConfig) {
      super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig);
      lastMultiWindowConfig = new Configuration(newConfig);
      events.add(name + ":multiWindow=" + isInMultiWindowMode);
    }

    @Override
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode) {
      super.onMultiWindowModeChanged(isInMultiWindowMode);
      if (RuntimeEnvironment.getApiLevel() < O) {
        events.add(name + ":multiWindow=" + isInMultiWindowMode);
      }
    }

    @Override
    public void onPictureInPictureModeChanged(
        boolean isInPictureInPictureMode, Configuration newConfig) {
      super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
      lastPipConfig = new Configuration(newConfig);
      events.add(name + ":pip=" + isInPictureInPictureMode);
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode) {
      super.onPictureInPictureModeChanged(isInPictureInPictureMode);
      if (RuntimeEnvironment.getApiLevel() < O) {
        events.add(name + ":pip=" + isInPictureInPictureMode);
      }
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

  public static class SingleTaskActivity extends RecordingActivity {
    public SingleTaskActivity() {
      super("SingleTask");
    }
  }
}
