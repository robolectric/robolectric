package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static android.os.Build.VERSION_CODES.N_MR1;
import static android.os.Build.VERSION_CODES.O;
import static android.os.Build.VERSION_CODES.O_MR1;
import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.R;
import static android.os.Build.VERSION_CODES.S;
import static android.os.Build.VERSION_CODES.S_V2;
import static android.os.Build.VERSION_CODES.TIRAMISU;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static android.view.WindowInsets.Type.navigationBars;
import static android.view.WindowInsets.Type.statusBars;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.content.ClipData;
import android.content.res.Configuration;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.util.MergedConfiguration;
import android.view.IWindow;
import android.view.IWindowSession;
import android.view.InputChannel;
import android.view.InsetsSource;
import android.view.InsetsSourceControl;
import android.view.InsetsState;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.WindowManager.LayoutParams;
import android.view.WindowRelayoutResult;
import android.window.ClientWindowFrames;
import java.util.List;
import javax.annotation.Nullable;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.SystemBinder;
import org.robolectric.shadows.ShadowWindowManagerGlobal.InsetsVisibilitiesReflector;
import org.robolectric.shadows.ShadowWindowManagerGlobal.WindowInfo;
import org.robolectric.shadows.ShadowWindowManagerGlobal.WindowSessionDelegate;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.ForType;

/**
 * Robolectric's {@link IWindowSession}.
 *
 * <p>These methods only adapt the signatures of each SDK, reading their arguments and writing their
 * results. {@link WindowSessionDelegate} has the behavior and the state of the windows.
 */
@SuppressWarnings("unused") // Unused params are implementations of Android SDK methods.
@SystemBinder(IWindowSession.class)
class WindowSessionImpl {
  private static final String CLIENT_WINDOW_FRAMES = "android.window.ClientWindowFrames";
  private static final String DISPLAY_CUTOUT = "android.view.DisplayCutout$ParcelableWrapper";
  private static final String IME_TRACKER_TOKEN = "android.view.inputmethod.ImeTracker$Token";
  private static final String INSETS_SOURCE_CONTROLS = "[Landroid.view.InsetsSourceControl;";
  private static final String INSETS_SOURCE_CONTROL_ARRAY =
      "android.view.InsetsSourceControl$Array";
  private static final String INSETS_STATE = "android.view.InsetsState";
  private static final String INSETS_VISIBILITIES = "android.view.InsetsVisibilities";
  private static final String MERGED_CONFIGURATION = "android.util.MergedConfiguration";
  private static final String WINDOW_INPUT_CHANNEL_PARAMS = "android.view.WindowInputChannelParams";
  private static final String WINDOW_RELAYOUT_RESULT = "android.view.WindowRelayoutResult";

  final WindowSessionDelegate delegate = new WindowSessionDelegate();

  @Implementation(maxSdk = O_MR1)
  protected int addToDisplay(
      IWindow window,
      int seq,
      LayoutParams attrs,
      int viewVisibility,
      int displayId,
      Rect outContentInsets,
      Rect outStableInsets,
      Rect outOutsets,
      InputChannel outInputChannel) {
    WindowInfo info = delegate.add(window, attrs, displayId, /* outControls= */ null);
    info.put(null, outContentInsets, null, outStableInsets, null);
    return delegate.getAddFlags();
  }

  @Implementation(minSdk = P, maxSdk = P)
  protected int addToDisplay(
      IWindow window,
      int seq,
      LayoutParams attrs,
      int viewVisibility,
      int displayId,
      Rect outFrame,
      Rect outContentInsets,
      Rect outStableInsets,
      Rect outOutsets,
      @ClassName(DISPLAY_CUTOUT) Object outDisplayCutout,
      InputChannel outInputChannel) {
    WindowInfo info = delegate.add(window, attrs, displayId, /* outControls= */ null);
    info.put(outFrame, outContentInsets, null, outStableInsets, null);
    return delegate.getAddFlags();
  }

