package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.R;
import static android.os.Build.VERSION_CODES.S;
import static android.os.Build.VERSION_CODES.S_V2;
import static android.os.Build.VERSION_CODES.TIRAMISU;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Bitmap.Config;
import android.graphics.FrameInfo;
import android.graphics.HardwareRenderer;
import android.graphics.HardwareRenderer.ASurfaceTransactionCallback;
import android.graphics.HardwareRenderer.FrameDrawingCallback;
import android.graphics.HardwareRenderer.PictureCapturedCallback;
import android.graphics.HardwareRenderer.PrepareSurfaceControlForWebviewCallback;
import android.graphics.PixelFormat;
import android.graphics.RenderNode;
import android.media.Image;
import android.media.ImageReader;
import android.view.Surface;
import java.io.FileDescriptor;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.RealObject;
import org.robolectric.nativeruntime.DefaultNativeRuntimeLoader;
import org.robolectric.nativeruntime.HardwareRendererNatives;
import org.robolectric.shadows.ShadowNativeHardwareRenderer.Picker;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.Direct.DirectFormat;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.Static;

/** Shadow for {@link HardwareRenderer} that is backed by native code */
@Implements(
    value = HardwareRenderer.class,
    minSdk = Q,
    shadowPicker = Picker.class,
    callNativeMethodsByDefault = true)
public class ShadowNativeHardwareRenderer {
  @RealObject private HardwareRenderer realHardwareRenderer;

