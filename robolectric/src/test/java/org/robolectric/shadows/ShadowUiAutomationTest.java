package org.robolectric.shadows;

import static com.google.common.truth.Truth.assertThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.app.Presentation;
import android.app.UiAutomation;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.Build.VERSION_CODES;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.common.io.ByteStreams;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.testing.TestActivity;

/** Test for {@link ShadowUiAutomation}. */
@RunWith(AndroidJUnit4.class)
public class ShadowUiAutomationTest {

  @Test
  @Config(minSdk = VERSION_CODES.P)
  public void grantRuntimePermission_grantsPermission() {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    Context context = ApplicationProvider.getApplicationContext();
    String packageName = context.getPackageName();
    assertThat(context.checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES))
        .isEqualTo(PackageManager.PERMISSION_DENIED);
    assertThat(context.checkSelfPermission(android.Manifest.permission.READ_MEDIA_VIDEO))
        .isEqualTo(PackageManager.PERMISSION_DENIED);

    uiAutomation.grantRuntimePermission(packageName, android.Manifest.permission.READ_MEDIA_IMAGES);
    uiAutomation.grantRuntimePermission(packageName, android.Manifest.permission.READ_MEDIA_VIDEO);

    assertThat(context.checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES))
        .isEqualTo(PackageManager.PERMISSION_GRANTED);
    assertThat(context.checkSelfPermission(android.Manifest.permission.READ_MEDIA_VIDEO))
        .isEqualTo(PackageManager.PERMISSION_GRANTED);
  }

  @Test
  public void setAnimationScale_zero() throws Exception {
    assertAnimationScale(0);
  }

  private void assertAnimationScale(float scale) throws Exception {
    ShadowUiAutomation.setAnimationScaleCompat(scale);

    ContentResolver cr = ApplicationProvider.getApplicationContext().getContentResolver();
    assertThat(Settings.Global.getFloat(cr, Settings.Global.ANIMATOR_DURATION_SCALE))
        .isEqualTo(scale);
    assertThat(Settings.Global.getFloat(cr, Settings.Global.TRANSITION_ANIMATION_SCALE))
        .isEqualTo(scale);
    assertThat(Settings.Global.getFloat(cr, Settings.Global.WINDOW_ANIMATION_SCALE))
        .isEqualTo(scale);
  }

  @Test
  public void setAnimationScale_one() throws Exception {
    assertAnimationScale(1);
  }

  @Test
  public void setRotation_freeze90_rotatesToLandscape() {
    assertRotation(
        UiAutomation.ROTATION_FREEZE_90, Surface.ROTATION_90, Configuration.ORIENTATION_LANDSCAPE);
  }

  private void assertRotation(
      int requestedRotation, int expectedRotation, int expectedOrientation) {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();

    uiAutomation.setRotation(requestedRotation);

    assertThat(ShadowDisplay.getDefaultDisplay().getRotation()).isEqualTo(expectedRotation);
    assertThat(Resources.getSystem().getConfiguration().orientation).isEqualTo(expectedOrientation);
  }

  @Test
  public void setRotation_freeze180_rotatesToPortrait() {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();

    uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_180);

    assertThat(ShadowDisplay.getDefaultDisplay().getRotation()).isEqualTo(Surface.ROTATION_180);
    assertThat(Resources.getSystem().getConfiguration().orientation)
        .isEqualTo(Configuration.ORIENTATION_PORTRAIT);
  }

  @Test
  public void setRotation_freezeCurrent_doesNothing() {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();

    uiAutomation.setRotation(UiAutomation.ROTATION_FREEZE_CURRENT);

    assertThat(ShadowDisplay.getDefaultDisplay().getRotation()).isEqualTo(Surface.ROTATION_0);
    assertThat(Resources.getSystem().getConfiguration().orientation)
        .isEqualTo(Configuration.ORIENTATION_PORTRAIT);
  }

  @LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
  @Test
  public void setAnimationScale_zero_instrumentationTestLooperMode() throws Exception {
    assertAnimationScale(0);
  }

  @LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
  @Test
  public void setRotation_freeze90_rotatesToLandscape_instrumentationTestLooperMode() {
    assertRotation(
        UiAutomation.ROTATION_FREEZE_90, Surface.ROTATION_90, Configuration.ORIENTATION_LANDSCAPE);
  }

  @Test
  @Config(minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void getRootInActiveWindow_noActiveWindow_returnsNull() {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();

    assertThat(uiAutomation.getRootInActiveWindow()).isNull();
  }

  @Test
  @Config(minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void getRootInActiveWindow_activeActivity_queriesHierarchyAndPerformsAction() {
    UiAutomation uiAutomation =
        InstrumentationRegistry.getInstrumentation()
            .getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      Activity activity = controller.get();
      LinearLayout layout = new LinearLayout(activity);
      TextView label = new TextView(activity);
      label.setId(android.R.id.text1);
      label.setText("Hello Accessibility");
      Button button = new Button(activity);
      button.setText("Submit");
      AtomicBoolean clicked = new AtomicBoolean(false);
      button.setOnClickListener(v -> clicked.set(true));
      layout.addView(label);
      layout.addView(button);
      activity.setContentView(layout);
      ShadowLooper.idleMainLooper();

      AccessibilityNodeInfo root = uiAutomation.getRootInActiveWindow();

      assertThat(root).isNotNull();
      assertThat(root.isSealed()).isTrue();
      assertThat(root.getChildCount()).isGreaterThan(0);
      assertThat(root.getChild(0)).isNotNull();

      List<AccessibilityNodeInfo> byId =
          root.findAccessibilityNodeInfosByViewId("android:id/text1");
      assertThat(byId).hasSize(1);
      assertThat(byId.get(0).getText().toString()).isEqualTo("Hello Accessibility");

      List<AccessibilityNodeInfo> buttons = root.findAccessibilityNodeInfosByText("Submit");
      assertThat(buttons).hasSize(1);
      assertThat(buttons.get(0).performAction(AccessibilityNodeInfo.ACTION_CLICK)).isTrue();
      ShadowLooper.idleMainLooper();
      assertThat(clicked.get()).isTrue();
    }
  }

  @Test
  @Config(minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void getRootInActiveWindow_dialogShownHiddenAndDismissed_tracksActiveWindow() {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      Activity activity = controller.get();
      TextView activityText = new TextView(activity);
      activityText.setText("Activity Content");
      activity.setContentView(activityText);
      ShadowLooper.idleMainLooper();

      AlertDialog dialog = new AlertDialog.Builder(activity).setMessage("Dialog Content").show();
      ShadowLooper.idleMainLooper();

      AccessibilityNodeInfo dialogRoot = uiAutomation.getRootInActiveWindow();
      assertThat(dialogRoot).isNotNull();
      assertThat(dialogRoot.findAccessibilityNodeInfosByText("Dialog Content")).hasSize(1);
      assertThat(dialogRoot.findAccessibilityNodeInfosByText("Activity Content")).isEmpty();

      dialog.hide();
      AccessibilityNodeInfo rootAfterHide = uiAutomation.getRootInActiveWindow();
      assertThat(rootAfterHide).isNotNull();
      assertThat(rootAfterHide.findAccessibilityNodeInfosByText("Activity Content")).hasSize(1);
      assertThat(rootAfterHide.findAccessibilityNodeInfosByText("Dialog Content")).isEmpty();

      dialog.show();
      ShadowLooper.idleMainLooper();
      AccessibilityNodeInfo rootAfterReshow = uiAutomation.getRootInActiveWindow();
      assertThat(rootAfterReshow).isNotNull();
      assertThat(rootAfterReshow.findAccessibilityNodeInfosByText("Dialog Content")).hasSize(1);

      dialog.dismiss();
      ShadowLooper.idleMainLooper();
      AccessibilityNodeInfo rootAfterDismiss = uiAutomation.getRootInActiveWindow();
      assertThat(rootAfterDismiss).isNotNull();
      assertThat(rootAfterDismiss.findAccessibilityNodeInfosByText("Activity Content")).hasSize(1);
      assertThat(rootAfterDismiss.findAccessibilityNodeInfosByText("Dialog Content")).isEmpty();
    }
  }

  @Test
  @Config(minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void getRootInActiveWindow_dialogButtonBoundsInScreen_matchesInjectInputEvent() {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      Activity activity = controller.get();
      AtomicBoolean dialogButtonClicked = new AtomicBoolean(false);
      AlertDialog dialog =
          new AlertDialog.Builder(activity)
              .setMessage("Confirm action?")
              .setPositiveButton("OK", (d, which) -> dialogButtonClicked.set(true))
              .show();
      ShadowLooper.idleMainLooper();

      AccessibilityNodeInfo dialogRoot = uiAutomation.getRootInActiveWindow();
      assertThat(dialogRoot).isNotNull();
      List<AccessibilityNodeInfo> okNodes = dialogRoot.findAccessibilityNodeInfosByText("OK");
      assertThat(okNodes).hasSize(1);

      Rect bounds = new Rect();
      okNodes.get(0).getBoundsInScreen(bounds);
      assertThat(bounds.isEmpty()).isFalse();

      long downTime = SystemClock.uptimeMillis();
      MotionEvent down =
          MotionEvent.obtain(
              downTime,
              downTime,
              MotionEvent.ACTION_DOWN,
              bounds.exactCenterX(),
              bounds.exactCenterY(),
              0);
      down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
      MotionEvent up =
          MotionEvent.obtain(
              downTime,
              downTime + 10,
              MotionEvent.ACTION_UP,
              bounds.exactCenterX(),
              bounds.exactCenterY(),
              0);
      up.setSource(InputDevice.SOURCE_TOUCHSCREEN);

      uiAutomation.injectInputEvent(down, true);
      uiAutomation.injectInputEvent(up, true);
      down.recycle();
      up.recycle();
      ShadowLooper.idleMainLooper();

      assertThat(dialogButtonClicked.get()).isTrue();
      assertThat(dialog.isShowing()).isFalse();
    }
  }

  @Test
  @Config(minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void getRootInActiveWindow_nonFocusableOverlay_returnsUnderlyingActivityRoot() {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      Activity activity = controller.get();
      TextView activityText = new TextView(activity);
      activityText.setText("Underlying Activity");
      activity.setContentView(activityText);

      TextView overlayView = new TextView(activity);
      overlayView.setText("Non-focusable Overlay");
      WindowManager.LayoutParams overlayParams =
          new WindowManager.LayoutParams(
              100,
              100,
              WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
              WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
              /* _format= */ 0);
      overlayParams.token = activity.getWindow().getDecorView().getWindowToken();
      activity.getWindowManager().addView(overlayView, overlayParams);
      ShadowLooper.idleMainLooper();

      AccessibilityNodeInfo root = uiAutomation.getRootInActiveWindow();

      assertThat(root).isNotNull();
      assertThat(root.findAccessibilityNodeInfosByText("Underlying Activity")).hasSize(1);
      assertThat(root.findAccessibilityNodeInfosByText("Non-focusable Overlay")).isEmpty();

      activity.getWindowManager().removeViewImmediate(overlayView);
    }
  }

  @Test
  @Config(minSdk = VERSION_CODES.Q)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void takeScreenshot_presentationOnSecondaryDisplay_isNotDrawn() {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      View content = new View(controller.get());
      content.setBackgroundColor(Color.RED);
      controller.get().setContentView(content);
      Presentation presentation = showPresentation(controller.get(), Color.BLUE, null);
      ShadowLooper.idleMainLooper();

      Bitmap screenshot = uiAutomation.takeScreenshot();

      assertThat(screenshot.getPixel(screenshot.getWidth() / 2, screenshot.getHeight() / 2))
          .isEqualTo(Color.RED);
      presentation.dismiss();
    }
  }

  @Test
  @Config(minSdk = VERSION_CODES.Q)
  public void injectInputEvent_presentationOnSecondaryDisplay_touchGoesToDefaultDisplay() {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      AtomicBoolean activityTouched = new AtomicBoolean();
      AtomicBoolean presentationTouched = new AtomicBoolean();
      View content = new View(controller.get());
      content.setOnTouchListener((v, e) -> activityTouched.getAndSet(true) || true);
      controller.get().setContentView(content);
      Presentation presentation =
          showPresentation(controller.get(), Color.BLUE, presentationTouched);
      ShadowLooper.idleMainLooper();
      int[] location = new int[2];
      content.getLocationOnScreen(location);
      float x = location[0] + content.getWidth() / 2f;
      float y = location[1] + content.getHeight() / 2f;
      long downTime = SystemClock.uptimeMillis();
      MotionEvent down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0);
      down.setSource(InputDevice.SOURCE_TOUCHSCREEN);

      uiAutomation.injectInputEvent(down, true);
      down.recycle();

      assertThat(activityTouched.get()).isTrue();
      assertThat(presentationTouched.get()).isFalse();
      presentation.dismiss();
    }
  }

  @Test
  @Config(minSdk = VERSION_CODES.Q)
  public void injectInputEvent_activityOnlyOnSecondaryDisplay_eventWithoutDisplay_isDelivered() {
    int displayId = ShadowDisplayManager.addDisplay("w400dp-h600dp");
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(
                Activity.class,
                /* intent= */ null,
                ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle())
            .setup()) {
      AtomicBoolean touched = new AtomicBoolean();
      View content = new View(controller.get());
      content.setOnTouchListener((v, e) -> touched.getAndSet(true) || true);
      controller.get().setContentView(content);
      ShadowLooper.idleMainLooper();
      int[] location = new int[2];
      content.getLocationOnScreen(location);
      long downTime = SystemClock.uptimeMillis();
      MotionEvent down =
          MotionEvent.obtain(
              downTime,
              downTime,
              MotionEvent.ACTION_DOWN,
              location[0] + content.getWidth() / 2f,
              location[1] + content.getHeight() / 2f,
              0);
      down.setSource(InputDevice.SOURCE_TOUCHSCREEN);

      uiAutomation.injectInputEvent(down, true);
      down.recycle();

      assertThat(touched.get()).isTrue();
    }
  }

  private static Presentation showPresentation(Context context, int color, AtomicBoolean touched) {
    int displayId = ShadowDisplayManager.addDisplay("w2000dp-h2000dp");
    DisplayManager displayManager = context.getSystemService(DisplayManager.class);
    Presentation presentation = new Presentation(context, displayManager.getDisplay(displayId));
    View view = new View(presentation.getContext());
    view.setBackgroundColor(color);
    if (touched != null) {
      view.setOnTouchListener((v, e) -> touched.getAndSet(true) || true);
    }
    presentation.setContentView(view);
    presentation.show();
    return presentation;
  }

  @Test
  @Config(minSdk = VERSION_CODES.O)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void takeScreenshot_pausedActivity_isDrawn() {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      View content = new View(controller.get());
      content.setBackgroundColor(Color.RED);
      controller.get().setContentView(content);
      ShadowLooper.idleMainLooper();

      // A paused activity is still visible, such as one below a dialog or transparent activity.
      controller.pause();
      ShadowLooper.idleMainLooper();
      Bitmap screenshot = uiAutomation.takeScreenshot();

      assertThat(screenshot.getPixel(screenshot.getWidth() / 2, screenshot.getHeight() / 2))
          .isEqualTo(Color.RED);
    }
  }

  @Test
  @Config(minSdk = VERSION_CODES.O)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void takeScreenshot_stoppedActivity_isNotDrawn() {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      View content = new View(controller.get());
      content.setBackgroundColor(Color.RED);
      controller.get().setContentView(content);
      ShadowLooper.idleMainLooper();

      controller.pause().stop();
      ShadowLooper.idleMainLooper();
      Bitmap screenshot = uiAutomation.takeScreenshot();

      assertThat(screenshot.getPixel(screenshot.getWidth() / 2, screenshot.getHeight() / 2))
          .isNotEqualTo(Color.RED);
    }
  }

  @Test
  @Config(minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void getRootInActiveWindow_stoppedActivity_returnsNull() {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      assertThat(uiAutomation.getRootInActiveWindow()).isNotNull();

      controller.pause().stop();
      ShadowLooper.idleMainLooper();

      assertThat(uiAutomation.getRootInActiveWindow()).isNull();
    }
  }

  @Test
  @Config(minSdk = VERSION_CODES.VANILLA_ICE_CREAM)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void getRootInActiveWindow_prefetchingStrategy_returnsActiveRoot() {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      TextView textView = new TextView(controller.get());
      textView.setText("Prefetched Content");
      controller.get().setContentView(textView);
      ShadowLooper.idleMainLooper();

      AccessibilityNodeInfo root =
          uiAutomation.getRootInActiveWindow(
              AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_HYBRID);

      assertThat(root).isNotNull();
      assertThat(root.findAccessibilityNodeInfosByText("Prefetched Content")).hasSize(1);
    }
  }

  @LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
  @Test
  @Config(minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void getRootInActiveWindow_instrumentationTestLooperMode() {
    Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    UiAutomation uiAutomation = instrumentation.getUiAutomation();
    AtomicBoolean clicked = new AtomicBoolean(false);
    AtomicReference<ActivityController<TestActivity>> controller = new AtomicReference<>();
    instrumentation.runOnMainSync(() -> {
      controller.set(Robolectric.buildActivity(TestActivity.class).setup());
      Activity activity = controller.get().get();
      Button button = new Button(activity);
      button.setText("Instrumentation Button");
      button.setOnClickListener(v -> clicked.set(true));
      activity.setContentView(button);
    });
    try {
      instrumentation.waitForIdleSync();

      AccessibilityNodeInfo root = uiAutomation.getRootInActiveWindow();

      assertThat(root).isNotNull();
      assertThat(root.getChildCount()).isGreaterThan(0);
      List<AccessibilityNodeInfo> buttons =
          root.findAccessibilityNodeInfosByText("Instrumentation Button");
      assertThat(buttons).hasSize(1);
      assertThat(buttons.get(0).performAction(AccessibilityNodeInfo.ACTION_CLICK)).isTrue();
      instrumentation.waitForIdleSync();
      assertThat(clicked.get()).isTrue();
    } finally {
      instrumentation.runOnMainSync(() -> controller.get().close());
    }
  }

  @Test
  @Config(qualifiers = "w400dp-h800dp-port-mdpi")
  public void executeShellCommand_wmSize_overridesTheDisplaySize() throws Exception {
    assertThat(executeShellCommand("wm size")).isEqualTo("Physical size: 400x800\n");

    assertThat(executeShellCommand("wm size 1000x600")).isEmpty();

    Configuration configuration = Resources.getSystem().getConfiguration();
    assertThat(configuration.screenWidthDp).isEqualTo(1000);
    assertThat(configuration.screenHeightDp).isEqualTo(600);
    assertThat(configuration.smallestScreenWidthDp).isEqualTo(600);
    assertThat(configuration.screenLayout & Configuration.SCREENLAYOUT_SIZE_MASK)
        .isEqualTo(Configuration.SCREENLAYOUT_SIZE_LARGE);
    assertThat(configuration.orientation).isEqualTo(Configuration.ORIENTATION_LANDSCAPE);
    Point realSize = new Point();
    ShadowDisplay.getDefaultDisplay().getRealSize(realSize);
    assertThat(realSize).isEqualTo(new Point(1000, 600));
    assertThat(executeShellCommand("wm size"))
        .isEqualTo("Physical size: 400x800\nOverride size: 1000x600\n");

    executeShellCommand("wm size reset");

    assertThat(Resources.getSystem().getConfiguration().screenWidthDp).isEqualTo(400);
    assertThat(Resources.getSystem().getConfiguration().smallestScreenWidthDp).isEqualTo(400);
    assertThat(executeShellCommand("wm size")).isEqualTo("Physical size: 400x800\n");
  }

  @Test
  @Config(qualifiers = "420dpi-1080x1920")
  public void executeShellCommand_wmSizeAndDensityAtNonIntegerDensity_preservesExactPixels()
      throws Exception {
    assertThat(executeShellCommand("wm size")).isEqualTo("Physical size: 1080x1920\n");

    executeShellCommand("wm size 800x1200");
    assertThat(executeShellCommand("wm size"))
        .isEqualTo("Physical size: 1080x1920\nOverride size: 800x1200\n");

    executeShellCommand("wm size reset");
    assertThat(executeShellCommand("wm size")).isEqualTo("Physical size: 1080x1920\n");

    executeShellCommand("wm density 440");
    assertThat(executeShellCommand("wm size")).isEqualTo("Physical size: 1080x1920\n");
    assertThat(executeShellCommand("wm density"))
        .isEqualTo("Physical density: 420\nOverride density: 440\n");
  }

  @Test
  @Config(qualifiers = "w400dp-h800dp-port-mdpi")
  public void executeShellCommand_wmSizeOnRotatedDisplay_appliesToNaturalDimensions()
      throws Exception {
    RuntimeEnvironment.setQualifiers("+land");

    assertThat(executeShellCommand("wm size")).isEqualTo("Physical size: 400x800\n");

    executeShellCommand("wm size 500x900");

    assertThat(executeShellCommand("wm size"))
        .isEqualTo("Physical size: 400x800\nOverride size: 500x900\n");
    Point realSize = new Point();
    ShadowDisplay.getDefaultDisplay().getRealSize(realSize);
    assertThat(realSize).isEqualTo(new Point(900, 500));
  }

  @Test
  @Config(qualifiers = "w400dp-h800dp-port-xhdpi")
  public void executeShellCommand_wmSizeInDp_usesTheDisplaysDensity() throws Exception {
    executeShellCommand("wm size 600dpx300dp");

    assertThat(Resources.getSystem().getConfiguration().screenWidthDp).isEqualTo(600);
    Point realSize = new Point();
    ShadowDisplay.getDefaultDisplay().getRealSize(realSize);
    assertThat(realSize).isEqualTo(new Point(1200, 600));
  }

  @Test
  @Config(qualifiers = "w400dp-h800dp-port-mdpi")
  public void executeShellCommand_wmDensity_overridesTheDensityOfTheSameDisplaySize()
      throws Exception {
    assertThat(executeShellCommand("wm density")).isEqualTo("Physical density: 160\n");

    executeShellCommand("wm density 320");

    Configuration configuration = Resources.getSystem().getConfiguration();
    assertThat(configuration.densityDpi).isEqualTo(320);
    assertThat(configuration.screenWidthDp).isEqualTo(200);
    Point realSize = new Point();
    ShadowDisplay.getDefaultDisplay().getRealSize(realSize);
    assertThat(realSize).isEqualTo(new Point(400, 800));
    assertThat(executeShellCommand("wm density"))
        .isEqualTo("Physical density: 160\nOverride density: 320\n");

    executeShellCommand("wm density reset");

    assertThat(Resources.getSystem().getConfiguration().densityDpi).isEqualTo(160);
  }

  @Test
  public void executeShellCommand_wmSizeOnAnotherDisplay_changesThatDisplay() throws Exception {
    int displayId = ShadowDisplayManager.addDisplay("w500dp-h900dp-mdpi");
    int defaultWidthDp = Resources.getSystem().getConfiguration().screenWidthDp;

    executeShellCommand("wm size 1000x600 -d " + displayId);

    assertThat(executeShellCommand("wm size -d " + displayId))
        .isEqualTo("Physical size: 500x900\nOverride size: 1000x600\n");
    assertThat(Resources.getSystem().getConfiguration().screenWidthDp).isEqualTo(defaultWidthDp);
  }

  @Test
  @Config(qualifiers = "w400dp-h800dp-port-mdpi")
  public void executeShellCommand_wmSizeInvalidAndClamped_matchesAosp() throws Exception {
    assertThat(executeShellCommand("wm size 100")).isEqualTo("Error: bad size 100\n");
    assertThat(executeShellCommand("wm size x100")).isEqualTo("Error: bad size x100\n");

    // AOSP DisplayContent#getValidForcedSize clamps non-negative values to >= 200px.
    assertThat(executeShellCommand("wm size 0x100")).isEmpty();
    assertThat(executeShellCommand("wm size"))
        .isEqualTo("Physical size: 400x800\nOverride size: 200x200\n");

    // Negative values clear the forced display size.
    assertThat(executeShellCommand("wm size -100x200")).isEmpty();
    assertThat(executeShellCommand("wm size")).isEqualTo("Physical size: 400x800\n");
  }

  @Test
  public void executeShellCommand_unknownCommand_outputsNothing() throws Exception {
    assertThat(executeShellCommand("ls")).isEmpty();
  }

  private static String executeShellCommand(String command) throws IOException {
    ParcelFileDescriptor output =
        InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command);
    try (InputStream inputStream = new ParcelFileDescriptor.AutoCloseInputStream(output)) {
      return new String(ByteStreams.toByteArray(inputStream), UTF_8);
    }
  }
}
