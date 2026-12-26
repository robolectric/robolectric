package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.R;
import static android.os.Build.VERSION_CODES.S;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Robolectric.buildActivity;
import static org.robolectric.shadows.ShadowLooper.idleMainLooper;
import static org.robolectric.shadows.SystemUi.GESTURAL_NAVIGATION;
import static org.robolectric.shadows.SystemUi.STANDARD_STATUS_BAR;
import static org.robolectric.shadows.SystemUi.THREE_BUTTON_NAVIGATION;
import static org.robolectric.shadows.SystemUi.systemUiForDefaultDisplay;

import android.app.Activity;
import android.content.ClipData;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.IBinder;
import android.view.DisplayCutout;
import android.view.MotionEvent;
import android.view.SurfaceControlViewHost;
import android.view.View;
import android.view.View.DragShadowBuilder;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import javax.annotation.Nullable;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.GraphicsMode.Mode;
import org.robolectric.junit.rules.SetSystemPropertyRule;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.SystemUi.NavigationBar;
import org.robolectric.shadows.SystemUi.StatusBar;

@RunWith(AndroidJUnit4.class)
@GraphicsMode(Mode.LEGACY)
public class ShadowWindowManagerGlobalTest {
  private static final int CUTOUT_DEPTH = 100;
  private static final Rect CUTOUT_BOUNDS = new Rect(110, 0, 210, CUTOUT_DEPTH);

  @Rule public SetSystemPropertyRule setSystemPropertyRule = new SetSystemPropertyRule();

  @Before
  public void setup() {
    setSystemPropertyRule.set("robolectric.areWindowsMarkedVisible", "true");
  }

  @Test
  public void getWindowSession_shouldReturnSession() {
    assertThat(ShadowWindowManagerGlobal.getWindowSession()).isNotNull();
  }

  @Test
  public void startDragAndDrop_withoutClipData_startsDrag() {
    ShadowWindowManagerGlobal.clearLastDragClipData();
    View view =
        Robolectric.buildActivity(DragActivity.class)
            .setup()
            .get()
            .findViewById(android.R.id.content);

    boolean started = view.startDragAndDrop(null, new DragShadowBuilder(view), null, 0);

    assertThat(started).isTrue();
    assertThat(ShadowWindowManagerGlobal.getLastDragClipData()).isNull();
  }

  @Test
  public void getLastDragClipData() {
    MotionEvent downEvent = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 12f, 34f, 0);
    Robolectric.buildActivity(DragActivity.class)
        .setup()
        .get()
        .findViewById(android.R.id.content)
        .dispatchTouchEvent(downEvent);

