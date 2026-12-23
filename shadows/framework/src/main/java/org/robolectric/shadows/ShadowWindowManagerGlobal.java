package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static android.os.Build.VERSION_CODES.N_MR1;
import static android.os.Build.VERSION_CODES.O;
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
import static android.view.WindowInsets.Type.systemBars;
import static com.google.common.base.Preconditions.checkState;
import static java.util.Objects.requireNonNull;
import static org.robolectric.RuntimeEnvironment.getApiLevel;
import static org.robolectric.shadows.ShadowView.useRealGraphics;
import static org.robolectric.shadows.SystemUi.systemUiForDisplay;
import static org.robolectric.util.ReflectionHelpers.callConstructor;
import static org.robolectric.util.ReflectionHelpers.callInstanceMethod;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.content.ClipData;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.display.DisplayManagerGlobal;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.util.MergedConfiguration;
import android.view.DisplayCutout;
import android.view.DisplayInfo;
import android.view.Gravity;
import android.view.IWindow;
import android.view.IWindowManager;
import android.view.IWindowSession;
import android.view.InputChannel;
import android.view.InsetsSourceControl;
import android.view.InsetsState;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewRootImpl;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;
import android.view.WindowManagerGlobal;
import android.view.WindowRelayoutResult;
import android.window.ActivityWindowInfo;
import android.window.ClientWindowFrames;
import com.google.errorprone.annotations.CanIgnoreReturnValue;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map.Entry;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.internal.SystemBinders;
import org.robolectric.android.internal.WindowConfigurations;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Resetter;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowInsetsState.InsetsStateReflector;
import org.robolectric.shadows.ShadowViewRootImpl.ViewRootImplReflector;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.Static;

/** Shadow for {@link WindowManagerGlobal}. */
@SuppressWarnings("unused") // Unused params are implementations of Android SDK methods.
@Implements(value = WindowManagerGlobal.class, isInAndroidSdk = false)
public class ShadowWindowManagerGlobal {
  protected static IWindowSession windowSession;

  @Resetter
  public static void reset() {
    reflector(WindowManagerGlobalReflector.class).setDefaultWindowManager(null);
    windowSession = null;
  }

  public static boolean getInTouchMode() {
    return getWindowSessionDelegate().getInTouchMode();
  }

  /**
   * Sets whether the window manager is in touch mode. Use {@link
   * Instrumentation#setInTouchMode(boolean)} to modify this from a test.
   */
  static void setInTouchMode(boolean inTouchMode) {
    getWindowSessionDelegate().setInTouchMode(inTouchMode);
  }

  static void notifyResize(IWindow window) {
    getWindowSessionDelegate().sendResize(window);
  }

  /** Sends the windows on a display their new frames and configuration. */
  static void resizeWindowsOnDisplay(int displayId) {
    WindowSessionDelegate delegate = getWindowSessionDelegate();
    for (Entry<IWindow, WindowInfo> window : new ArrayList<>(delegate.windows.entrySet())) {
      if (window.getValue().displayId == displayId) {
        delegate.sendResize(window.getKey());
      }
    }
  }

  /** Moves the windows of the activity with the given token to another display. */
  static void moveWindowsToDisplay(IBinder activityToken, int displayId) {
    for (WindowInfo windowInfo : getWindowSessionDelegate().windows.values()) {
      if (windowInfo.attrs.token == activityToken) {
        windowInfo.displayId = displayId;
      }
    }
  }

  /**
   * Returns the last {@link ClipData} passed to a drag initiated from a call to {@link
   * View#startDrag} or {@link View#startDragAndDrop}, or null if there isn't one.
   */
  @Nullable
  public static ClipData getLastDragClipData() {
    return getWindowSessionDelegate().lastDragClipData;
  }

  /** Clears the data returned by {@link #getLastDragClipData()}. */
  public static void clearLastDragClipData() {
    getWindowSessionDelegate().lastDragClipData = null;
  }