  @Implementation(minSdk = Q, maxSdk = Q)
  protected int addToDisplay(
      IWindow window,
      int seq,
      LayoutParams attrs,
      int viewVisibility,
      int displayId,
      Rect outFrame,
      Rect outContentInsets,
      Rect outStableInsets,
      Rect outOutsets,
      @ClassName(DISPLAY_CUTOUT) Object outDisplayCutout,
      InputChannel outInputChannel,
      @ClassName(INSETS_STATE) Object outInsetsState) {
    WindowInfo info = delegate.add(window, attrs, displayId, /* outControls= */ null);
    info.put(outFrame, outContentInsets, null, outStableInsets, (InsetsState) outInsetsState);
    return delegate.getAddFlags();
  }

  @Implementation(minSdk = R, maxSdk = R)
  protected int addToDisplayAsUser(
      IWindow window,
      int seq,
      LayoutParams attrs,
      int viewVisibility,
      int displayId,
      int userId,
      Rect outFrame,
      Rect outContentInsets,
      Rect outStableInsets,
      @ClassName(DISPLAY_CUTOUT) Object outDisplayCutout,
      InputChannel outInputChannel,
      @ClassName(INSETS_STATE) Object outInsetsState,
      @ClassName(INSETS_SOURCE_CONTROLS) Object outActiveControls) {
    WindowInfo info =
        delegate.add(window, attrs, displayId, (InsetsSourceControl[]) outActiveControls);
    info.put(outFrame, outContentInsets, null, outStableInsets, (InsetsState) outInsetsState);
    return delegate.getAddFlags();
  }

  @Implementation(minSdk = S, maxSdk = S)
  protected int addToDisplayAsUser(
      IWindow window,
      LayoutParams attrs,
      int viewVisibility,
      int displayId,
      int userId,
      @ClassName(INSETS_STATE) Object requestedVisibility,
      InputChannel outInputChannel,
      @ClassName(INSETS_STATE) Object outInsetsState,
      @ClassName(INSETS_SOURCE_CONTROLS) Object outActiveControls) {
    WindowInfo info =
        delegate.add(window, attrs, displayId, (InsetsSourceControl[]) outActiveControls);
    info.put(null, null, null, null, (InsetsState) outInsetsState);
    return delegate.getAddFlags();
  }

  @Implementation(minSdk = S_V2, maxSdk = TIRAMISU, methodName = "addToDisplayAsUser")
  protected int addToDisplayAsUserSV2(
      IWindow window,
      LayoutParams attrs,
      int viewVisibility,
      int displayId,
      int userId,
      @ClassName(INSETS_VISIBILITIES) Object requestedVisibilities,
      InputChannel outInputChannel,
      @ClassName(INSETS_STATE) Object outInsetsState,
      @ClassName(INSETS_SOURCE_CONTROLS) Object outActiveControls) {
    WindowInfo info =
        delegate.add(window, attrs, displayId, (InsetsSourceControl[]) outActiveControls);
    info.put(null, null, null, null, (InsetsState) outInsetsState);
    return delegate.getAddFlags();
  }

  @Implementation(minSdk = UPSIDE_DOWN_CAKE, maxSdk = BAKLAVA)
  protected int addToDisplayAsUser(
      IWindow window,
      LayoutParams attrs,
      int viewVisibility,
      int displayId,
      int userId,
      int requestedVisibleTypes,
      InputChannel outInputChannel,
      @ClassName(INSETS_STATE) Object outInsetsState,
      @ClassName(INSETS_SOURCE_CONTROL_ARRAY) Object outActiveControls,
      Rect outAttachedFrame,
      float[] outSizeCompatScale) {
    WindowInfo info = delegate.add(window, attrs, displayId, /* outControls= */ null);
    info.put(null, null, null, null, (InsetsState) outInsetsState);
    // The window isn't attached to another window.
    outAttachedFrame.set(0, 0, -1, -1);
    return delegate.getAddFlags();
  }

