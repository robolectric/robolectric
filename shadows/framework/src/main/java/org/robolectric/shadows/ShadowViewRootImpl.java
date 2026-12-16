package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static android.os.Build.VERSION_CODES.R;
import static android.os.Build.VERSION_CODES.S_V2;
import static android.os.Build.VERSION_CODES.TIRAMISU;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.graphics.HardwareRenderer;
import android.graphics.Rect;
import android.util.Log;
import android.view.Display;
import android.view.HandlerActionQueue;
import android.view.IWindow;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.ThreadedRenderer;
import android.view.View;
import android.view.ViewRootImpl;
import android.view.ViewTreeObserver.OnDrawListener;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowManagerGlobal;
import android.window.SurfaceSyncGroup;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.annotation.Resetter;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowView.AttachInfoReflector;
import org.robolectric.shadows.ShadowWindowManagerGlobal.WindowManagerGlobalReflector;
import org.robolectric.util.PerfStatsCollector;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.Static;

@Implements(value = ViewRootImpl.class, isInAndroidSdk = false)
public class ShadowViewRootImpl {

  static {
    if (RuntimeEnvironment.getApiLevel() == R) {
      ReflectionHelpers.setStaticField(ViewRootImpl.class, "sNewInsetsMode", 2);
    }
  }

  private static final List<OnDrawListener> globalDrawListeners = new CopyOnWriteArrayList<>();

  @RealObject protected ViewRootImpl realObject;

  @Implementation
  public void playSoundEffect(int effectId) {}

  // TODO: Deprecate and remove this method, resize should get dispatched automatically to all
  //  windows added in the window session when a display changes its size.
  public void callDispatchResized() {
    ShadowWindowManagerGlobal.notifyResize(
        reflector(ViewRootImplReflector.class, realObject).getWindow());
  }

  protected Display getDisplay() {
    return reflector(ViewRootImplReflector.class, realObject).getDisplay();
  }

  @Implementation(minSdk = TIRAMISU)
  protected void updateBlastSurfaceIfNeeded() {
    if (ShadowView.areRealDrawTraversalsEnabled()) {
      reflector(ViewRootImplReflector.class, realObject).updateBlastSurfaceIfNeeded();
    }
  }

  @Implementation(minSdk = VANILLA_ICE_CREAM)
  protected boolean draw(
      boolean fullRedrawNeeded,
      @ClassName("android.window.SurfaceSyncGroup") Object activeSyncGroupObj,
      boolean syncBuffer) {
    ThreadedRenderer renderer =
        RuntimeEnvironment.getApiLevel() >= CINNAMON_BUN ? getThreadedRenderer() : null;
    // Only the window's own frames skip rasterizing. The renderer keeps rasterizing otherwise, as
    // screenshot code may draw with it directly.
    boolean skipRasterizing = renderer != null && !rasterizesEveryFrame(renderer);
    if (skipRasterizing) {
      renderer.setRendererDrawingEnabled(false);
      hasUnrasterizedFrames = true;
    }
    boolean result;
    drawingWindow = true;
    try {
      result =
          PerfStatsCollector.getInstance()
              .measure(
                  "ViewRootImpl-draw",
                  () ->
                      reflector(ViewRootImplVICReflector.class, realObject)
                          .draw(
                              fullRedrawNeeded, (SurfaceSyncGroup) activeSyncGroupObj, syncBuffer));
    } finally {
      drawingWindow = false;
      if (skipRasterizing) {
        renderer.setRendererDrawingEnabled(true);
      }
    }
    if (result) {
      for (OnDrawListener listener : globalDrawListeners) {
        listener.onDraw();
      }
    } else if (!globalDrawListeners.isEmpty() && !realObject.isHardwareEnabled()) {
      Log.w(
          "ShadowViewRootImpl",
          "global draw listeners are attached but hardware acceleration is disabled for the current"
              + " root! If you are running in a simulator, screen contents are likely inaccurate."
              + " Double check your application targetSdkVersion is >= 14 and hardwareAcceleration"
              + " is not set to 'false' in the manifest.");
    }
    return result;
  }

  @Implementation(minSdk = TIRAMISU, maxSdk = UPSIDE_DOWN_CAKE)
  protected boolean draw(boolean fullRedrawNeeded, boolean forceDraw) {
    boolean result =
        reflector(ViewRootImplReflector.class, realObject).draw(fullRedrawNeeded, forceDraw);
    if (result) {
      for (OnDrawListener listener : globalDrawListeners) {
        listener.onDraw();
      }
    }
    return result;
  }

  // Whether this window drew a frame without rasterizing it since it was last rasterized.
  private boolean hasUnrasterizedFrames;

  // Whether a window is drawing a frame with its own renderer.
  private static boolean drawingWindow;

  /**
   * Whether a window rasterizes every frame it draws with {@code renderer}.
   *
   * <p>From SDK 37 windows always run the real draw traversal, which syncs each frame's display
   * lists to HWUI. Rasterizing the frame into the window's surface is skipped, as {@link
   * android.graphics.HardwareRenderer#setDrawingEnabled} does for headless tests, because
   * rasterizing every frame made advancing the clock under an endless animation as slow as drawing
   * at frame rate. Code that reads a window's pixels calls {@link #rasterizeWindowsForCapture}
   * first. The simulator, which shows every frame, registers a global draw listener, and frame
   * metrics are only reported for rasterized frames.
   */
  private static boolean rasterizesEveryFrame(Object renderer) {
    // Object rather than HardwareRenderer, which ThreadedRenderer only extends from Q.
    return !globalDrawListeners.isEmpty()
        || ShadowNativeHardwareRenderer.hasObservers((HardwareRenderer) renderer);
  }