  @Implementation
  protected static synchronized IWindowSession getWindowSession() {
    if (windowSession == null) {
      windowSession = SystemBinders.createProxy(IWindowSession.class);
    }
    return windowSession;
  }

  @Implementation
  protected static synchronized IWindowSession peekWindowSession() {
    return windowSession;
  }

  @Implementation
  public static @ClassName("android.view.IWindowManager") Object getWindowManagerService()
      throws RemoteException {
    IWindowManager service =
        reflector(WindowManagerGlobalReflector.class).getWindowManagerService();
    if (service == null) {
      service = IWindowManager.Stub.asInterface(ServiceManager.getService(Context.WINDOW_SERVICE));
      reflector(WindowManagerGlobalReflector.class).setWindowManagerService(service);
    }
    return service;
  }

  @ForType(WindowManagerGlobal.class)
  interface WindowManagerGlobalReflector {
    @Accessor("sDefaultWindowManager")
    @Static
    void setDefaultWindowManager(WindowManagerGlobal global);

    @Static
    @Accessor("sWindowManagerService")
    IWindowManager getWindowManagerService();

    @Static
    @Accessor("sWindowManagerService")
    void setWindowManagerService(IWindowManager service);

    @Accessor("mViews")
    List<View> getWindowViews();

    @Accessor("mRoots")
    List<ViewRootImpl> getRoots();
  }

  /**
   * The behavior of {@link WindowSessionImpl}, and the state of the windows, independent of the
   * {@link IWindowSession} signatures of each SDK.
   */
  static class WindowSessionDelegate {
    private final LinkedHashMap<IWindow, WindowInfo> windows = new LinkedHashMap<>();

    // From WindowManagerGlobal (was WindowManagerImpl in JB).
    static final int ADD_FLAG_IN_TOUCH_MODE = 0x1;
    static final int ADD_FLAG_APP_VISIBLE = 0x2;
    static final int RELAYOUT_RES_IN_TOUCH_MODE = 0x1;

    // TODO: Default to touch mode always.
    private boolean inTouchMode = useRealGraphics();
    @Nullable protected ClipData lastDragClipData;
    @Nullable public List<Rect> systemGestureExclusionRects;

    /**
     * Adds a window, and returns the state to write to the results of the call.
     *
     * @param outControls the insets controls to fill in, on SDKs that need them to apply changes
     */
    WindowInfo add(
        IWindow window,
        WindowManager.LayoutParams attrs,
        int displayId,
        @Nullable InsetsSourceControl[] outControls) {
      WindowInfo windowInfo = windows.computeIfAbsent(window, id -> new WindowInfo());
      // TODO: This is to allow window insets to be keyed per display, i.e. a window has requested
      //  insets visibility changed before it was added to a display, does android actually allow
      //  per display window inset visibilities?
      if (getApiLevel() >= R) {
        applyInsets(displayId, windowInfo.requestedVisibleTypes);
      }
      windowInfo.displayId = displayId;

      // Create some insets source controls otherwise the insets controller will not apply changes.
      if (outControls != null) {
        populateInsetSourceControls(windowInfo, outControls);
        windowInfo.hasInsetsControl = true;
        transferWindowInsetsControlTo(windowInfo);
      }
      configureWindowFrames(windowInfo, attrs, /* requestedSize= */ null);
      return windowInfo;
    }

    /** Returns the flags that adding a window returns. */
    int getAddFlags() {
      int flags = 0;
      // Temporarily enable this based on a system property to allow for test migration. This will
      // eventually be updated to default and true and eventually removed, Robolectric's previous
      // behavior of not marking windows as visible by default is a bug. This flag should only be
      // used as a temporary toggle during migration.
      if (useRealGraphics()
          || "true".equals(System.getProperty("robolectric.areWindowsMarkedVisible", "false"))) {
        flags |= ADD_FLAG_APP_VISIBLE;
        if (getApiLevel() >= TIRAMISU && getApiLevel() <= UPSIDE_DOWN_CAKE) {
          // real draw support in Robolectric requires BLAST, but its only enabled by default in
          // in VANILLA_ICE_CREAM. Turn on the flag to enable it
          flags |= 0x8 /* ADD_FLAG_USE_BLAST */;
        }
      }
      flags |= inTouchMode ? ADD_FLAG_IN_TOUCH_MODE : 0;
      return flags;
    }