  @Implementation(minSdk = CINNAMON_BUN)
  protected int addToDisplayAsUser(
      IWindow window,
      LayoutParams attrs,
      int viewVisibility,
      int displayId,
      int userId,
      int requestedVisibleTypes,
      InputChannel outInputChannel,
      @ClassName(WINDOW_RELAYOUT_RESULT) Object outRelayoutResult) {
    WindowInfo info = delegate.add(window, attrs, displayId, /* outControls= */ null);
    WindowRelayoutResult result = (WindowRelayoutResult) outRelayoutResult;
    info.put(result.frames.frame, null, null, null, result.insetsState);
    return delegate.getAddFlags();
  }

  @Implementation(maxSdk = UPSIDE_DOWN_CAKE)
  protected void remove(IWindow window) {
    delegate.remove(window);
  }

  @Implementation(minSdk = VANILLA_ICE_CREAM)
  protected void remove(IBinder clientToken) {
    delegate.remove(IWindow.Stub.asInterface(clientToken));
  }

  @Implementation(maxSdk = N_MR1)
  protected int relayout(
      IWindow window,
      int seq,
      LayoutParams attrs,
      int requestedWidth,
      int requestedHeight,
      int viewVisibility,
      int flags,
      Rect outFrame,
      Rect outOverscanInsets,
      Rect outContentInsets,
      Rect outVisibleInsets,
      Rect outStableInsets,
      Rect outOutsets,
      Rect outBackdropFrame,
      Configuration outConfig,
      Surface outSurface) {
    WindowInfo info = delegate.relayout(window, attrs, requestedWidth, requestedHeight, null);
    if (info != null) {
      info.put(outFrame, outContentInsets, outVisibleInsets, outStableInsets, null);
    }
    return delegate.getRelayoutFlags();
  }

  @Implementation(minSdk = O, maxSdk = O_MR1)
  protected int relayout(
      IWindow window,
      int seq,
      LayoutParams attrs,
      int requestedWidth,
      int requestedHeight,
      int viewVisibility,
      int flags,
      Rect outFrame,
      Rect outOverscanInsets,
      Rect outContentInsets,
      Rect outVisibleInsets,
      Rect outStableInsets,
      Rect outOutsets,
      Rect outBackdropFrame,
      @ClassName(MERGED_CONFIGURATION) Object outMergedConfiguration,
      Surface outSurface) {
    WindowInfo info = delegate.relayout(window, attrs, requestedWidth, requestedHeight, null);
    if (info != null) {
      info.put(outFrame, outContentInsets, outVisibleInsets, outStableInsets, null);
      info.putConfiguration((MergedConfiguration) outMergedConfiguration);
    }
    return delegate.getRelayoutFlags();
  }

  @Implementation(minSdk = P, maxSdk = P)
  protected int relayout(
      IWindow window,
      int seq,
      LayoutParams attrs,
      int requestedWidth,
      int requestedHeight,
      int viewVisibility,
      int flags,
      long frameNumber,
      Rect outFrame,
      Rect outOverscanInsets,
      Rect outContentInsets,
      Rect outVisibleInsets,
      Rect outStableInsets,
      Rect outOutsets,
      Rect outBackdropFrame,
      @ClassName(DISPLAY_CUTOUT) Object outDisplayCutout,
      @ClassName(MERGED_CONFIGURATION) Object outMergedConfiguration,
      Surface outSurface) {
    WindowInfo info = delegate.relayout(window, attrs, requestedWidth, requestedHeight, null);
    if (info != null) {
      info.put(outFrame, outContentInsets, outVisibleInsets, outStableInsets, null);
      info.putConfiguration((MergedConfiguration) outMergedConfiguration);
    }
    return delegate.getRelayoutFlags();
  }

