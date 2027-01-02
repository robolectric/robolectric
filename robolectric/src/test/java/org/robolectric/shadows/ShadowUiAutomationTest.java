package org.robolectric.shadows;

import static com.google.common.truth.Truth.assertThat;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.Instrumentation;
import android.app.Presentation;
import android.app.UiAutomation;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.Build.VERSION_CODES;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.common.collect.Range;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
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
  public void takeScreenshot_windowWithDimBehind_dimsWhatIsBelow() {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      View content = new View(controller.get());
      content.setBackgroundColor(Color.WHITE);
      controller.get().setContentView(content);
      View dimming = new View(controller.get());
      dimming.setBackgroundColor(Color.BLUE);
      WindowManager.LayoutParams params =
          new WindowManager.LayoutParams(
              100,
              100,
              WindowManager.LayoutParams.TYPE_APPLICATION,
              WindowManager.LayoutParams.FLAG_DIM_BEHIND,
              PixelFormat.TRANSLUCENT);
      params.dimAmount = 0.5f;
      controller.get().getWindowManager().addView(dimming, params);
      ShadowLooper.idleMainLooper();

      Bitmap screenshot = uiAutomation.takeScreenshot();

      // Below the dimming window, white is dimmed to half grey; the window itself is not.
      int below = screenshot.getPixel(screenshot.getWidth() - 5, screenshot.getHeight() - 5);
      assertThat(Color.alpha(below)).isEqualTo(255);
      assertThat(Color.red(below)).isIn(Range.closed(126, 129));
      assertThat(Color.green(below)).isEqualTo(Color.red(below));
      assertThat(Color.blue(below)).isEqualTo(Color.red(below));
      int[] location = new int[2];
      dimming.getLocationOnScreen(location);
      assertThat(screenshot.getPixel(location[0] + 50, location[1] + 50)).isEqualTo(Color.BLUE);
      controller.get().getWindowManager().removeViewImmediate(dimming);
    }
  }

  @Test
  @Config(minSdk = VERSION_CODES.O)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void takeScreenshot_dialog_dimsTheActivityByTheThemeAmount() {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      View content = new View(controller.get());
      content.setBackgroundColor(Color.WHITE);
      controller.get().setContentView(content);
      Dialog dialog = new Dialog(controller.get());
      View dialogContent = new View(dialog.getContext());
      dialogContent.setBackgroundColor(Color.BLUE);
      dialog.setContentView(dialogContent, new ViewGroup.LayoutParams(100, 100));
      dialog.show();
      ShadowLooper.idleMainLooper();
      TypedArray theme =
          dialog
              .getContext()
              .obtainStyledAttributes(
                  // Sorted by attribute id, as obtainStyledAttributes requires.
                  new int[] {
                    android.R.attr.backgroundDimAmount, android.R.attr.backgroundDimEnabled
                  });
      // As in PhoneWindow, a floating window such as a dialog dims unless its theme says not to.
      boolean dimEnabled = theme.getBoolean(1, /* defValue= */ true);
      float dimAmount = theme.getFloat(0, 0f);
      theme.recycle();

      Bitmap screenshot = uiAutomation.takeScreenshot();

      // The dialog's theme turns on dimming; the activity is dimmed by the theme's amount.
      assertThat(dimEnabled).isTrue();
      assertThat(dimAmount).isGreaterThan(0f);
      int expected = Math.round(255 * (1 - dimAmount));
      int below = screenshot.getPixel(5, screenshot.getHeight() - 5);
      assertThat(Color.alpha(below)).isEqualTo(255);
      assertThat(Color.red(below)).isIn(Range.closed(expected - 2, expected + 2));
      assertThat(Color.green(below)).isEqualTo(Color.red(below));
      assertThat(Color.blue(below)).isEqualTo(Color.red(below));
      int[] location = new int[2];
      dialogContent.getLocationOnScreen(location);
      assertThat(screenshot.getPixel(location[0] + 50, location[1] + 50)).isEqualTo(Color.BLUE);
      dialog.dismiss();
    }
  }

  @Test
  @Config(minSdk = VERSION_CODES.O)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void takeScreenshot_dimBehindWithNothingBelow_leavesTheScreenEmpty() {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      View content = new View(controller.get());
      content.setBackgroundColor(Color.WHITE);
      controller.get().setContentView(content);
      controller.pause().stop();
      View dimming = new View(controller.get());
      dimming.setBackgroundColor(Color.BLUE);
      WindowManager.LayoutParams params =
          new WindowManager.LayoutParams(
              100,
              100,
              WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
              WindowManager.LayoutParams.FLAG_DIM_BEHIND,
              PixelFormat.TRANSLUCENT);
      params.dimAmount = 0.5f;
      controller.get().getWindowManager().addView(dimming, params);
      ShadowLooper.idleMainLooper();

      Bitmap screenshot = uiAutomation.takeScreenshot();

      // The stopped activity is not drawn, so nothing is below the dimming window to dim.
      assertThat(screenshot.getPixel(screenshot.getWidth() - 5, screenshot.getHeight() - 5))
          .isEqualTo(Color.TRANSPARENT);
      controller.get().getWindowManager().removeViewImmediate(dimming);
    }
  }

  @Test
  @Config(minSdk = VERSION_CODES.O)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void takeScreenshot_windowWithoutDimBehind_leavesWhatIsBelow() {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      View content = new View(controller.get());
      content.setBackgroundColor(Color.WHITE);
      controller.get().setContentView(content);
      View overlay = new View(controller.get());
      overlay.setBackgroundColor(Color.BLUE);
      WindowManager.LayoutParams params =
          new WindowManager.LayoutParams(
              100, 100, WindowManager.LayoutParams.TYPE_APPLICATION, 0, PixelFormat.TRANSLUCENT);
      params.dimAmount = 0.5f;
      controller.get().getWindowManager().addView(overlay, params);
      ShadowLooper.idleMainLooper();

      Bitmap screenshot = uiAutomation.takeScreenshot();

      assertThat(screenshot.getPixel(screenshot.getWidth() - 5, screenshot.getHeight() - 5))
          .isEqualTo(Color.WHITE);
      controller.get().getWindowManager().removeViewImmediate(overlay);
    }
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
}