    void remove(IWindow window) {
      windows.remove(window);
      // TODO: This transfers control to the last window, should there be another heuristic here?
      // TODO: Streams.findLast is not available in Android Guava yet.
      transferWindowInsetsControlTo(windows.values().stream().reduce((a, b) -> b).orElse(null));
    }

    /**
     * Lays a window out, and returns the state to write to the results of the call, or null if the
     * window wasn't added.
     *
     * @param outControls the insets controls to fill in, on SDKs that need them to apply changes
     */
    @Nullable
    WindowInfo relayout(
        IWindow window,
        @Nullable WindowManager.LayoutParams attrs,
        int requestedWidth,
        int requestedHeight,
        @Nullable InsetsSourceControl[] outControls) {
      WindowInfo windowInfo = windows.get(window);
      // In legacy looper mode relayout can be called out of order with add so just ignore it.
      // TODO: In paused looper mode the material SnackbarManager static instance leaks state
      //  between tests and triggers relayout on window roots that are cleared, for now just ignore
      //  them here, but ideally this library would not leak state between tests.
      if (windowInfo == null) {
        return null;
      }
      if (outControls != null) {
        if (windowInfo.hasInsetsControl) {
          populateInsetSourceControls(windowInfo, outControls);
        } else {
          Arrays.fill(outControls, null);
        }
      }
      configureWindowFrames(windowInfo, attrs, new Point(requestedWidth, requestedHeight));
      return windowInfo;
    }

    /** Lays a window out, and writes the results that S and later have. Returns the flags. */
    int relayout(
        IWindow window,
        LayoutParams attrs,
        int requestedWidth,
        int requestedHeight,
        ClientWindowFrames outFrames,
        MergedConfiguration outMergedConfiguration,
        @Nullable SurfaceControl outSurfaceControl,
        InsetsState outInsetsState,
        @Nullable InsetsSourceControl[] outControls) {
      initializeSurfaceControl(outSurfaceControl);
      WindowInfo info = relayout(window, attrs, requestedWidth, requestedHeight, outControls);
      if (info != null) {
        info.put(outFrames.frame, null, null, null, outInsetsState);
        info.putConfiguration(outMergedConfiguration);
      }
      return getRelayoutFlags();
    }

    /** Returns the flags that laying a window out returns. */
    int getRelayoutFlags() {
      return inTouchMode ? RELAYOUT_RES_IN_TOUCH_MODE : 0;
    }

    /** Simulates initializing the SurfaceControl, which happens during relayout. */
    void initializeSurfaceControl(@Nullable SurfaceControl surfaceControl) {
      if (surfaceControl != null) {
        Shadow.<ShadowSurfaceControl>extract(surfaceControl).initializeNativeObject();
      }
    }

    /**
     * Returns the SurfaceControl of the ViewRootImpl that owns {@code window}, if it is invalid.
     *
     * <p>On CINNAMON_BUN+ ViewRootImpl only passes its SurfaceControl to relayout when the window
     * is visible, and destroys its Surface after relayout if the SurfaceControl is invalid. This
     * lets windows that aren't marked visible keep a valid Surface, as on earlier SDKs.
     */
    @Nullable
    SurfaceControl findInvalidRootSurfaceControl(IWindow window) {
      SurfaceControl surfaceControl = findViewRootSurfaceControl(window);
      return surfaceControl != null && !surfaceControl.isValid() ? surfaceControl : null;
    }