  @Implementation(minSdk = Q, maxSdk = Q)
  protected int relayout(
      IWindow window,
      int seq,
      LayoutParams attrs,
      int requestedWidth,
      int requestedHeight,
      int viewVisibility,
      int flags,
      long frameNumber,
      Rect outFrame,
      Rect outOverscanInsets,
      Rect outContentInsets,
      Rect outVisibleInsets,
      Rect outStableInsets,
      Rect outOutsets,
      Rect outBackdropFrame,
      @ClassName(DISPLAY_CUTOUT) Object outDisplayCutout,
      @ClassName(MERGED_CONFIGURATION) Object outMergedConfiguration,
      SurfaceControl outSurfaceControl,
      @ClassName(INSETS_STATE) Object outInsetsState) {
    delegate.initializeSurfaceControl(outSurfaceControl);
    WindowInfo info = delegate.relayout(window, attrs, requestedWidth, requestedHeight, null);
    if (info != null) {
      info.put(
          outFrame,
          outContentInsets,
          outVisibleInsets,
          outStableInsets,
          (InsetsState) outInsetsState);
      info.putConfiguration((MergedConfiguration) outMergedConfiguration);
    }
    return delegate.getRelayoutFlags();
  }

  @Implementation(minSdk = R, maxSdk = R)
  protected int relayout(
      IWindow window,
      int seq,
      LayoutParams attrs,
      int requestedWidth,
      int requestedHeight,
      int viewVisibility,
      int flags,
      long frameNumber,
      Rect outFrame,
      Rect outContentInsets,
      Rect outVisibleInsets,
      Rect outStableInsets,
      Rect outBackdropFrame,
      @ClassName(DISPLAY_CUTOUT) Object outDisplayCutout,
      @ClassName(MERGED_CONFIGURATION) Object outMergedConfiguration,
      SurfaceControl outSurfaceControl,
      @ClassName(INSETS_STATE) Object outInsetsState,
      @ClassName(INSETS_SOURCE_CONTROLS) Object outActiveControls,
      Point outSurfaceSize,
      SurfaceControl outBlastSurfaceControl) {
    delegate.initializeSurfaceControl(outSurfaceControl);
    WindowInfo info =
        delegate.relayout(
            window,
            attrs,
            requestedWidth,
            requestedHeight,
            (InsetsSourceControl[]) outActiveControls);
    if (info != null) {
      info.put(
          outFrame,
          outContentInsets,
          outVisibleInsets,
          outStableInsets,
          (InsetsState) outInsetsState);
      info.putConfiguration((MergedConfiguration) outMergedConfiguration);
    }
    return delegate.getRelayoutFlags();
  }

  @Implementation(minSdk = S, maxSdk = S_V2)
  protected int relayout(
      IWindow window,
      LayoutParams attrs,
      int requestedWidth,
      int requestedHeight,
      int viewVisibility,
      int flags,
      long frameNumber,
      @ClassName(CLIENT_WINDOW_FRAMES) Object outFrames,
      @ClassName(MERGED_CONFIGURATION) Object outMergedConfiguration,
      SurfaceControl outSurfaceControl,
      @ClassName(INSETS_STATE) Object outInsetsState,
      @ClassName(INSETS_SOURCE_CONTROLS) Object outActiveControls,
      Point outSurfaceSize) {
    return delegate.relayout(
        window,
        attrs,
        requestedWidth,
        requestedHeight,
        (ClientWindowFrames) outFrames,
        (MergedConfiguration) outMergedConfiguration,
        outSurfaceControl,
        (InsetsState) outInsetsState,
        (InsetsSourceControl[]) outActiveControls);
  }

  @Implementation(minSdk = TIRAMISU, maxSdk = TIRAMISU)
  protected int relayout(
      IWindow window,
      LayoutParams attrs,
      int requestedWidth,
      int requestedHeight,
      int viewVisibility,
      int flags,
      @ClassName(CLIENT_WINDOW_FRAMES) Object outFrames,
      @ClassName(MERGED_CONFIGURATION) Object outMergedConfiguration,
      SurfaceControl outSurfaceControl,
      @ClassName(INSETS_STATE) Object outInsetsState,
      @ClassName(INSETS_SOURCE_CONTROLS) Object outActiveControls,
      Bundle outSyncSeqIdBundle) {
    return delegate.relayout(
        window,
        attrs,
        requestedWidth,
        requestedHeight,
        (ClientWindowFrames) outFrames,
        (MergedConfiguration) outMergedConfiguration,
        outSurfaceControl,
        (InsetsState) outInsetsState,
        (InsetsSourceControl[]) outActiveControls);
  }