    assertThat(ShadowWindowManagerGlobal.getLastDragClipData()).isNotNull();
  }

  @Test
  @Config(minSdk = CINNAMON_BUN)
  public void getLastDragClipData_withoutAreWindowsMarkedVisible() {
    setSystemPropertyRule.set("robolectric.areWindowsMarkedVisible", "false");
    MotionEvent downEvent = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 12f, 34f, 0);
    Robolectric.buildActivity(DragActivity.class)
        .setup()
        .get()
        .findViewById(android.R.id.content)
        .dispatchTouchEvent(downEvent);

    assertThat(ShadowWindowManagerGlobal.getLastDragClipData()).isNotNull();
  }

  @Test
  public void windowIsVisible() {
    View decorView =
        Robolectric.buildActivity(DragActivity.class).setup().get().getWindow().getDecorView();

    assertThat(decorView.getWindowVisibility()).isEqualTo(View.VISIBLE);
  }

  @Test
  @Config(minSdk = CINNAMON_BUN)
  @GraphicsMode(Mode.NATIVE)
  public void getLastDragClipData_nativeGraphics() {
    MotionEvent downEvent = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 12f, 34f, 0);
    Robolectric.buildActivity(DragActivity.class)
        .setup()
        .get()
        .findViewById(android.R.id.content)
        .dispatchTouchEvent(downEvent);

    assertThat(ShadowWindowManagerGlobal.getLastDragClipData()).isNotNull();
  }

  @Test
  public void windowIsNotVisible_withoutAreWindowsMarkedVisible() {
    setSystemPropertyRule.set("robolectric.areWindowsMarkedVisible", "false");
    View decorView =
        Robolectric.buildActivity(DragActivity.class).setup().get().getWindow().getDecorView();

    assertThat(decorView.getWindowVisibility()).isEqualTo(View.GONE);
  }

  static final class DragActivity extends Activity {
    @Override
    protected void onCreate(@Nullable Bundle bundle) {
      super.onCreate(bundle);
      View contentView = new View(this);
      contentView.setOnTouchListener((view, motionEvent) -> {
        if (motionEvent.getActionMasked() == MotionEvent.ACTION_DOWN) {
          ClipData clipData = ClipData.newPlainText("label", "text");
          DragShadowBuilder dragShadowBuilder = new DragShadowBuilder(view);
          view.startDragAndDrop(clipData, dragShadowBuilder, null, 0);
        }
        return true;
      });
      setContentView(contentView);
    }
  }

  @Test
  public void windowInsets() {
    systemUiForDefaultDisplay().setBehavior(STANDARD_STATUS_BAR, THREE_BUTTON_NAVIGATION);
    ActivityController<WindowInsetsActivity> controller = buildActivity(WindowInsetsActivity.class);

    controller.setup();
    idleMainLooper();

    StatusBar statusBar = systemUiForDefaultDisplay().getStatusBar();
    NavigationBar navBar = systemUiForDefaultDisplay().getNavigationBar();
    assertThat(controller.get().systemInsets)
        .isEqualTo(new Rect(0, statusBar.getSize(), 0, navBar.getSize()));
    assertThat(controller.get().windowInsets).isNotNull();
  }

  @Config(minSdk = UPSIDE_DOWN_CAKE)
  @Test
  public void windowInsets_gestureNavigation_suppressesNavigationBarScrim() {
    systemUiForDefaultDisplay().setBehavior(STANDARD_STATUS_BAR, GESTURAL_NAVIGATION);
    ActivityController<WindowInsetsActivity> controller = buildActivity(WindowInsetsActivity.class);

    controller.setup();
    idleMainLooper();

    assertThat(
            controller.get().windowInsets.getSuppressScrimTypes()
                & WindowInsets.Type.navigationBars())
        .isNotEqualTo(0);
  }

  @Config(minSdk = UPSIDE_DOWN_CAKE)
  @Test
  public void windowInsets_buttonNavigation_keepsNavigationBarScrim() {
    systemUiForDefaultDisplay().setBehavior(STANDARD_STATUS_BAR, THREE_BUTTON_NAVIGATION);
    ActivityController<WindowInsetsActivity> controller = buildActivity(WindowInsetsActivity.class);

    controller.setup();
    idleMainLooper();

    assertThat(
            controller.get().windowInsets.getSuppressScrimTypes()
                & WindowInsets.Type.navigationBars())
        .isEqualTo(0);
  }

  @Config(minSdk = R)
  @Test
  public void windowInsetsController_hideStatusBar() {
    systemUiForDefaultDisplay().setBehavior(STANDARD_STATUS_BAR, THREE_BUTTON_NAVIGATION);
    ActivityController<WindowInsetsActivity> controller = buildActivity(WindowInsetsActivity.class);
    controller.setup();
    idleMainLooper();

    controller.get().getWindow().getInsetsController().hide(WindowInsets.Type.statusBars());
    idleMainLooper();

    assertThat(controller.get().windowInsets.getInsets(WindowInsets.Type.statusBars()).top)
        .isEqualTo(0);
    assertThat(controller.get().windowInsets.isVisible(WindowInsets.Type.statusBars())).isFalse();
    assertThat(controller.get().windowInsets.isVisible(WindowInsets.Type.navigationBars()))
        .isTrue();
  }

  @Config(minSdk = R)
  @Test
  public void windowInsetsController_hideSystemBars() {
    systemUiForDefaultDisplay().setBehavior(STANDARD_STATUS_BAR, THREE_BUTTON_NAVIGATION);
    ActivityController<WindowInsetsActivity> controller = buildActivity(WindowInsetsActivity.class);
    controller.setup();
    idleMainLooper();

    controller.get().getWindow().getInsetsController().hide(WindowInsets.Type.systemBars());
    idleMainLooper();

    assertThat(controller.get().windowInsets.isVisible(WindowInsets.Type.statusBars())).isFalse();
    assertThat(controller.get().windowInsets.isVisible(WindowInsets.Type.navigationBars()))
        .isFalse();
  }

  @Config(minSdk = S) // TODO(hoisie): investigate why this fails on R on GitHub CI.
  @Test
  public void windowInsetsController_toggleStatusBar() {
    ActivityController<WindowInsetsActivity> controller = buildActivity(WindowInsetsActivity.class);
    controller.setup();
    idleMainLooper();

    controller.get().getWindow().getInsetsController().hide(WindowInsets.Type.statusBars());
    idleMainLooper();
    controller.get().getWindow().getInsetsController().show(WindowInsets.Type.statusBars());
    idleMainLooper();

    assertThat(controller.get().windowInsets.isVisible(WindowInsets.Type.statusBars())).isTrue();
  }

  @Config(minSdk = R)
  @Test
  public void windowInsetsController_twoWindows_toggleStatusBar() {
    ActivityController<WindowInsetsActivity> controller = buildActivity(WindowInsetsActivity.class);
    controller.setup();
    idleMainLooper();
    ActivityController<WindowInsetsActivity> controller2 =
        buildActivity(WindowInsetsActivity.class);
    controller2.setup();
    idleMainLooper();

    controller2.get().getWindow().getInsetsController().hide(WindowInsets.Type.statusBars());
    idleMainLooper();

    assertThat(controller2.get().windowInsets.isVisible(WindowInsets.Type.statusBars())).isFalse();
  }

  @Config(minSdk = S)
  @Test
  public void windowInsets_displayCutout_edgeToEdgeWindowGetsCutout() {
    setTopDisplayCutout();
    systemUiForDefaultDisplay().setBehavior(STANDARD_STATUS_BAR, GESTURAL_NAVIGATION);
    ActivityController<WindowInsetsActivity> controller = buildActivity(WindowInsetsActivity.class);

    controller.setup();
    idleMainLooper();

    WindowInsets insets = controller.get().windowInsets;
    DisplayCutout cutout = insets.getDisplayCutout();
    assertThat(cutout).isNotNull();
    assertThat(cutout.getSafeInsetTop()).isEqualTo(CUTOUT_DEPTH);
    assertThat(cutout.getBoundingRectTop()).isEqualTo(CUTOUT_BOUNDS);
    assertThat(insets.getInsets(WindowInsets.Type.displayCutout()))
        .isEqualTo(Insets.of(0, CUTOUT_DEPTH, 0, 0));
    // The status bar grows to cover the cutout, as on a device.
    assertThat(insets.getInsets(WindowInsets.Type.statusBars()).top).isEqualTo(CUTOUT_DEPTH);
  }

  @Config(minSdk = S)
  @Test
  public void windowInsets_displayCutout_windowClearOfCutoutGetsNone() {
    setTopDisplayCutout();
    ActivityController<WindowInsetsActivity> controller = buildActivity(WindowInsetsActivity.class);
    controller.setup();
    idleMainLooper();
    View panel = new View(controller.get());
    WindowManager.LayoutParams attrs =
        new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            /* h= */ 50,
            WindowManager.LayoutParams.TYPE_APPLICATION,
            /* flags= */ 0,
            PixelFormat.TRANSLUCENT);
    attrs.y = 2 * CUTOUT_DEPTH;
    attrs.layoutInDisplayCutoutMode =
        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;

    controller.get().getWindowManager().addView(panel, attrs);
    idleMainLooper();

    assertThat(controller.get().windowInsets.getDisplayCutout()).isNotNull();
    WindowInsets panelInsets = panel.getRootWindowInsets();
    assertThat(panelInsets.getDisplayCutout()).isNull();
    assertThat(panelInsets.getInsets(WindowInsets.Type.displayCutout())).isEqualTo(Insets.NONE);
  }

  @Config(minSdk = Q)
  @Test
  public void standardStatusBar_displayCutout_growsToCoverCutout() {
    setTopDisplayCutout();
    systemUiForDefaultDisplay().setBehavior(STANDARD_STATUS_BAR, GESTURAL_NAVIGATION);
    ActivityController<WindowInsetsActivity> controller = buildActivity(WindowInsetsActivity.class);

    controller.setup();
    idleMainLooper();

    assertThat(systemUiForDefaultDisplay().getStatusBar().getSize()).isEqualTo(CUTOUT_DEPTH);
    assertThat(controller.get().systemInsets.top).isEqualTo(CUTOUT_DEPTH);
  }

  @Config(minSdk = S)
  @Test
  public void windowInsets_noDisplayCutout_hasNone() {
    systemUiForDefaultDisplay().setBehavior(STANDARD_STATUS_BAR, GESTURAL_NAVIGATION);
    ActivityController<WindowInsetsActivity> controller = buildActivity(WindowInsetsActivity.class);

    controller.setup();
    idleMainLooper();

    WindowInsets insets = controller.get().windowInsets;
    assertThat(insets.getDisplayCutout()).isNull();
    assertThat(insets.getInsets(WindowInsets.Type.displayCutout())).isEqualTo(Insets.NONE);
    assertThat(insets.getInsets(WindowInsets.Type.statusBars()).top)
        .isEqualTo(systemUiForDefaultDisplay().getStatusBar().getSize());
  }

  private static void setTopDisplayCutout() {
    Shadow.<ShadowDisplay>extract(ShadowDisplay.getDefaultDisplay())
        .setDisplayCutout(
            new DisplayCutout(
                Insets.of(0, CUTOUT_DEPTH, 0, 0),
                /* boundLeft= */ null,
                CUTOUT_BOUNDS,
                /* boundRight= */ null,
                /* boundBottom= */ null));
  }

  public static final class WindowInsetsActivity extends Activity {
    Rect systemInsets;
    WindowInsets windowInsets;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
      setEdgeToEdge(getWindow());
      super.onCreate(savedInstanceState);
      setContentView(
          new View(this) {
            @Override
            public WindowInsets onApplyWindowInsets(WindowInsets insets) {
              windowInsets = insets;
              return super.onApplyWindowInsets(insets);
            }

            @Override
            protected boolean fitSystemWindows(Rect insets) {
              systemInsets = new Rect(insets);
              return super.fitSystemWindows(insets);
            }
          });
    }
  }

  // This sets similar properties to the androidx edgeToEdge API.
  private static void setEdgeToEdge(Window window) {
    if (RuntimeEnvironment.getApiLevel() <= Q) {
      window
          .getDecorView()
          .setSystemUiVisibility(
              window.getDecorView().getSystemUiVisibility()
                  | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                  | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                  | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    } else if (RuntimeEnvironment.getApiLevel() <= UPSIDE_DOWN_CAKE) {
      window
          .getDecorView()
          .setSystemUiVisibility(
              window.getDecorView().getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
      window.setDecorFitsSystemWindows(false);
    } else {
      window.setDecorFitsSystemWindows(false);
    }

    window.setStatusBarColor(Color.TRANSPARENT);
    window.setNavigationBarColor(Color.TRANSPARENT);

    if (RuntimeEnvironment.getApiLevel() > R) {
      window.getAttributes().layoutInDisplayCutoutMode =
          WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
    } else if (RuntimeEnvironment.getApiLevel() > P) {
      window.getAttributes().layoutInDisplayCutoutMode =
          WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
    }
  }

  @Test
  @Config(minSdk = CINNAMON_BUN)
  public void surfaceControlViewHost_setView_succeeds() {
    SurfaceControlViewHost host =
        new SurfaceControlViewHost(
            ApplicationProvider.getApplicationContext(),
            ShadowDisplay.getDefaultDisplay(),
            /* hostToken= */ (IBinder) null);
    View view = new View(ApplicationProvider.getApplicationContext());
    host.setView(view, /* width= */ 100, /* height= */ 100);
    assertThat(host.getView()).isEqualTo(view);
    host.release();
  }
}