    /** Returns the SurfaceControl of the ViewRootImpl that owns {@code window}, if any. */
    @Nullable
    private static SurfaceControl findViewRootSurfaceControl(IWindow window) {
      List<ViewRootImpl> roots =
          reflector(WindowManagerGlobalReflector.class, WindowManagerGlobal.getInstance())
              .getRoots();
      for (ViewRootImpl root : roots) {
        ViewRootImplReflector rootReflector = reflector(ViewRootImplReflector.class, root);
        if (window.equals(rootReflector.getWindow())) {
          return rootReflector.getSurfaceControl();
        }
      }
      return null;
    }

    private void configureWindowFrames(
        WindowInfo windowInfo,
        @Nullable WindowManager.LayoutParams inAttrs,
        @Nullable Point requestedSize) {
      SystemUi systemUi = systemUiForDisplay(windowInfo.displayId);
      DisplayInfo displayInfo =
          DisplayManagerGlobal.getInstance().getDisplayInfo(windowInfo.displayId);
      WindowManager.LayoutParams attrs = windowInfo.attrs;
      if (inAttrs != null) {
        attrs.copyFrom(inAttrs);
      }
      windowInfo.displayFrame.set(0, 0, displayInfo.logicalWidth, displayInfo.logicalHeight);
      Rect contentFrame = new Rect(windowInfo.displayFrame);
      systemUi.adjustFrameForInsets(attrs, contentFrame);
      // TODO: Remove this and respect the requested size as real Android does. For back compat
      //  reasons temporarily ignore requested size.
      boolean useRequestedSize = Boolean.getBoolean("robolectric.windowManager.useRequestedSize");
      int width =
          useRequestedSize && requestedSize != null && attrs.width != LayoutParams.MATCH_PARENT
              ? requestedSize.x
              : (attrs.width > 0 ? attrs.width : contentFrame.width());
      int height =
          useRequestedSize && requestedSize != null && attrs.height != LayoutParams.MATCH_PARENT
              ? requestedSize.y
              : (attrs.height > 0 ? attrs.height : contentFrame.height());
      // TODO: Take account of parent frame for child windows.
      Gravity.apply(
          attrs.gravity,
          width,
          height,
          contentFrame,
          (int) (attrs.x + attrs.horizontalMargin * contentFrame.width()),
          (int) (attrs.y + attrs.verticalMargin * contentFrame.height()),
          windowInfo.frame);
      if (!useRequestedSize) {
        // If we are not respecting the requested size, for backwards compatibility allow the window
        // to offset to the requested position ignoring the gravity and display bounds.
        windowInfo.frame.offsetTo(attrs.x, attrs.y);
      } else {
        Gravity.applyDisplay(attrs.gravity, contentFrame, windowInfo.frame);
      }
      systemUiForDisplay(windowInfo.displayId).putInsets(windowInfo);
    }

    public boolean getInTouchMode() {
      return inTouchMode;
    }

    public void setInTouchMode(boolean inTouchMode) {
      this.inTouchMode = inTouchMode;
    }

    void updateRequestedVisibleTypes(IWindow window, int requestedVisibleTypes) {
      WindowInfo windowInfo = windows.computeIfAbsent(window, id -> new WindowInfo());
      windowInfo.requestedVisibleTypes = requestedVisibleTypes;
      if (windowInfo.displayId != -1) {
        applyInsets(windowInfo.displayId, windowInfo.requestedVisibleTypes);
      }
    }

    void applyInsets(int displayId, int requestedVisibleTypes) {
      checkState(displayId != -1);
      SystemUi systemUi = systemUiForDisplay(displayId);
      boolean statusBarVisible = (requestedVisibleTypes & statusBars()) != 0;
      if (systemUi.getStatusBar().isVisible() != statusBarVisible) {
        systemUi.getStatusBar().setVisible(statusBarVisible);
        notifyInsetsChanges(systemUi, systemUi.getStatusBar().getId());
      }
      boolean navBarVisible = (requestedVisibleTypes & navigationBars()) != 0;
      if (systemUi.getNavigationBar().isVisible() != navBarVisible) {
        systemUi.getNavigationBar().setVisible(navBarVisible);
        notifyInsetsChanges(systemUi, systemUi.getNavigationBar().getId());
      }
    }