  @Implementation(minSdk = UPSIDE_DOWN_CAKE, maxSdk = UPSIDE_DOWN_CAKE)
  protected int relayout(
      IWindow window,
      LayoutParams attrs,
      int requestedWidth,
      int requestedHeight,
      int viewVisibility,
      int flags,
      int seq,
      int lastSyncSeqId,
      @ClassName(CLIENT_WINDOW_FRAMES) Object outFrames,
      @ClassName(MERGED_CONFIGURATION) Object outMergedConfiguration,
      SurfaceControl outSurfaceControl,
      @ClassName(INSETS_STATE) Object outInsetsState,
      @ClassName(INSETS_SOURCE_CONTROL_ARRAY) Object outActiveControls,
      Bundle outSyncSeqIdBundle) {
    return delegate.relayout(
        window,
        attrs,
        requestedWidth,
        requestedHeight,
        (ClientWindowFrames) outFrames,
        (MergedConfiguration) outMergedConfiguration,
        outSurfaceControl,
        (InsetsState) outInsetsState,
        /* outControls= */ null);
  }

  @Implementation(minSdk = VANILLA_ICE_CREAM, maxSdk = BAKLAVA)
  protected int relayout(
      IWindow window,
      LayoutParams attrs,
      int requestedWidth,
      int requestedHeight,
      int viewVisibility,
      int flags,
      int seq,
      int lastSyncSeqId,
      @ClassName(WINDOW_RELAYOUT_RESULT) Object outRelayoutResult) {
    WindowRelayoutResult result = (WindowRelayoutResult) outRelayoutResult;
    return delegate.relayout(
        window,
        attrs,
        requestedWidth,
        requestedHeight,
        result.frames,
        result.mergedConfiguration,
        reflector(WindowRelayoutResultReflector.class, result).getSurfaceControl(),
        result.insetsState,
        /* outControls= */ null);
  }

  @Implementation(minSdk = CINNAMON_BUN)
  protected int relayout(
      IWindow window,
      LayoutParams attrs,
      int requestedWidth,
      int requestedHeight,
      int viewVisibility,
      int flags,
      int seq,
      int lastSyncSeqId,
      @ClassName(WINDOW_RELAYOUT_RESULT) Object outRelayoutResult,
      @Nullable SurfaceControl outSurfaceControl) {
    WindowRelayoutResult result = (WindowRelayoutResult) outRelayoutResult;
    return delegate.relayout(
        window,
        attrs,
        requestedWidth,
        requestedHeight,
        result.frames,
        result.mergedConfiguration,
        outSurfaceControl != null
            ? outSurfaceControl
            : delegate.findInvalidRootSurfaceControl(window),
        result.insetsState,
        /* outControls= */ null);
  }

  @Implementation(minSdk = CINNAMON_BUN)
  protected int relayout2(
      IWindow window,
      LayoutParams attrs,
      int requestedWidth,
      int requestedHeight,
      int viewVisibility,
      int flags,
      int seq,
      int lastSyncSeqId,
      @Nullable SurfaceControl outSurfaceControl,
      @ClassName(WINDOW_RELAYOUT_RESULT) Object outRelayoutResult) {
    return relayout(
        window,
        attrs,
        requestedWidth,
        requestedHeight,
        viewVisibility,
        flags,
        seq,
        lastSyncSeqId,
        outRelayoutResult,
        outSurfaceControl);
  }

  @Implementation(maxSdk = TIRAMISU)
  protected boolean getInTouchMode() {
    return delegate.getInTouchMode();
  }

  @Implementation(maxSdk = TIRAMISU)
  protected void setInTouchMode(boolean showFocus) {
    delegate.setInTouchMode(showFocus);
  }

