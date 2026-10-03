package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.BAKLAVA;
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
import static java.util.Arrays.stream;
import static java.util.Objects.requireNonNull;
import static org.robolectric.RuntimeEnvironment.getApiLevel;
import static org.robolectric.shadows.ShadowView.useRealGraphics;
import static org.robolectric.shadows.SystemUi.systemUiForDisplay;
import static org.robolectric.util.ReflectionHelpers.callConstructor;
import static org.robolectric.util.ReflectionHelpers.callInstanceMethod;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.display.DisplayManagerGlobal;
import android.os.Binder;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.util.DisplayMetrics;
import android.util.MergedConfiguration;
import android.view.DisplayCutout;
import android.view.DisplayInfo;
import android.view.Gravity;
import android.view.IWindow;
import android.view.IWindowManager;
import android.view.IWindowSession;
import android.view.InputChannel;
import android.view.InsetsSource;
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
import java.lang.reflect.Array;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map.Entry;
import java.util.Optional;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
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
import org.robolectric.util.reflector.Constructor;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.Static;

/** Shadow for {@link WindowManagerGlobal}. */
@SuppressWarnings("unused") // Unused params are implementations of Android SDK methods.
@Implements(value = WindowManagerGlobal.class, isInAndroidSdk = false)
public class ShadowWindowManagerGlobal {
  protected WindowSessionDelegate windowSessionDelegate = createWindowSessionDelegate();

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