    void notifyInsetsChanges(SystemUi systemUi, @Nullable Integer type) {
      for (Entry<IWindow, WindowInfo> windowEntry : windows.entrySet()) {
        if (windowEntry.getValue().displayId == systemUi.getDisplayId()) {
          systemUi.putInsets(windowEntry.getValue());
          sendInsetsControlChanged(windowEntry.getKey(), type, false);
          // TODO: only send resize if the window resized.
          sendResize(windowEntry.getKey());
        }
      }
    }

    void sendInsetsControlChanged(
        IWindow window, @Nullable Integer type, boolean hasControlsChanged) {
      int sdk = getApiLevel();
      WindowInfo windowInfo = requireNonNull(windows.get(window));
      InsetsState insetsState = new InsetsState(windowInfo.insetsState);
      // On R if we don't remove the sources that aren't changing we'll infinite loop when toggling
      // visibility of multiple bars.
      if (sdk == R && type != null) {
        for (int i = 0; i < Shadow.<ShadowInsetsState>extract(insetsState).getSourceSize(); i++) {
          if (i != type) {
            insetsState.removeSource(i);
          }
        }
      }
      if ((sdk == R && !hasControlsChanged) || (sdk >= S && sdk <= S_V2)) {
        ClassParameterBuilder params = new ClassParameterBuilder();
        params.add(InsetsState.class, windowInfo.insetsState);
        /* willMove */ params.addIf(sdk >= S, boolean.class, false);
        /* willResize */ params.addIf(sdk >= S, boolean.class, false);
        callInstanceMethod(window, "insetsChanged", params.build());
      } else {
        ClassParameterBuilder params = new ClassParameterBuilder();
        params.add(InsetsState.class, windowInfo.insetsState);
        // TODO: We should give control to the active window.
        if (sdk >= VANILLA_ICE_CREAM) {
          params.add(InsetsSourceControl.Array.class, new InsetsSourceControl.Array());
        } else {
          params.add(
              InsetsSourceControl[].class,
              windowInfo.hasInsetsControl ? populateInsetSourceControls(windowInfo, null) : null);
        }
        callInstanceMethod(window, "insetsControlChanged", params.build());
      }
    }