  /**
   * Rasterizes the current content of every window that skipped rasterizing a frame, so that their
   * pixels can be read.
   */
  static void rasterizeWindowsForCapture() {
    if (RuntimeEnvironment.getApiLevel() < CINNAMON_BUN) {
      return;
    }
    List<ViewRootImpl> roots =
        reflector(WindowManagerGlobalReflector.class, WindowManagerGlobal.getInstance()).getRoots();
    for (ViewRootImpl root : roots) {
      ShadowViewRootImpl shadowRoot = Shadow.extract(root);
      ThreadedRenderer renderer = shadowRoot.getThreadedRenderer();
      View view = root.getView();
      if (renderer == null || view == null || !shadowRoot.hasUnrasterizedFrames) {
        continue;
      }
      shadowRoot.hasUnrasterizedFrames = false;
      // Frames drawn while rasterizing was off used up their damage, so redraw the whole window.
      // invalidateRoot rather than View#invalidate, which would schedule an extra traversal and
      // dispatch its listeners on every pixel read.
      reflector(ThreadedRendererReflector.class, renderer).invalidateRoot();
      renderer.forceDrawNextFrame();
      drawingWindow = true;
      try {
        reflector(ViewRootImplVICReflector.class, root).draw(true, null, false);
      } finally {
        drawingWindow = false;
      }
      renderer.fence();
    }
  }

  /**
   * Called before any renderer draws a frame. A renderer other than a window's own may draw views
   * of a window, as screenshot code does, and the window's skipped frames consumed the updates of
   * its hardware layers without drawing them, so those windows are rasterized first.
   */
  static void beforeRendererDraws() {
    if (!drawingWindow) {
      rasterizeWindowsForCapture();
    }
  }

  /**
   * Internal use only. This API may be removed at any time.
   *
   * <p>Register a listener for draw events on any ViewRootImpl.
   */
  public static void internalRegisterGlobalOnDrawListener(OnDrawListener listener) {
    globalDrawListeners.add(listener);
  }

  @Resetter
  public static void reset() {
    ViewRootImplReflector viewRootImplStatic = reflector(ViewRootImplReflector.class);
    viewRootImplStatic.setRunQueues(new ThreadLocal<>());
    viewRootImplStatic.setFirstDrawHandlers(new ArrayList<>());
    viewRootImplStatic.setFirstDrawComplete(false);
    viewRootImplStatic.setConfigCallbacks(new ArrayList<>());
    drawingWindow = false;
  }

  public void callWindowFocusChanged(boolean hasFocus) {
    if (RuntimeEnvironment.getApiLevel() <= S_V2) {
      reflector(ViewRootImplReflector.class, realObject)
          .windowFocusChanged(hasFocus, ShadowWindowManagerGlobal.getInTouchMode());
    } else {
      reflector(ViewRootImplReflector.class, realObject).windowFocusChanged(hasFocus);
    }
  }

  Surface getSurface() {
    return reflector(ViewRootImplReflector.class, realObject).getSurface();
  }

  ThreadedRenderer getThreadedRenderer() {
    Object attachInfo = reflector(ViewRootImplReflector.class, realObject).getAttachInfo();
    return reflector(AttachInfoReflector.class, attachInfo).getThreadedRenderer();
  }

  /** Reflector interface for {@link ViewRootImpl}'s internals. */
  @ForType(ViewRootImpl.class)
  protected interface ViewRootImplReflector {
    @Accessor("mWindow")
    IWindow getWindow();

    @Direct
    void setView(View view, WindowManager.LayoutParams attrs, View panelParentView);

    @Direct
    void setView(View view, WindowManager.LayoutParams attrs, View panelParentView, int userId);

    @Static
    @Accessor("sRunQueues")
    void setRunQueues(ThreadLocal<HandlerActionQueue> threadLocal);

    @Static
    @Accessor("sFirstDrawHandlers")
    void setFirstDrawHandlers(ArrayList<Runnable> handlers);

    @Static
    @Accessor("sFirstDrawComplete")
    void setFirstDrawComplete(boolean isComplete);

    @Static
    @Accessor("sConfigCallbacks")
    void setConfigCallbacks(ArrayList<ViewRootImpl.ConfigChangedCallback> callbacks);

    @Accessor("sNewInsetsMode")
    @Static
    int getNewInsetsMode();

    @Accessor("mWinFrame")
    void setWinFrame(Rect winFrame);

    @Accessor("mDisplay")
    Display getDisplay();

    @Accessor("mSurfaceControl")
    SurfaceControl getSurfaceControl();

    @Accessor("mSurface")
    Surface getSurface();

    @Accessor("mWindowAttributes")
    WindowManager.LayoutParams getWindowAttributes();

    @Accessor("mAttachInfo")
    Object getAttachInfo();

    @Accessor("mForceNextWindowRelayout")
    void setForceNextWindowRelayout(boolean forceNextWindowRelayout);

    // SDK <= S_V2
    void windowFocusChanged(boolean hasFocus, boolean inTouchMode);

    // SDK >= T
    void windowFocusChanged(boolean hasFocus);

    @Direct
    WindowInsets getWindowInsets(boolean forceConstruct);

    @Direct
    void updateBlastSurfaceIfNeeded();

    @Direct
    boolean draw(boolean fullRedrawNeeded, boolean forceDraw);
  }

  @ForType(ThreadedRenderer.class)
  interface ThreadedRendererReflector {
    void invalidateRoot();
  }

  /** this interface is kept separate to avoid references to SurfaceSyncGroup on older SDKs */
  @ForType(ViewRootImpl.class)
  protected interface ViewRootImplVICReflector {

    @Direct
    boolean draw(boolean fullRedrawNeeded, SurfaceSyncGroup activeSyncGroup, boolean syncBuffer);
  }
}