  /**
   * The callback set with {@code setFrameCommitCallback} for the next frame. HWUI under Robolectric
   * never calls one back (before {@code VANILLA_ICE_CREAM} {@code nSetFrameCommitCallback} has no
   * native implementation at all), so {@link #syncAndDrawFrame} calls it once the frame is drawn,
   * as HWUI does once the frame is committed.
   */
  private Object frameCommitCallback;

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void disableVsync() {
    HardwareRendererNatives.disableVsync();
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void preload() {
    DefaultNativeRuntimeLoader.injectAndLoad();
    HardwareRendererNatives.preload();
  }

  @Implementation(minSdk = BAKLAVA)
  protected static void preInitBufferAllocator() {
    // no-op, this method isn't bound on host platforms.
  }

  @Implementation(minSdk = S, maxSdk = UPSIDE_DOWN_CAKE)
  protected static boolean isWebViewOverlaysEnabled() {
    return HardwareRendererNatives.isWebViewOverlaysEnabled();
  }

  @Implementation(minSdk = TIRAMISU, maxSdk = UPSIDE_DOWN_CAKE)
  protected static boolean nIsDrawingEnabled() {
    return true;
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void setupShadersDiskCache(String cacheFile, String skiaCacheFile) {
    HardwareRendererNatives.setupShadersDiskCache(cacheFile, skiaCacheFile);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nRotateProcessStatsBuffer() {
    HardwareRendererNatives.nRotateProcessStatsBuffer();
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetProcessStatsBuffer(int fd) {
    HardwareRendererNatives.nSetProcessStatsBuffer(fd);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static int nGetRenderThreadTid(long nativeProxy) {
    return HardwareRendererNatives.nGetRenderThreadTid(nativeProxy);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static long nCreateRootRenderNode() {
    DefaultNativeRuntimeLoader.injectAndLoad();
    return HardwareRendererNatives.nCreateRootRenderNode();
  }

  @Implementation(minSdk = S, maxSdk = UPSIDE_DOWN_CAKE)
  protected static long nCreateProxy(boolean translucent, long rootRenderNode) {
    return HardwareRendererNatives.nCreateProxy(translucent, rootRenderNode);
  }

  @Implementation(minSdk = R, maxSdk = R)
  protected static long nCreateProxy(
      boolean translucent, boolean isWideGamut, long rootRenderNode) {
    return nCreateProxy(translucent, rootRenderNode);
  }

  @Implementation(minSdk = Q, maxSdk = Q, methodName = "nCreateProxy")
  protected static long nCreateProxyQ(boolean translucent, long rootRenderNode) {
    return nCreateProxy(translucent, rootRenderNode);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nDeleteProxy(long nativeProxy) {
    HardwareRendererNatives.nDeleteProxy(nativeProxy);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static boolean nLoadSystemProperties(long nativeProxy) {
    return HardwareRendererNatives.nLoadSystemProperties(nativeProxy);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetName(long nativeProxy, String name) {
    HardwareRendererNatives.nSetName(nativeProxy, name);
  }

  @Implementation(minSdk = Q, maxSdk = Q)
  protected static void nSetSurface(long nativeProxy, Surface window) {
    HardwareRendererNatives.nSetSurface(nativeProxy, window, false);
  }

  @Implementation(minSdk = R, maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetSurface(long nativeProxy, Surface window, boolean discardBuffer) {
    HardwareRendererNatives.nSetSurface(nativeProxy, window, discardBuffer);
  }

  @Implementation(minSdk = S)
  protected static void nSetSurfaceControl(long nativeProxy, long nativeSurfaceControl) {
    // SurfaceControl is not in RNG
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static boolean nPause(long nativeProxy) {
    return HardwareRendererNatives.nPause(nativeProxy);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetStopped(long nativeProxy, boolean stopped) {
    HardwareRendererNatives.nSetStopped(nativeProxy, stopped);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetLightGeometry(
      long nativeProxy, float lightX, float lightY, float lightZ, float lightRadius) {
    HardwareRendererNatives.nSetLightGeometry(nativeProxy, lightX, lightY, lightZ, lightRadius);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetLightAlpha(
      long nativeProxy, float ambientShadowAlpha, float spotShadowAlpha) {
    HardwareRendererNatives.nSetLightAlpha(nativeProxy, ambientShadowAlpha, spotShadowAlpha);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetOpaque(long nativeProxy, boolean opaque) {
    HardwareRendererNatives.nSetOpaque(nativeProxy, opaque);
  }

  @Implementation(minSdk = S, maxSdk = TIRAMISU)
  protected static void nSetColorMode(long nativeProxy, int colorMode) {
    HardwareRendererNatives.nSetColorMode(nativeProxy, colorMode);
  }

  // Starting in VANILLA_ICE_CREAM, callNativeMethodsByDefault = true invokes the native
  // libandroid_runtime.so binding directly instead of HardwareRendererNatives.
  @Implementation(
      minSdk = UPSIDE_DOWN_CAKE,
      maxSdk = UPSIDE_DOWN_CAKE,
      methodName = "nSetColorMode")
  protected static float nSetColorModePostT(long nativeProxy, int colorMode) {
    HardwareRendererNatives.nSetColorMode(nativeProxy, colorMode);
    return 0.0f;
  }

  @Implementation(minSdk = S, maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetSdrWhitePoint(long nativeProxy, float whitePoint) {
    HardwareRendererNatives.nSetSdrWhitePoint(nativeProxy, whitePoint);
  }

  @Implementation(minSdk = S, maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetIsHighEndGfx(boolean isHighEndGfx) {
    HardwareRendererNatives.nSetIsHighEndGfx(isHighEndGfx);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static int nSyncAndDrawFrame(long nativeProxy, long[] frameInfo, int size) {
    return HardwareRendererNatives.nSyncAndDrawFrame(nativeProxy, frameInfo, size);
  }

  /**
   * HWUI's CanvasContext::prepareTree drops a frame as AlreadyDrawn when its vsync is less than
   * this far from the vsync of the previous swap.
   */
  private static final long ALREADY_DRAWN_VSYNC_THRESHOLD_NANOS = 2_000_000L;

  /**
   * The host-time vsync of the last frame synced in this sandbox. HWUI's RenderThread, and with it
   * the vsync of the last swap, outlives individual tests, so this does too.
   */
  private static long lastHostVsyncNanos;

  /** Whether RenderThread animations were disabled after HWUI's RenderThread started. */
  private static boolean rtAnimationsDisabled;

  /**
   * Disables RenderThread animations once HWUI's RenderThread exists. Before that, HWUI keeps the
   * setting until the RenderThread starts and reloads its properties, which from {@code
   * VANILLA_ICE_CREAM} turns RenderThread animations back on.
   */
  private static void disableRtAnimationsOnRenderThread() {
    if (rtAnimationsDisabled) {
      return;
    }
    rtAnimationsDisabled = true;
    if (RuntimeEnvironment.getApiLevel() >= VANILLA_ICE_CREAM) {
      nSetRtAnimationsEnabledPostU(false);
    } else {
      nHackySetRTAnimationsEnabled(false);
    }
  }

  @Implementation
  protected int syncAndDrawFrame(FrameInfo frameInfo) {
    disableRtAnimationsOnRenderThread();
    if (ShadowLooper.looperMode() == LooperMode.Mode.RUNNING) {
      // In RUNNING mode, SystemClock.uptimeNanos() is already tied to System.nanoTime(), so no
      // clock offset adjustment is needed.
      int result =
          reflector(HardwareRendererReflector.class, realHardwareRenderer)
              .syncAndDrawFrame(frameInfo);
      notifyFrameCommitted(result);
      return result;
    }

    // 'offset' represents the difference between the host's real monotonic clock
    // (System.nanoTime())
    // and Robolectric's simulated clock (ShadowPausedSystemClock.uptimeNanos()).
    long offset = System.nanoTime() - ShadowPausedSystemClock.uptimeNanos();

    // Before calling native, convert Java-populated timestamps from
    // Robolectric time to host time. This ensures that the native JankTracker (which runs during
    // this call and uses the host clock) calculates correct frame durations instead of flagging
    // jank or dropping frames.

    adjustFrameInfoTimes(frameInfo.frameInfo, offset);

    if (isSameHostVsync(frameInfo.frameInfo[FrameInfo.VSYNC])) {
      // The adjusted vsync is the host time of this call, not Robolectric's frame time, so frames
      // that Robolectric's clock spaces apart but that are synced within 2ms of each other in real
      // time look to HWUI like the same vsync pulse, and it would drop all but the first. Each
      // synced frame here is a distinct frame, so make HWUI draw it.
      reflector(HardwareRendererReflector.class, realHardwareRenderer).forceDrawNextFrame();
    }

    int result =
        reflector(HardwareRendererReflector.class, realHardwareRenderer)
            .syncAndDrawFrame(frameInfo);

    if (offset != 0) {
      // After native completes convert timestamps back to ShadowPausedSystemClock time so Java-side
      // remains
      // consistent.
      adjustFrameInfoTimes(frameInfo.frameInfo, -offset);
    }
    notifyFrameCommitted(result);
    return result;
  }

  @Implementation(minSdk = S_V2, maxSdk = BAKLAVA)
  protected void setFrameCommitCallback(
      @ClassName("android.graphics.HardwareRenderer$FrameCommitCallback") Object callback) {
    frameCommitCallback = callback;
  }

  private void notifyFrameCommitted(int syncResult) {
    Object callback = frameCommitCallback;
    frameCommitCallback = null;
    if (callback != null) {
      boolean didProduceBuffer = (syncResult & HardwareRenderer.SYNC_FRAME_DROPPED) == 0;
      reflector(FrameCommitCallbackReflector.class, callback).onFrameCommit(didProduceBuffer);
    }
  }

  /**
   * Returns whether HWUI would treat a frame with the given host-time vsync as belonging to the
   * same vsync pulse as the previous frame, and records it as the previous frame's vsync.
   */
  private static synchronized boolean isSameHostVsync(long vsync) {
    // nForceDrawNextFrame only has a native implementation from VANILLA_ICE_CREAM.
    if (RuntimeEnvironment.getApiLevel() < VANILLA_ICE_CREAM || vsync <= 0) {
      return false;
    }
    boolean sameVsync =
        lastHostVsyncNanos != 0
            && Math.abs(vsync - lastHostVsyncNanos) < ALREADY_DRAWN_VSYNC_THRESHOLD_NANOS;
    lastHostVsyncNanos = vsync;
    return sameVsync;
  }

  private static void adjustFrameInfoTimes(long[] frameInfo, long offset) {
    for (int i = 0; i < frameInfo.length; i++) {
      switch (i) {
        case FrameInfo.INTENDED_VSYNC:
        case FrameInfo.VSYNC:
        case FrameInfo.HANDLE_INPUT_START:
        case FrameInfo.ANIMATION_START:
        case FrameInfo.PERFORM_TRAVERSALS_START:
        case FrameInfo.DRAW_START:
        case FrameInfo.FRAME_DEADLINE:
        case FrameInfo.FRAME_START_TIME:
          if (frameInfo[i] > 0 && frameInfo[i] < Long.MAX_VALUE) {
            frameInfo[i] += offset;
          }
          break;
        default:
          /* Ignored non-timestamp fields:
            FrameInfo.INPUT_EVENT_ID
            FrameInfo.FRAME_INTERVAL
            FrameInfo.WORKLOAD_TARGET
            FrameInfo.ANIMATION_TIME
            FrameInfo.ANIMATION_COUNTER
          */
          break;
      }
    }
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nDestroy(long nativeProxy, long rootRenderNode) {
    HardwareRendererNatives.nDestroy(nativeProxy, rootRenderNode);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nRegisterAnimatingRenderNode(long rootRenderNode, long animatingNode) {
    HardwareRendererNatives.nRegisterAnimatingRenderNode(rootRenderNode, animatingNode);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nRegisterVectorDrawableAnimator(long rootRenderNode, long animator) {
    HardwareRendererNatives.nRegisterVectorDrawableAnimator(rootRenderNode, animator);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static long nCreateTextureLayer(long nativeProxy) {
    return HardwareRendererNatives.nCreateTextureLayer(nativeProxy);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nBuildLayer(long nativeProxy, long node) {
    HardwareRendererNatives.nBuildLayer(nativeProxy, node);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static boolean nCopyLayerInto(long nativeProxy, long layer, long bitmapHandle) {
    return HardwareRendererNatives.nCopyLayerInto(nativeProxy, layer, bitmapHandle);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nPushLayerUpdate(long nativeProxy, long layer) {
    HardwareRendererNatives.nPushLayerUpdate(nativeProxy, layer);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nCancelLayerUpdate(long nativeProxy, long layer) {
    HardwareRendererNatives.nCancelLayerUpdate(nativeProxy, layer);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nDetachSurfaceTexture(long nativeProxy, long layer) {
    HardwareRendererNatives.nDetachSurfaceTexture(nativeProxy, layer);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nDestroyHardwareResources(long nativeProxy) {
    HardwareRendererNatives.nDestroyHardwareResources(nativeProxy);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nTrimMemory(int level) {
    HardwareRendererNatives.nTrimMemory(level);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nOverrideProperty(String name, String value) {
    HardwareRendererNatives.nOverrideProperty(name, value);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nFence(long nativeProxy) {
    HardwareRendererNatives.nFence(nativeProxy);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nStopDrawing(long nativeProxy) {
    HardwareRendererNatives.nStopDrawing(nativeProxy);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nNotifyFramePending(long nativeProxy) {
    HardwareRendererNatives.nNotifyFramePending(nativeProxy);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nDumpProfileInfo(long nativeProxy, FileDescriptor fd, int dumpFlags) {
    HardwareRendererNatives.nDumpProfileInfo(nativeProxy, fd, dumpFlags);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nAddRenderNode(long nativeProxy, long rootRenderNode, boolean placeFront) {
    HardwareRendererNatives.nAddRenderNode(nativeProxy, rootRenderNode, placeFront);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nRemoveRenderNode(long nativeProxy, long rootRenderNode) {
    HardwareRendererNatives.nRemoveRenderNode(nativeProxy, rootRenderNode);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nDrawRenderNode(long nativeProxy, long rootRenderNode) {
    HardwareRendererNatives.nDrawRenderNode(nativeProxy, rootRenderNode);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetContentDrawBounds(
      long nativeProxy, int left, int top, int right, int bottom) {
    HardwareRendererNatives.nSetContentDrawBounds(nativeProxy, left, top, right, bottom);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetPictureCaptureCallback(
      long nativeProxy, PictureCapturedCallback callback) {
    HardwareRendererNatives.nSetPictureCaptureCallback(nativeProxy, callback);
  }

  @Implementation(minSdk = S, maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetASurfaceTransactionCallback(
      long nativeProxy,
      @ClassName("android.graphics.HardwareRenderer$ASurfaceTransactionCallback") Object callback) {
    HardwareRendererNatives.nSetASurfaceTransactionCallback(
        nativeProxy, (ASurfaceTransactionCallback) callback);
  }

  @Implementation(minSdk = S, maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetPrepareSurfaceControlForWebviewCallback(
      long nativeProxy,
      @ClassName("android.graphics.HardwareRenderer$PrepareSurfaceControlForWebviewCallback")
          Object callback) {
    HardwareRendererNatives.nSetPrepareSurfaceControlForWebviewCallback(
        nativeProxy, (PrepareSurfaceControlForWebviewCallback) callback);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetFrameCallback(long nativeProxy, FrameDrawingCallback callback) {
    HardwareRendererNatives.nSetFrameCallback(nativeProxy, callback);
  }

  @Implementation(minSdk = R)
  protected static void nAddObserver(long nativeProxy, long nativeObserver) {
    // Observers are only hooked up from SDK 37. On earlier SDKs HWUI does not report frame metrics
    // in Robolectric, because the host Surface leaves the frame numbers it compares uninitialized.
    // A 0 observer comes from InputEventReceiver, whose natives Robolectric does not implement, and
    // HWUI would crash using it.
    if (RuntimeEnvironment.getApiLevel() >= CINNAMON_BUN && nativeObserver != 0) {
      reflector(HardwareRendererReflector.class).nAddObserver(nativeProxy, nativeObserver);
    }
  }

  @Implementation(minSdk = R)
  protected static void nRemoveObserver(long nativeProxy, long nativeObserver) {
    if (RuntimeEnvironment.getApiLevel() >= CINNAMON_BUN && nativeObserver != 0) {
      reflector(HardwareRendererReflector.class).nRemoveObserver(nativeProxy, nativeObserver);
    }
  }

  @Implementation(maxSdk = TIRAMISU)
  protected static int nCopySurfaceInto(
      Surface surface, int srcLeft, int srcTop, int srcRight, int srcBottom, long bitmapHandle) {
    return HardwareRendererNatives.nCopySurfaceInto(
        surface, srcLeft, srcTop, srcRight, srcBottom, bitmapHandle);
  }

  /**
   * This currently always return null in host graphics. This has `maxSdk=R` because, in S and
   * above, {@link #createHardwareBitmap(RenderNode, int, int)} is shadowed.
   */
  @Implementation(maxSdk = R)
  protected static Bitmap nCreateHardwareBitmap(long renderNode, int width, int height) {
    return HardwareRendererNatives.nCreateHardwareBitmap(renderNode, width, height);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetHighContrastText(boolean enabled) {
    HardwareRendererNatives.nSetHighContrastText(enabled);
  }

  /**
   * Keeps RenderThread animations disabled, whatever the framework asks for.
   *
   * <p>On a device, HWUI's RenderThread runs animations such as RenderNodeAnimators on its own
   * vsync, drawing frames without the UI thread. Under Robolectric vsync is disabled and every
   * frame is driven by the main thread's Choreographer, so frames that only the RenderThread draws
   * are never shown or captured, and its animations only advance when the UI thread happens to draw
   * for another reason. With RenderThread animations disabled, HWUI instead asks the UI thread to
   * draw again while animations are running ({@code SYNC_REDRAW_REQUESTED}), which {@code
   * ThreadedRenderer} turns into a {@code ViewRootImpl} invalidation, so every animation advances
   * one Choreographer frame at a time. HWUI itself runs this way while a surface sync is in
   * progress.
   *
   * @see #disableRtAnimationsOnRenderThread()
   */
  @Implementation(minSdk = Q, maxSdk = S_V2)
  protected static void nHackySetRTAnimationsEnabled(boolean enabled) {
    DefaultNativeRuntimeLoader.injectAndLoad();
    HardwareRendererNatives.nHackySetRTAnimationsEnabled(false);
  }

  /** Keeps RenderThread animations disabled; see {@link #nHackySetRTAnimationsEnabled}. */
  @Implementation(minSdk = TIRAMISU, maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetRtAnimationsEnabled(boolean enabled) {
    nHackySetRTAnimationsEnabled(false);
  }

  /** Keeps RenderThread animations disabled; see {@link #nHackySetRTAnimationsEnabled}. */
  @Implementation(minSdk = VANILLA_ICE_CREAM, methodName = "nSetRtAnimationsEnabled")
  protected static void nSetRtAnimationsEnabledPostU(boolean enabled) {
    reflector(HardwareRendererReflector.class).nSetRtAnimationsEnabled(false);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetDebuggingEnabled(boolean enabled) {
    HardwareRendererNatives.nSetDebuggingEnabled(enabled);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetIsolatedProcess(boolean enabled) {
    HardwareRendererNatives.nSetIsolatedProcess(enabled);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetContextPriority(int priority) {
    HardwareRendererNatives.nSetContextPriority(priority);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nAllocateBuffers(long nativeProxy) {
    HardwareRendererNatives.nAllocateBuffers(nativeProxy);
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetForceDark(long nativeProxy, boolean enabled) {
    HardwareRendererNatives.nSetForceDark(nativeProxy, enabled);
  }

  // TODO(brettchabot): add support for V nSetForceDark(long, int)

  @Implementation(minSdk = S, maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetDisplayDensityDpi(int densityDpi) {
    HardwareRendererNatives.nSetDisplayDensityDpi(densityDpi);
  }

  @Implementation(minSdk = S, maxSdk = TIRAMISU)
  protected static void nInitDisplayInfo(
      int width,
      int height,
      float refreshRate,
      int wideColorDataspace,
      long appVsyncOffsetNanos,
      long presentationDeadlineNanos) {
    HardwareRendererNatives.nInitDisplayInfo(
        width,
        height,
        refreshRate,
        wideColorDataspace,
        appVsyncOffsetNanos,
        presentationDeadlineNanos);
  }

  @Implementation(minSdk = UPSIDE_DOWN_CAKE, maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nInitDisplayInfo(
      int width,
      int height,
      float refreshRate,
      int wideColorDataspace,
      long appVsyncOffsetNanos,
      long presentationDeadlineNanos,
      boolean supportsFp16ForHdr,
      boolean nInitDisplayInfo) {
    nInitDisplayInfo(
        width,
        height,
        refreshRate,
        wideColorDataspace,
        appVsyncOffsetNanos,
        presentationDeadlineNanos);
  }

  @Implementation(minSdk = Q)
  protected static Bitmap createHardwareBitmap(RenderNode node, int width, int height) {
    // The native counterpart of this method,
    // android_view_ThreadedRenderer_createHardwareBitmapFromRenderNode,
    // returns null in host graphics due to not supporting AImageReader and ANativeWindow.
    // We can do a Java shim here.

    // This logic is based on
    // https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android12-hostruntime-dev/libs/hwui/jni/android_graphics_HardwareRenderer.cpp#709
    try (ImageReader imageReader =
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 1)) {
      HardwareRenderer renderer = new HardwareRenderer();
      Surface surface = imageReader.getSurface();
      renderer.setSurface(surface);
      renderer.setContentRoot(node);
      renderer.setLightSourceGeometry(0, 0, 0, 0);
      renderer.setLightSourceAlpha(0, 0);
      renderer.createRenderRequest().syncAndDraw();
      Image nativeImage = imageReader.acquireNextImage();
      Bitmap destBitmap = Bitmap.createBitmap(width, height, Config.ARGB_8888);
      ShadowNativeImageReaderSurfaceImage.copyPixelsToBitmap(nativeImage, destBitmap);
      surface.release();
      // Return an immutable copy of the Bitmap, which is what this API expects.
      return destBitmap.copy(Config.HARDWARE, false);
    }
  }

  @Implementation(maxSdk = R)
  protected static void nSetWideGamut(long nativeProxy, boolean isWideColorGamut) {
    nSetColorMode(
        nativeProxy,
        isWideColorGamut
            ? ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT
            : ActivityInfo.COLOR_MODE_DEFAULT);
  }

  @Implementation(minSdk = UPSIDE_DOWN_CAKE, maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nSetTargetSdrHdrRatio(long nativeProxy, float ratio) {
    // nSetTargetSdrHdrRatio not supported in host graphics on U, so just no-op it for now
  }

  @Implementation(minSdk = UPSIDE_DOWN_CAKE, maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nNotifyExpensiveFrame(long nativeProxy) {
    // nNotifyExpensiveFrame not supported in host graphics on U, so just no-op it for now
  }

  @Implementation(minSdk = UPSIDE_DOWN_CAKE, maxSdk = UPSIDE_DOWN_CAKE)
  protected static void nNotifyCallbackPending(long nativeProxy) {
    // nNotifyCallbackPending not supported in host graphics on U, so just no-op it for now
  }

  @ForType(className = "android.graphics.HardwareRenderer$FrameCommitCallback")
  interface FrameCommitCallbackReflector {
    void onFrameCommit(boolean didProduceBuffer);
  }

  @ForType(HardwareRenderer.class)
  interface HardwareRendererReflector {
    void setWideGamut(boolean isWideColorGamut);

    void setSurface(Surface surface);

    @Direct
    int syncAndDrawFrame(FrameInfo frameInfo);

    void forceDrawNextFrame();

    @Static
    @Direct(format = DirectFormat.NATIVE)
    void nAddObserver(long nativeProxy, long nativeObserver);

    @Static
    @Direct(format = DirectFormat.NATIVE)
    void nRemoveObserver(long nativeProxy, long nativeObserver);

    @Static
    @Direct(format = DirectFormat.NATIVE)
    void nSetRtAnimationsEnabled(boolean enabled);
  }

  /** Shadow picker for {@link HardwareRenderer}. */
  public static final class Picker extends GraphicsShadowPicker<Object> {
    public Picker() {
      super(ShadowHardwareRenderer.class, ShadowNativeHardwareRenderer.class);
    }
  }
}