    void sendResize(IWindow window) {
      int sdk = getApiLevel();
      WindowInfo windowInfo = requireNonNull(windows.get(window));
      configureWindowFrames(windowInfo, windowInfo.attrs, /* requestedSize= */ null);
      Configuration configuration =
          RuntimeEnvironment.getApplication().getResources().getConfiguration();
      ClassParameterBuilder args = new ClassParameterBuilder();

      // The resized method has changed pretty much every other release, this is a canonicalize-d
      // set of all the parameters it has ever taken.
      if (sdk > UPSIDE_DOWN_CAKE) {
        if (ReflectionHelpers.hasMethod(
            IWindow.class,
            "resized",
            WindowRelayoutResult.class,
            boolean.class /* reportDraw */,
            boolean.class /* forceLayout */,
            int.class /* displayId */,
            boolean.class /* syncWithBuffers */,
            boolean.class /* dragResizing */)) {
          ClassParameterBuilder rlrArgs = new ClassParameterBuilder();
          rlrArgs.add(ClientWindowFrames.class, windowInfo.frames);
          rlrArgs.add(MergedConfiguration.class, getMergedConfiguration(windowInfo.displayId));
          rlrArgs.add(InsetsState.class, windowInfo.insetsState);
          rlrArgs.add(InsetsSourceControl.Array.class, new InsetsSourceControl.Array());
          WindowRelayoutResult layout =
              ReflectionHelpers.callConstructor(WindowRelayoutResult.class, rlrArgs.build());
          args.add(WindowRelayoutResult.class, layout);
          /* reportDraw */ args.add(boolean.class, false);
          /* forceLayout */ args.add(boolean.class, false);
          /* displayId */ args.add(int.class, windowInfo.displayId);
          /* syncWithBuffers */ args.add(boolean.class, false);
          /* dragResizing */ args.add(boolean.class, false);
          callInstanceMethod(window, "resized", args.build());
          return;
        }
      }
      if (sdk >= S) {
        /* frames */ args.add(ClientWindowFrames.class, windowInfo.frames);
      } else {
        /* frame */ args.add(Rect.class, windowInfo.frame);
        /* overscanInsets */ args.addIf(sdk <= Q, Rect.class, new Rect());
        /* contentInsets */ args.add(Rect.class, windowInfo.contentInsets);
        /* visibleInsets */ args.add(Rect.class, windowInfo.visibleInsets);
        /* stableInsets */ args.add(Rect.class, windowInfo.stableInsets);
        /* outsets */ args.addIf(sdk <= Q, Rect.class, new Rect());
      }
      /* reportDraw */ args.add(boolean.class, false);
      if (sdk <= N_MR1) {
        /* newConfig */ args.add(Configuration.class, configuration);
      } else {
        /* newMergedConfiguration */ args.add(
            MergedConfiguration.class, getMergedConfiguration(windowInfo.displayId));
      }
      /* backDropFrame */ args.addIf(sdk <= R, Rect.class, new Rect());
      if (sdk >= TIRAMISU) {
        /* insetsState */ args.add(InsetsState.class, windowInfo.insetsState);
      }
      /* forceLayout */ args.add(boolean.class, false);
      /* alwaysConsumeNavBar */ args.add(boolean.class, false);
      /* displayId */ args.addIf(sdk >= O, int.class, windowInfo.displayId);
      if (sdk >= P && sdk <= R) {
        /* displayCutout */ args.add(
            DisplayCutout.ParcelableWrapper.class, new DisplayCutout.ParcelableWrapper());
      }
      /* syncSeqId */ args.addIf(sdk >= TIRAMISU, int.class, 0);
      /* resizeMode */ args.addIf(sdk == TIRAMISU, int.class, 0);
      /* dragResizing */ args.addIf(sdk >= UPSIDE_DOWN_CAKE, boolean.class, false);
      if (sdk > UPSIDE_DOWN_CAKE) {
        /* activityWindowInfo */ args.add(ActivityWindowInfo.class, null);
      }
      callInstanceMethod(window, "resized", args.build());
    }

    /** Returns the global configuration, with the display's override if it isn't the default. */
    private static MergedConfiguration getMergedConfiguration(int displayId) {
      Configuration globalConfig =
          RuntimeEnvironment.getApplication().getResources().getConfiguration();
      Configuration displayOverrideConfig =
          WindowConfigurations.getDisplayOverrideConfiguration(displayId);
      return displayOverrideConfig == null
          ? new MergedConfiguration(globalConfig)
          : new MergedConfiguration(globalConfig, displayOverrideConfig);
    }

    private void transferWindowInsetsControlTo(WindowInfo windowInfo) {
      // If we don't transfer the controls on R then windows conflict when their insets mismatch,
      // resulting in infinite loops, and if no window has control then insets are not updated.
      // TODO: This is almost certainly not the correct logic for determining which window has
      //  control.
      if (getApiLevel() != R) {
        return;
      }
      for (Entry<IWindow, WindowInfo> entry : windows.entrySet()) {
        boolean hasControl = entry.getValue() == windowInfo;
        if (entry.getValue().hasInsetsControl != hasControl) {
          entry.getValue().hasInsetsControl = hasControl;
          sendInsetsControlChanged(entry.getKey(), null, true);
        }
      }
    }