  /** Raises windows belonging to the given activity token to the top of z-order. */
  static void bringWindowToFront(@Nullable IBinder token) {
    if (token == null) {
      return;
    }
    WindowManagerGlobalReflector global =
        reflector(WindowManagerGlobalReflector.class, WindowManagerGlobal.getInstance());
    List<View> views = global.getWindowViews();
    List<ViewRootImpl> roots = global.getRoots();
    List<WindowManager.LayoutParams> params = global.getParams();
    if (views != null
        && roots != null
        && params != null
        && views.size() == roots.size()
        && views.size() == params.size()) {
      List<View> movedViews = new ArrayList<>();
      List<ViewRootImpl> movedRoots = new ArrayList<>();
      List<WindowManager.LayoutParams> movedParams = new ArrayList<>();
      for (int i = 0; i < params.size(); ) {
        if (params.get(i).token == token) {
          movedViews.add(views.remove(i));
          movedRoots.add(roots.remove(i));
          movedParams.add(params.remove(i));
        } else {
          i++;
        }
      }
      views.addAll(movedViews);
      roots.addAll(movedRoots);
      params.addAll(movedParams);
    }
    getWindowSessionDelegate().bringWindowToFront(token);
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
      windowSession = createWindowSession();
    }
    return windowSession;
  }

  @SuppressWarnings("unchecked") // Cast args to IWindowSession methods
  protected static IWindowSession createWindowSession() {
    // Use Proxy.newProxyInstance instead of ReflectionHelpers.createDelegatingProxy as there are
    // too many variants of 'add', 'addToDisplay', and 'addToDisplayAsUser', some of which have
    // arg types that don't exist any more.
    WindowSessionDelegate windowSessionDelegate = getWindowSessionDelegate();
    return (IWindowSession)
        Proxy.newProxyInstance(
            IWindowSession.class.getClassLoader(),
            new Class<?>[] {IWindowSession.class},
            (proxy, method, args) -> {
              String methodName = method.getName();
              switch (methodName) {
                case "add": // SDK 16
                case "addToDisplay": // SDK 17-29
                case "addToDisplayAsUser": // SDK 30+
                  return windowSessionDelegate.addToDisplay(args);
                case "remove":
                  windowSessionDelegate.remove(args);
                  return null;
                case "relayout":
                case "relayout2":
                  return windowSessionDelegate.relayout(args);
                case "getInTouchMode":
                  return windowSessionDelegate.getInTouchMode();
                case "performDrag":
                  return windowSessionDelegate.performDrag(args);
                case "prepareDrag":
                  return windowSessionDelegate.prepareDrag();
                case "setInTouchMode":
                  windowSessionDelegate.setInTouchMode((boolean) args[0]);
                  return null;
                case "reportSystemGestureExclusionChanged":
                  windowSessionDelegate.systemGestureExclusionRects = (List<Rect>) args[1];
                  return null;
                case "insetsModified":
                case "updateRequestedVisibilities":
                case "updateRequestedVisibleTypes":
                  windowSessionDelegate.updateInsets(args);
                  return null;
                case "grantInputChannel":
                  if (method.getReturnType().equals(InputChannel.class)) {
                    if (ReflectionHelpers.hasConstructor(InputChannel.class)) {
                      return callConstructor(InputChannel.class);
                    } else {
                      return callConstructor(
                          InputChannel.class, ClassParameter.from(long.class, 0L));
                    }
                  }
                  return null;
                default:
                  return ReflectionHelpers.defaultValueForType(method.getReturnType().getName());
              }
            });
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

    @Accessor("mParams")
    List<WindowManager.LayoutParams> getParams();
  }

  @ForType(className = "android.view.AddWindowResult")
  interface AddWindowResultReflector {
    @Constructor
    Object newInstance();

    @Accessor("relayoutResult")
    WindowRelayoutResult getRelayoutResult();

    @Accessor("relayoutResult")
    void setRelayoutResult(WindowRelayoutResult relayoutResult);

    @Accessor("returnCode")
    void setReturnCode(int returnCode);

    @Accessor("appVisible")
    void setAppVisible(boolean appVisible);

    @Accessor("inTouchMode")
    void setInTouchMode(boolean inTouchMode);
  }

  /**
   * Delegate for {@link IWindowSession} that contains methods to intercept calls to the underlying
   * {@link IWindowSession} and track window state.
   */
  protected static class WindowSessionDelegate {
    /** The height of the caption the system draws on a freeform window. */
    private static final int FREEFORM_CAPTION_HEIGHT_DP = 42;

    private final LinkedHashMap<IWindow, WindowInfo> windows = new LinkedHashMap<>();

    // From WindowManagerGlobal (was WindowManagerImpl in JB).
    static final int ADD_FLAG_IN_TOUCH_MODE = 0x1;
    static final int ADD_FLAG_APP_VISIBLE = 0x2;
    static final int RELAYOUT_RES_IN_TOUCH_MODE = 0x1;

    // TODO: Default to touch mode always.
    private boolean inTouchMode = useRealGraphics();
    @Nullable protected ClipData lastDragClipData;
    @Nullable public List<Rect> systemGestureExclusionRects;

    protected Object addToDisplay(Object[] args) {
      int sdk = getApiLevel();
      WindowInfo windowInfo = windows.computeIfAbsent((IWindow) args[0], id -> new WindowInfo());
      int displayId = (int) args[sdk <= R ? 4 : 3];
      // TODO: This is to allow window insets to be keyed per display, i.e. a window has requested
      //  insets visibility changed before it was added to a display, does android actually allow
      //  per display window inset visibilities?
      if (sdk >= R) {
        applyInsets(displayId, windowInfo.requestedVisibleTypes);
      }
      windowInfo.displayId = displayId;

      // Create some insets source controls otherwise the insets controller will not apply changes.
      if (sdk >= R && sdk < UPSIDE_DOWN_CAKE) {
        populateInsetSourceControls(windowInfo, findFirst(InsetsSourceControl[].class, args));
        windowInfo.hasInsetsControl = true;
        transferWindowInsetsControlTo(windowInfo);
      }
      Rect[] rects = findAll(Rect.class, args);
      int rectIdx = 0;
      Object addWindowResult = null;
      AddWindowResultReflector addWindowResultReflector = null;
      if (sdk <= R) {
        configureWindowFrames(
            windowInfo,
            /* inAttrs= */ (WindowManager.LayoutParams) args[2],
            /* requestedSize= */ null,
            /* outFrame= */ sdk >= P && rects.length > rectIdx ? rects[rectIdx++] : null,
            /* outContentInsets= */ rects[rectIdx++],
            /* outVisibleInsets= */ null,
            /* outStableInsets= */ rects[rectIdx],
            /* outInsetsState= */ sdk >= Q ? findFirst(InsetsState.class, args) : null);
      } else { // post insets migration
        Optional<WindowRelayoutResult> layout = Optional.empty();
        if (sdk > CINNAMON_BUN) {
          addWindowResult = reflector(AddWindowResultReflector.class).newInstance();
          addWindowResultReflector = reflector(AddWindowResultReflector.class, addWindowResult);
          addWindowResultReflector.setRelayoutResult(new WindowRelayoutResult());
          Configuration configuration =
              RuntimeEnvironment.getApplication().getResources().getConfiguration();
          addWindowResultReflector
              .getRelayoutResult()
              .mergedConfiguration
              .setConfiguration(configuration, configuration);
          layout = Optional.of(addWindowResultReflector.getRelayoutResult());
        } else if (sdk >= VANILLA_ICE_CREAM) {
          layout = findFirstOpt(WindowRelayoutResult.class, args);
        }
        configureWindowFrames(
            windowInfo,
            /* inAttrs= */ (WindowManager.LayoutParams) args[1],
            /* requestedSize= */ null,
            /* outFrame= */ layout.isPresent() ? layout.get().frames.frame : null,
            /* outContentInsets= */ null,
            /* outVisibleInsets= */ null,
            /* outStableInsets= */ null,
            /* outInsetsState= */ layout.isPresent()
                ? layout.get().insetsState
                : findFirst(InsetsState.class, args));
        if (rects.length > 0) {
          rects[0].set(0, 0, -1, -1);
        }
      }

      int res = 0;
      // Temporarily enable this based on a system property to allow for test migration. This will
      // eventually be updated to default and true and eventually removed, Robolectric's previous
      // behavior of not marking windows as visible by default is a bug. This flag should only be
      // used as a temporary toggle during migration.
      if (useRealGraphics()
          || "true".equals(System.getProperty("robolectric.areWindowsMarkedVisible", "false"))) {
        res |= ADD_FLAG_APP_VISIBLE;
        if (getApiLevel() >= TIRAMISU && getApiLevel() <= UPSIDE_DOWN_CAKE) {
          // real draw support in Robolectric requires BLAST, but its only enabled by default in
          // in VANILLA_ICE_CREAM. Turn on the flag to enable it
          res |= 0x8 /* ADD_FLAG_USE_BLAST */;
        }
      }
      res |= inTouchMode ? ADD_FLAG_IN_TOUCH_MODE : 0;
      if (addWindowResultReflector != null) {
        addWindowResultReflector.setReturnCode(res);
        addWindowResultReflector.setAppVisible((res & ADD_FLAG_APP_VISIBLE) != 0);
        addWindowResultReflector.setInTouchMode((res & ADD_FLAG_IN_TOUCH_MODE) != 0);
        return addWindowResult;
      }
      return res;
    }

    protected void remove(Object[] args) {
      IWindow window = (IWindow) args[0];
      windows.remove(window);
      // TODO: This transfers control to the last window, should there be another heuristic here?
      // TODO: Streams.findLast is not available in Android Guava yet.
      transferWindowInsetsControlTo(windows.values().stream().reduce((a, b) -> b).orElse(null));
    }

    void bringWindowToFront(IBinder token) {
      List<Entry<IWindow, WindowInfo>> moved = new ArrayList<>();
      for (Iterator<Entry<IWindow, WindowInfo>> it = windows.entrySet().iterator();
          it.hasNext(); ) {
        Entry<IWindow, WindowInfo> entry = it.next();
        if (entry.getValue().attrs != null && entry.getValue().attrs.token == token) {
          moved.add(entry);
          it.remove();
        }
      }
      for (Entry<IWindow, WindowInfo> entry : moved) {
        windows.put(entry.getKey(), entry.getValue());
      }
    }

    protected int relayout(Object[] args) {
      int sdk = getApiLevel();
      WindowRelayoutResult windowLayoutResult =
          sdk >= VANILLA_ICE_CREAM ? findFirst(WindowRelayoutResult.class, args) : null;

      // Simulate initializing the SurfaceControl member object, which happens during this method.
      if (sdk >= Q) {
        SurfaceControl surfaceControl = null;
        if (sdk >= VANILLA_ICE_CREAM && sdk <= BAKLAVA && windowLayoutResult != null) {
          surfaceControl = ReflectionHelpers.getField(windowLayoutResult, "surfaceControl");
        } else {
          surfaceControl = findFirstOpt(SurfaceControl.class, args).orElse(null);
        }
        if (surfaceControl == null && sdk >= CINNAMON_BUN) {
          // On CINNAMON_BUN+ ViewRootImpl only passes its SurfaceControl when the window is
          // visible, and destroys its Surface after relayout if the SurfaceControl is invalid.
          // Initialize it anyway so windows that aren't marked visible keep a valid Surface, as
          // on earlier SDKs.
          SurfaceControl rootSurfaceControl = findViewRootSurfaceControl((IWindow) args[0]);
          if (rootSurfaceControl != null && !rootSurfaceControl.isValid()) {
            surfaceControl = rootSurfaceControl;
          }
        }
        if (surfaceControl != null) {
          Shadow.<ShadowSurfaceControl>extract(surfaceControl).initializeNativeObject();
        }
      }

      IWindow window = (IWindow) args[0];
      WindowInfo windowInfo = windows.get(window);
      // In legacy looper mode relayout can be called out of order with add so just ignore it.
      // TODO: In paused looper mode the material SnackbarManager static instance leaks state
      //  between tests and triggers relayout on window roots that are cleared, for now just ignore
      //  them here, but ideally this library would not leak state between tests.
      if (windowInfo != null) {
        if (sdk >= R && sdk < UPSIDE_DOWN_CAKE) {
          InsetsSourceControl[] controls = findFirst(InsetsSourceControl[].class, args);
          if (windowInfo.hasInsetsControl) {
            populateInsetSourceControls(windowInfo, controls);
          } else {
            Arrays.fill(controls, null);
          }
        }
        Rect[] rects = findAll(Rect.class, args);
        int requestedSizeIdx = sdk < S ? 3 : 2;
        configureWindowFrames(
            requireNonNull(windowInfo),
            /* inAttrs= */ (WindowManager.LayoutParams) args[sdk <= R ? 2 : 1],
            /* requestedSize= */ new Point(
                (int) args[requestedSizeIdx], (int) args[requestedSizeIdx + 1]),
            /* outFrame= */ rects.length > 0
                ? rects[0]
                : (windowLayoutResult != null
                        ? windowLayoutResult.frames
                        : findFirst(ClientWindowFrames.class, args))
                    .frame,
            /* outContentInsets= */ sdk <= R ? rects[2] : null,
            /* outVisibleInsets= */ sdk <= R ? rects[3] : null,
            /* outStableInsets= */ sdk <= R ? rects[4] : null,
            /* outInsetsState= */ sdk >= Q
                ? (windowLayoutResult != null
                    ? windowLayoutResult.insetsState
                    : findFirst(InsetsState.class, args))
                : null);
        // A window on another display or in a window of its own gets its override configuration.
        Configuration overrideConfig = getWindowOverrideConfiguration(windowInfo);
        if (overrideConfig != null) {
          MergedConfiguration mergedConfiguration =
              new MergedConfiguration(
                  RuntimeEnvironment.getApplication().getResources().getConfiguration(),
                  overrideConfig);
          if (windowLayoutResult != null) {
            windowLayoutResult.mergedConfiguration.setTo(mergedConfiguration);
          } else {
            findFirstOpt(MergedConfiguration.class, args)
                .ifPresent(
                    outMergedConfiguration -> outMergedConfiguration.setTo(mergedConfiguration));
          }
        }
      }

      return inTouchMode ? RELAYOUT_RES_IN_TOUCH_MODE : 0;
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
        Point requestedSize,
        Rect outFrame,
        Rect outContentInsets,
        Rect outVisibleInsets,
        Rect outStableInsets,
        InsetsState outInsetsState) {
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
      // The windows of an activity in a window of its own, such as a freeform window, are in it.
      Activity activity = getApiLevel() >= P ? LiveActivities.get(attrs.token) : null;
      Rect activityWindowBounds =
          activity != null
              ? WindowConfigurations.getWindowBounds(
                  windowInfo.displayId, activity.getResources().getConfiguration())
              : null;
      if (activityWindowBounds != null && !contentFrame.intersect(activityWindowBounds)) {
        contentFrame.set(activityWindowBounds);
      }
      // Since T, the system draws the caption of a freeform window, and reports it as an inset.
      windowInfo.captionHeight =
          activity != null
                  && getApiLevel() >= TIRAMISU
                  && attrs.type == WindowManager.LayoutParams.TYPE_BASE_APPLICATION
                  && WindowConfigurations.isInFreeformWindow(
                      activity.getResources().getConfiguration())
              ? Math.round(
                  FREEFORM_CAPTION_HEIGHT_DP
                      * displayInfo.logicalDensityDpi
                      / (float) DisplayMetrics.DENSITY_DEFAULT)
              : 0;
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
        if (activityWindowBounds != null) {
          windowInfo.frame.offset(contentFrame.left, contentFrame.top);
        }
      } else {
        Gravity.applyDisplay(attrs.gravity, contentFrame, windowInfo.frame);
      }
      systemUiForDisplay(windowInfo.displayId).putInsets(windowInfo);
      windowInfo.put(outFrame, outContentInsets, outVisibleInsets, outStableInsets, outInsetsState);
    }

    public boolean getInTouchMode() {
      return inTouchMode;
    }

    public void setInTouchMode(boolean inTouchMode) {
      this.inTouchMode = inTouchMode;
    }

    public IBinder prepareDrag() {
      return new Binder();
    }

    public Object performDrag(Object[] args) {
      // Extract the clipData param. It is null if the drag was started without any data, which
      // View#startDragAndDrop allows.
      lastDragClipData = findFirstOpt(ClipData.class, args).orElse(null);
      // In P (SDK 28), the return type changed from boolean to Binder.
      return getApiLevel() >= P ? new Binder() : true;
    }

    public void updateInsets(Object[] args) {
      int sdk = getApiLevel();
      checkState(sdk >= R);
      IWindow window = (IWindow) args[0];
      WindowInfo windowInfo = windows.computeIfAbsent(window, id -> new WindowInfo());
      if (sdk <= S) {
        InsetsState state = (InsetsState) args[1];
        InsetsSource statusBar = state.peekSource(ShadowInsetsState.STATUS_BARS);
        InsetsSource navBar = state.peekSource(ShadowInsetsState.NAVIGATION_BARS);
        windowInfo.requestedVisibleTypes =
            (statusBar == null || statusBar.isVisible() ? statusBars() : 0)
                | (navBar == null || navBar.isVisible() ? navigationBars() : 0);
      } else if (sdk <= TIRAMISU) {
        InsetsVisibilitiesReflector visibilities =
            reflector(InsetsVisibilitiesReflector.class, args[1]);
        boolean statusBar = visibilities.getVisibility(ShadowInsetsState.STATUS_BARS);
        boolean navBar = visibilities.getVisibility(ShadowInsetsState.NAVIGATION_BARS);
        windowInfo.requestedVisibleTypes =
            (statusBar ? statusBars() : 0) | (navBar ? navigationBars() : 0);
      } else {
        windowInfo.requestedVisibleTypes = (int) args[1];
      }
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
      configureWindowFrames(
          windowInfo,
          windowInfo.attrs,
          /* requestedSize= */ null,
          /* outFrame= */ null,
          /* outContentInsets= */ null,
          /* outVisibleInsets= */ null,
          /* outStableInsets= */ null,
          /* outInsetsState= */ null);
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
          rlrArgs.add(MergedConfiguration.class, getMergedConfiguration(windowInfo));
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
            MergedConfiguration.class, getMergedConfiguration(windowInfo));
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

    /**
     * Returns the global configuration, with the window's override if the activity has a window of
     * its own or is on another display.
     */
    private static MergedConfiguration getMergedConfiguration(WindowInfo windowInfo) {
      Configuration globalConfig =
          RuntimeEnvironment.getApplication().getResources().getConfiguration();
      Configuration overrideConfig = getWindowOverrideConfiguration(windowInfo);
      return overrideConfig == null
          ? new MergedConfiguration(globalConfig)
          : new MergedConfiguration(globalConfig, overrideConfig);
    }

    @Nullable
    private static Configuration getWindowOverrideConfiguration(WindowInfo windowInfo) {
      Activity activity = getApiLevel() >= P ? LiveActivities.get(windowInfo.attrs.token) : null;
      if (activity != null) {
        Configuration activityOverrideConfig =
            WindowConfigurations.getCurrentWindowOverrideConfiguration(activity);
        if (activityOverrideConfig != null) {
          return activityOverrideConfig;
        }
      }
      return WindowConfigurations.getDisplayOverrideConfiguration(windowInfo.displayId);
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
    int captionHeight;
    boolean hasCaptionInsets;

    WindowInfo() {
      if (getApiLevel() >= S) {
        frames = new ClientWindowFrames();
        frame = frames.frame;
      } else {
        frames = null;
        frame = new Rect();
      }
    }

    void put(
        Rect outFrame,
        Rect outContentInsets,
        Rect outVisibleInsets,
        Rect outStableInsets,
        InsetsState outInsetsState) {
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
  }

  private static <T> T findFirst(Class<T> type, Object[] args) {
    return type.cast(stream(args).filter(type::isInstance).findFirst().get());
  }

  private static Object findFirst(String typeClassName, Object[] args) {
    for (Object arg : args) {
      if (arg != null && arg.getClass().getName().equals(typeClassName)) {
        return arg;
      }
    }
    throw new IllegalStateException("Could not find arg of type " + typeClassName);
  }

  private static <T> Optional<T> findFirstOpt(Class<T> type, Object[] args) {
    return Optional.ofNullable(
        type.cast(stream(args).filter(type::isInstance).findFirst().orElse(null)));
  }

  private static <T> T[] findAll(Class<T> type, Object[] args) {
    return stream(args).filter(type::isInstance).toArray(len -> (T[]) Array.newInstance(type, len));
  }

  protected WindowSessionDelegate createWindowSessionDelegate() {
    return new WindowSessionDelegate();
  }

  protected static WindowSessionDelegate getWindowSessionDelegate() {
    return ((ShadowWindowManagerGlobal) Shadow.extract(WindowManagerGlobal.getInstance()))
        .windowSessionDelegate;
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