  @Implementation(maxSdk = O_MR1)
  protected IBinder prepareDrag(
      IWindow window, int flags, int thumbnailWidth, int thumbnailHeight, Surface outSurface) {
    return new Binder();
  }

  @Implementation(maxSdk = O_MR1)
  protected boolean performDrag(
      IWindow window,
      IBinder dragToken,
      int touchSource,
      float touchX,
      float touchY,
      float thumbCenterX,
      float thumbCenterY,
      ClipData data) {
    delegate.lastDragClipData = data;
    return true;
  }

  @Implementation(minSdk = P, maxSdk = UPSIDE_DOWN_CAKE)
  protected IBinder performDrag(
      IWindow window,
      int flags,
      SurfaceControl surface,
      int touchSource,
      float touchX,
      float touchY,
      float thumbCenterX,
      float thumbCenterY,
      ClipData data) {
    delegate.lastDragClipData = data;
    return new Binder();
  }

  @Implementation(minSdk = VANILLA_ICE_CREAM)
  protected IBinder performDrag(
      IWindow window,
      int flags,
      SurfaceControl surface,
      int touchSource,
      int touchDeviceId,
      int touchPointerId,
      float touchX,
      float touchY,
      float thumbCenterX,
      float thumbCenterY,
      ClipData data) {
    delegate.lastDragClipData = data;
    return new Binder();
  }

  @Implementation(minSdk = Q)
  protected void reportSystemGestureExclusionChanged(IWindow window, List<Rect> exclusionRects) {
    delegate.systemGestureExclusionRects = exclusionRects;
  }

  @Implementation(minSdk = R, maxSdk = S)
  protected void insetsModified(IWindow window, @ClassName(INSETS_STATE) Object state) {
    InsetsState insetsState = (InsetsState) state;
    InsetsSource statusBar = insetsState.peekSource(ShadowInsetsState.STATUS_BARS);
    InsetsSource navBar = insetsState.peekSource(ShadowInsetsState.NAVIGATION_BARS);
    delegate.updateRequestedVisibleTypes(
        window,
        (statusBar == null || statusBar.isVisible() ? statusBars() : 0)
            | (navBar == null || navBar.isVisible() ? navigationBars() : 0));
  }

  @Implementation(minSdk = S_V2, maxSdk = TIRAMISU)
  protected void updateRequestedVisibilities(
      IWindow window, @ClassName(INSETS_VISIBILITIES) Object visibilities) {
    InsetsVisibilitiesReflector reflector =
        reflector(InsetsVisibilitiesReflector.class, visibilities);
    delegate.updateRequestedVisibleTypes(
        window,
        (reflector.getVisibility(ShadowInsetsState.STATUS_BARS) ? statusBars() : 0)
            | (reflector.getVisibility(ShadowInsetsState.NAVIGATION_BARS) ? navigationBars() : 0));
  }

  @Implementation(minSdk = UPSIDE_DOWN_CAKE, maxSdk = VANILLA_ICE_CREAM)
  protected void updateRequestedVisibleTypes(IWindow window, int requestedVisibleTypes) {
    delegate.updateRequestedVisibleTypes(window, requestedVisibleTypes);
  }

  @Implementation(minSdk = BAKLAVA)
  protected void updateRequestedVisibleTypes(
      IWindow window,
      int requestedVisibleTypes,
      @ClassName(IME_TRACKER_TOKEN) Object imeStatsToken) {
    delegate.updateRequestedVisibleTypes(window, requestedVisibleTypes);
  }

  @Implementation(minSdk = CINNAMON_BUN)
  protected InputChannel grantInputChannel(@ClassName(WINDOW_INPUT_CHANNEL_PARAMS) Object params) {
    return new InputChannel();
  }

  @ForType(WindowRelayoutResult.class)
  interface WindowRelayoutResultReflector {
    @Accessor("surfaceControl")
    SurfaceControl getSurfaceControl();
  }
}