    @CanIgnoreReturnValue
    private InsetsSourceControl[] populateInsetSourceControls(
        WindowInfo windowInfo, InsetsSourceControl[] controls) {
      int sdk = getApiLevel();
      // Skip bars after IME as they have the same public types as navigation/status bars and
      // their visibility combines.
      int lastControl = reflector(InsetsStateReflector.class).getImeType();
      if (controls == null) {
        controls = new InsetsSourceControl[lastControl + 1];
      }
      for (int i = 0; i <= lastControl; i++) {
        ClassParameterBuilder params = new ClassParameterBuilder();
        /* type */ params.add(int.class, i);
        /* leash */ params.add(SurfaceControl.class, null);
        /* surfacePosition */ params.add(Point.class, new Point());
        /* insetsHint */ params.addIf(sdk >= S, Insets.class, Insets.of(0, 0, 0, 0));
        controls[i] = callConstructor(InsetsSourceControl.class, params.build());
        // Populate the same insets as we did controls, otherwise the insets controller can
        // infinite loop as it sees the insets being added and removed every time.
        Shadow.<ShadowInsetsState>extract(windowInfo.insetsState).getOrCreateSource(i);
      }
      return controls;
    }
  }

  static final class WindowInfo {
    final Rect displayFrame = new Rect();
    final ClientWindowFrames frames;
    final Rect frame;
    final InsetsState insetsState = getApiLevel() >= Q ? new InsetsState() : null;
    final Rect contentInsets = new Rect();
    final Rect visibleInsets = new Rect();
    final Rect stableInsets = new Rect();
    final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams();
    int displayId = -1;
    int requestedVisibleTypes = getApiLevel() >= R ? systemBars() : 0;
    boolean hasInsetsControl;

    WindowInfo() {
      if (getApiLevel() >= S) {
        frames = new ClientWindowFrames();
        frame = frames.frame;
      } else {
        frames = null;
        frame = new Rect();
      }
    }

    /** Writes the state to the results that are not null. */
    void put(
        @Nullable Rect outFrame,
        @Nullable Rect outContentInsets,
        @Nullable Rect outVisibleInsets,
        @Nullable Rect outStableInsets,
        @Nullable InsetsState outInsetsState) {
      if (outFrame != null) {
        outFrame.set(frame);
      }
      if (outContentInsets != null) {
        outContentInsets.set(contentInsets);
      }
      if (outVisibleInsets != null) {
        outVisibleInsets.set(visibleInsets);
      }
      if (outStableInsets != null) {
        outStableInsets.set(stableInsets);
      }
      if (outInsetsState != null) {
        outInsetsState.set(insetsState, /* copySources= */ true);
      }
    }

    /** Writes the display's configuration, if the window is on a display that has its own. */
    void putConfiguration(MergedConfiguration outMergedConfiguration) {
      if (WindowConfigurations.getDisplayOverrideConfiguration(displayId) != null) {
        outMergedConfiguration.setTo(WindowSessionDelegate.getMergedConfiguration(displayId));
      }
    }
  }

  private static WindowSessionDelegate getWindowSessionDelegate() {
    return ((WindowSessionImpl) SystemBinders.getImplementation(IWindowSession.class)).delegate;
  }

  private static final class ClassParameterBuilder {
    private final List<ClassParameter<?>> parameters = new ArrayList<>();

    <T> void add(Class<T> type, T parameter) {
      parameters.add(ClassParameter.from(type, parameter));
    }

    <T> void addIf(boolean shouldAdd, Class<T> type, T parameter) {
      if (shouldAdd) {
        add(type, parameter);
      }
    }

    ClassParameter<?>[] build() {
      return parameters.toArray(new ClassParameter<?>[0]);
    }
  }

  @ForType(className = "android.view.InsetsVisibilities")
  interface InsetsVisibilitiesReflector {
    boolean getVisibility(int type);
  }

  /** Shadow for {@link InputChannel}. */
  @Implements(value = InputChannel.class, isInAndroidSdk = false, minSdk = CINNAMON_BUN)
  public static class ShadowInputChannel {

    @Implementation(maxSdk = CINNAMON_BUN)
    protected void copyTo(InputChannel outParameter) {}

    @Implementation
    protected void checkValid() {}
  }
}
