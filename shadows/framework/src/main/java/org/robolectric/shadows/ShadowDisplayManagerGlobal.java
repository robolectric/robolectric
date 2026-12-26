package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.BAKLAVA;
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
import static org.robolectric.RuntimeEnvironment.getApiLevel;
import static org.robolectric.shadows.ShadowDisplayManager.createDefaultDisplay;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.app.WindowConfiguration;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.display.BrightnessChangeEvent;
import android.hardware.display.BrightnessConfiguration;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManagerGlobal;
import android.hardware.display.IDisplayManager;
import android.hardware.display.IDisplayManagerCallback;
import android.hardware.display.IVirtualDisplayCallback;
import android.hardware.display.VirtualDisplayConfig;
import android.hardware.display.WifiDisplayStatus;
import android.media.projection.IMediaProjection;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.RemoteException;
import android.util.DisplayMetrics;
import android.util.SparseArray;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.Surface;
import com.google.common.annotations.VisibleForTesting;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nullable;
import org.robolectric.android.internal.BinderImplementations;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.HiddenApi;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.ImplementsBinder;
import org.robolectric.annotation.Resetter;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.Static;

/** Shadow for {@link DisplayManagerGlobal}. */
@Implements(value = DisplayManagerGlobal.class, isInAndroidSdk = false)
public class ShadowDisplayManagerGlobal {
  private static final String TOPOLOGY_LISTENERS_FIELD_NAME = "mTopologyListeners";
  private static DisplayManagerGlobal instance;

  // value of EVENT_DISPLAY constants changed in post Baklava
  private static final int EVENT_DISPLAY_ADDED =
      reflector(DisplayManagerGlobalReflector.class).getEventDisplayAdded();
  private static final int EVENT_DISPLAY_BASIC_CHANGED = getApiLevel() > BAKLAVA ? 1 << 2 : 2;
  private static final int EVENT_DISPLAY_REMOVED =
      reflector(DisplayManagerGlobalReflector.class).getEventDisplayRemoved();

  private float saturationLevel = 1f;
  private final SparseArray<BrightnessConfiguration> brightnessConfiguration = new SparseArray<>();
  private final List<BrightnessChangeEvent> brightnessChangeEvents = new ArrayList<>();
  private Object defaultBrightnessConfiguration;

  @Resetter
  public static void reset() {
    clearInstance();
  }

  @Implementation
  protected void __constructor__(IDisplayManager dm) {
    // No-op the constructor. The real constructor references the ColorSpace named constants, which
    // require native calls to instantiate. This will cause native graphics libraries to be loaded
    // any time an Application object is created. Instead override the constructor to avoid
    // referencing the ColorSpace named constants, making application creation around 0.75s faster.
  }

  // internal - do not use
  public static synchronized void resetInstance(
      Configuration configuration, DisplayMetrics displayMetrics) {
    clearInstance();
    ShadowDisplayManagerGlobal shadowInstance = Shadow.extract(getInstance());
    shadowInstance.addDisplay(createDefaultDisplay(configuration, displayMetrics));
  }

  private static void clearInstance() {
    DisplayManagerImpl oldDisplayManager;
    synchronized (ShadowDisplayManagerGlobal.class) {
      instance = null;
      oldDisplayManager =
          (DisplayManagerImpl) BinderImplementations.removeImplementation(IDisplayManager.class);
    }
    if (oldDisplayManager != null) {
      oldDisplayManager.clearDisplayRemovalCallbacks();
    }
  }

  @Implementation
  public static synchronized DisplayManagerGlobal getInstance() {
    if (instance == null) {
      instance = newDisplayManagerGlobal(BinderImplementations.createProxy(IDisplayManager.class));
    }
    return instance;
  }

  private static DisplayManagerImpl getDisplayManager() {
    return (DisplayManagerImpl) BinderImplementations.getImplementation(IDisplayManager.class);
  }

  private static DisplayManagerGlobal newDisplayManagerGlobal(IDisplayManager displayManager) {
    instance = Shadow.newInstanceOf(DisplayManagerGlobal.class);
    DisplayManagerGlobalReflector displayManagerGlobal =
        reflector(DisplayManagerGlobalReflector.class, instance);
    displayManagerGlobal.setDm(displayManager);
    displayManagerGlobal.setLock(new Object());
    List<Handler> displayListeners = createDisplayListeners();
    displayManagerGlobal.setDisplayListeners(displayListeners);
    displayManagerGlobal.setDisplayInfoCache(new SparseArray<>());
    if (ReflectionHelpers.hasField(DisplayManagerGlobal.class, TOPOLOGY_LISTENERS_FIELD_NAME)) {
      displayManagerGlobal.setTopologyListeners(new CopyOnWriteArrayList<>());
    }
    return instance;
  }

  private static List<Handler> createDisplayListeners() {
    try {
      // The type for mDisplayListeners was changed from ArrayList to CopyOnWriteArrayList
      // in some branches of T and U, so we need to reflect on DisplayManagerGlobal class
      // to check the type of mDisplayListeners member before initializing appropriately.
      Field f = DisplayManagerGlobal.class.getDeclaredField("mDisplayListeners");
      if (f.getType().isAssignableFrom(ArrayList.class)) {
        return new ArrayList<>();
      } else {
        return new CopyOnWriteArrayList<>();
      }
    } catch (NoSuchFieldException e) {
      throw new RuntimeException(e);
    }
  }

  @VisibleForTesting
  static DisplayManagerGlobal getGlobalInstance() {
    return instance;
  }

  @Implementation
  protected WifiDisplayStatus getWifiDisplayStatus() {
    return new WifiDisplayStatus();
  }

  /** Returns the 'natural' dimensions of the default display. */
  @Implementation(minSdk = O_MR1)
  public Point getStableDisplaySize() throws RemoteException {
    DisplayInfo defaultDisplayInfo = getDisplayManager().getDisplayInfo(Display.DEFAULT_DISPLAY);
    return new Point(defaultDisplayInfo.getNaturalWidth(), defaultDisplayInfo.getNaturalHeight());
  }

  int addDisplay(DisplayInfo displayInfo) {
    fixNominalDimens(displayInfo);

    return getDisplayManager().addDisplay(displayInfo);
  }

  private void fixNominalDimens(DisplayInfo displayInfo) {
    int min = Math.min(displayInfo.appWidth, displayInfo.appHeight);
    int max = Math.max(displayInfo.appWidth, displayInfo.appHeight);
    displayInfo.smallestNominalAppHeight = displayInfo.smallestNominalAppWidth = min;
    displayInfo.largestNominalAppHeight = displayInfo.largestNominalAppWidth = max;
  }

  void changeDisplay(int displayId, DisplayInfo displayInfo) {
    getDisplayManager().changeDisplay(displayId, displayInfo);
  }

  void removeDisplay(int displayId) {
    getDisplayManager().removeDisplay(displayId);
  }

  int getNextDisplayId() {
    return getDisplayManager().nextDisplayId;
  }

  void registerDisplayRemovalCallback(int displayId, Runnable callback) {
    getDisplayManager().registerDisplayRemovalCallback(displayId, callback);
  }

  void unregisterDisplayRemovalCallback(int displayId, Runnable callback) {
    getDisplayManager().unregisterDisplayRemovalCallback(displayId, callback);
  }

  /** Robolectric's {@link IDisplayManager}. */
  @ImplementsBinder(IDisplayManager.class)
  static class DisplayManagerImpl {
    private final TreeMap<Integer, DisplayInfo> displayInfos = new TreeMap<>();
    private int nextDisplayId = 0;
    private final CopyOnWriteArrayList<IDisplayManagerCallback> callbacks =
        new CopyOnWriteArrayList<>();
    private final Map<IVirtualDisplayCallback, Integer> virtualDisplayIds = new HashMap<>();
    private final Map<Integer, Runnable> displayRemovedCallbacks = new HashMap<>();

    @Implementation
    protected DisplayInfo getDisplayInfo(int i) {
      DisplayInfo displayInfo = displayInfos.get(i);
      return displayInfo == null ? null : new DisplayInfo(displayInfo);
    }

    @Implementation(maxSdk = S_V2)
    protected int[] getDisplayIds() {
      int[] ids = new int[displayInfos.size()];
      int i = 0;
      for (Integer displayId : displayInfos.keySet()) {
        ids[i++] = displayId;
      }
      return ids;
    }

    @Implementation(minSdk = TIRAMISU)
    protected int[] getDisplayIds(boolean ignoredIncludeDisabled) {
      return getDisplayIds();
    }

    @Implementation
    protected void registerCallback(IDisplayManagerCallback iDisplayManagerCallback) {
      // The framework registers the same callback again when its event mask changes.
      // Keep one delivery per client as listeners are added and removed.
      this.callbacks.addIfAbsent(iDisplayManagerCallback);
    }

    @Implementation(minSdk = S)
    protected void registerCallbackWithEventMask(
        IDisplayManagerCallback iDisplayManagerCallback, long ignoredEventsMask) {
      registerCallback(iDisplayManagerCallback);
    }

    /** Returns the display flags of a virtual display created with the given flags. */
    private static int getVirtualDisplayFlags(int virtualDisplayFlags) {
      int flags = 0;
      if ((virtualDisplayFlags & DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC) == 0) {
        flags |= Display.FLAG_PRIVATE;
      }
      if ((virtualDisplayFlags & DisplayManager.VIRTUAL_DISPLAY_FLAG_SECURE) != 0) {
        flags |= Display.FLAG_SECURE;
      }
      if ((virtualDisplayFlags & DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION) != 0) {
        flags |= Display.FLAG_PRESENTATION;
      }
      if (getApiLevel() >= S
          && (virtualDisplayFlags & DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED) != 0) {
        flags |= Display.FLAG_TRUSTED;
      }
      if (getApiLevel() >= UPSIDE_DOWN_CAKE) {
        // As in VirtualDisplayAdapter, a display only gets its own focus if it is trusted, and
        // can only disable stealing the top focus if it has its own focus.
        if ((virtualDisplayFlags & DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_FOCUS) != 0
            && (flags & Display.FLAG_TRUSTED) != 0) {
          flags |= Display.FLAG_OWN_FOCUS;
        }
        if ((virtualDisplayFlags & DisplayManager.VIRTUAL_DISPLAY_FLAG_STEAL_TOP_FOCUS_DISABLED)
                != 0
            && (flags & Display.FLAG_OWN_FOCUS) != 0) {
          flags |= Display.FLAG_STEAL_TOP_FOCUS_DISABLED;
        }
      }
      return flags;
    }

    @Implementation(maxSdk = N_MR1)
    protected int createVirtualDisplay(
        IVirtualDisplayCallback callback,
        IMediaProjection projectionToken,
        String packageName,
        String name,
        int width,
        int height,
        int densityDpi,
        Surface surface,
        int flags) {
      return addVirtualDisplay(
          callback, newVirtualDisplayInfo(packageName, name, width, height, densityDpi, flags));
    }

    @Implementation(minSdk = O, maxSdk = Q)
    protected int createVirtualDisplay(
        IVirtualDisplayCallback callback,
        IMediaProjection projectionToken,
        String packageName,
        String name,
        int width,
        int height,
        int densityDpi,
        Surface surface,
        int flags,
        String uniqueId) {
      return addVirtualDisplay(
          callback, newVirtualDisplayInfo(packageName, name, width, height, densityDpi, flags));
    }

    @Implementation(minSdk = R)
    protected int createVirtualDisplay(
        @ClassName("android.hardware.display.VirtualDisplayConfig") Object virtualDisplayConfig,
        IVirtualDisplayCallback callback,
        IMediaProjection projectionToken,
        String packageName) {
      VirtualDisplayConfig config = (VirtualDisplayConfig) virtualDisplayConfig;
      DisplayInfo displayInfo =
          newVirtualDisplayInfo(
              packageName,
              config.getName(),
              config.getWidth(),
              config.getHeight(),
              config.getDensityDpi(),
              config.getFlags());
      if ((config.getFlags() & DisplayManager.VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL)
          != 0) {
        displayInfo.removeMode = Display.REMOVE_MODE_DESTROY_CONTENT;
      }
      return addVirtualDisplay(callback, displayInfo);
    }

    private static DisplayInfo newVirtualDisplayInfo(
        String packageName, String name, int width, int height, int densityDpi, int flags) {
      DisplayInfo displayInfo = new DisplayInfo();
      displayInfo.flags = getVirtualDisplayFlags(flags);
      displayInfo.type = Display.TYPE_VIRTUAL;
      displayInfo.name = name;
      displayInfo.logicalDensityDpi = densityDpi;
      displayInfo.physicalXDpi = densityDpi;
      displayInfo.physicalYDpi = densityDpi;
      displayInfo.ownerPackageName = packageName;
      displayInfo.ownerUid = Process.myUid();
      displayInfo.appWidth = width;
      displayInfo.logicalWidth = width;
      displayInfo.appHeight = height;
      displayInfo.logicalHeight = height;
      displayInfo.state = Display.STATE_ON;
      return displayInfo;
    }

    private int addVirtualDisplay(IVirtualDisplayCallback callback, DisplayInfo displayInfo) {
      int id = addDisplay(displayInfo);
      virtualDisplayIds.put(callback, id);
      return id;
    }

    @Implementation
    protected void resizeVirtualDisplay(
        IVirtualDisplayCallback token, int width, int height, int densityDpi) {
      Integer id = virtualDisplayIds.get(token);
      if (id == null) {
        return;
      }
      DisplayInfo displayInfo = displayInfos.get(id);

      displayInfo.logicalDensityDpi = densityDpi;
      displayInfo.appWidth = width;
      displayInfo.logicalWidth = width;
      displayInfo.appHeight = height;
      displayInfo.logicalHeight = height;
      changeDisplay(id, displayInfo);
    }

    @Implementation
    protected void releaseVirtualDisplay(IVirtualDisplayCallback token) {
      if (virtualDisplayIds.containsKey(token)) {
        removeDisplay(virtualDisplayIds.remove(token));
      }
    }

    @Implementation(minSdk = Q, maxSdk = VANILLA_ICE_CREAM)
    protected void setVirtualDisplayState(IVirtualDisplayCallback token, boolean isOn) {
      Integer id = virtualDisplayIds.get(token);
      if (id == null) {
        return;
      }
      DisplayInfo displayInfo = displayInfos.get(id);
      int newState = isOn ? Display.STATE_ON : Display.STATE_OFF;
      if (displayInfo.state != newState) {
        displayInfo.state = newState;
        changeDisplay(id, displayInfo);
      }
    }

    @Implementation
    protected void setVirtualDisplaySurface(IVirtualDisplayCallback token, Surface surface) {
      // in post android V, the setVirtualDisplayState has been removed and the virtual device
      // state is propagated from system service
      // TODO: also check power group state if > android V
      setVirtualDisplayState(token, surface != null);
    }

    private synchronized int addDisplay(DisplayInfo displayInfo) {
      int nextId = nextDisplayId++;
      displayInfos.put(nextId, displayInfo);
      if (getApiLevel() >= Q) {
        displayInfo.displayId = nextId;
      }
      notifyListeners(nextId, EVENT_DISPLAY_ADDED);
      return nextId;
    }

    private synchronized void changeDisplay(int displayId, DisplayInfo displayInfo) {
      if (!displayInfos.containsKey(displayId)) {
        throw new IllegalStateException("no display " + displayId);
      }

      // The default display (id == 0) needs to have its bounds updated to match the new size.
      // getRealSize() will query mResources variable within it which has a separate configuration
      // that needs this update as well. This is not true for any other display because they don't
      // have mResources set to anything by design in Android.
      if (displayId == 0 && getApiLevel() >= S && useMaxBounds()) {
        Resources resources =
            reflector(ShadowDisplay.DisplayReflector.class, ShadowDisplay.getDefaultDisplay())
                .getResources();

        WindowConfiguration windowConfiguration = resources.getConfiguration().windowConfiguration;
        Rect bounds = new Rect(0, 0, displayInfo.logicalWidth, displayInfo.logicalHeight);
        windowConfiguration.setMaxBounds(bounds);
        windowConfiguration.setBounds(bounds);
        windowConfiguration.setAppBounds(bounds);

        // Setting this to 0 forces an update of the cache the next time it is accessed.
        reflector(ShadowDisplay.DisplayReflector.class, ShadowDisplay.getDefaultDisplay())
            .setLastCachedAppSizeUpdate(0);
      }
      displayInfos.put(displayId, displayInfo);
      notifyListeners(displayId, EVENT_DISPLAY_BASIC_CHANGED);
      if (displayId != Display.DEFAULT_DISPLAY) {
        new Handler(Looper.getMainLooper()).post(() -> DisplayChanges.onDisplayChanged(displayId));
      }
    }

    private boolean useMaxBounds() {
      return Boolean.parseBoolean(
          System.getProperty("robolectric.deviceconfig.useMaxBounds", "true"));
    }

    private synchronized void removeDisplay(int displayId) {
      if (!displayInfos.containsKey(displayId)) {
        throw new IllegalStateException("no display " + displayId);
      }

      DisplayInfo displayInfo = displayInfos.remove(displayId);
      virtualDisplayIds.values().removeIf(id -> id == displayId);
      Runnable onRemoved = displayRemovedCallbacks.remove(displayId);
      if (onRemoved != null) {
        onRemoved.run();
      }
      // A private display destroys its content when removed.
      boolean destroysContent =
          (displayInfo.flags & Display.FLAG_PRIVATE) != 0
              || (getApiLevel() >= O
                  && displayInfo.removeMode == Display.REMOVE_MODE_DESTROY_CONTENT);
      notifyListeners(displayId, EVENT_DISPLAY_REMOVED);
      new Handler(Looper.getMainLooper())
          .post(() -> DisplayChanges.onDisplayRemoved(displayId, destroysContent));
    }

    private synchronized void registerDisplayRemovalCallback(int displayId, Runnable callback) {
      displayRemovedCallbacks.put(displayId, callback);
    }

    private synchronized void unregisterDisplayRemovalCallback(int displayId, Runnable callback) {
      displayRemovedCallbacks.remove(displayId, callback);
    }

    private void clearDisplayRemovalCallbacks() {
      List<Runnable> callbacksToRun;
      synchronized (this) {
        callbacksToRun = new ArrayList<>(displayRemovedCallbacks.values());
        displayRemovedCallbacks.clear();
      }
      for (Runnable callback : callbacksToRun) {
        callback.run();
      }
    }

    private void notifyListeners(int nextId, int event) {
      for (IDisplayManagerCallback callback : callbacks) {
        try {
          callback.onDisplayEvent(nextId, event);
        } catch (RemoteException e) {
          throw new RuntimeException(e);
        }
      }
    }
  }

  @Implementation(minSdk = P, maxSdk = P)
  protected void setSaturationLevel(float level) {
    if (level < 0f || level > 1f) {
      throw new IllegalArgumentException("Saturation level must be between 0 and 1");
    }
    saturationLevel = level;
  }

  /**
   * Returns the current display saturation level; {@link android.os.Build.VERSION_CODES#P} only.
   */
  float getSaturationLevel() {
    return saturationLevel;
  }

  @Implementation(minSdk = P)
  @HiddenApi
  protected void setBrightnessConfigurationForUser(
      @ClassName("android.hardware.display.BrightnessConfiguration") Object configObject,
      int userId,
      String packageName) {
    BrightnessConfiguration config = (BrightnessConfiguration) configObject;
    brightnessConfiguration.put(userId, config);
  }

  @Implementation(minSdk = P)
  @HiddenApi
  protected @ClassName("android.hardware.display.BrightnessConfiguration") Object
      getBrightnessConfigurationForUser(int userId) {
    BrightnessConfiguration config = brightnessConfiguration.get(userId);
    if (config != null) {
      return config;
    } else {
      return getDefaultBrightnessConfiguration();
    }
  }

  @Implementation(minSdk = P)
  @HiddenApi
  protected @ClassName("android.hardware.display.BrightnessConfiguration") Object
      getDefaultBrightnessConfiguration() {
    return defaultBrightnessConfiguration;
  }

  void setDefaultBrightnessConfiguration(@Nullable Object configObject) {
    BrightnessConfiguration config = (BrightnessConfiguration) configObject;
    defaultBrightnessConfiguration = config;
  }

  @Implementation(minSdk = P)
  @HiddenApi
  protected List<BrightnessChangeEvent> getBrightnessEvents(String callingPackage) {
    return brightnessChangeEvents;
  }

  void setBrightnessEvents(List<BrightnessChangeEvent> events) {
    brightnessChangeEvents.clear();
    brightnessChangeEvents.addAll(events);
  }

  @ForType(DisplayManagerGlobal.class)
  interface DisplayManagerGlobalReflector {
    @Static
    @Accessor("EVENT_DISPLAY_ADDED")
    int getEventDisplayAdded();

    @Static
    @Accessor("EVENT_DISPLAY_REMOVED")
    int getEventDisplayRemoved();

    @Accessor("mDm")
    void setDm(IDisplayManager displayManager);

    @Accessor("mLock")
    void setLock(Object lock);

    @Accessor("mDisplayListeners")
    void setDisplayListeners(List<Handler> list);

    @Accessor("mDisplayInfoCache")
    void setDisplayInfoCache(SparseArray<DisplayInfo> displayInfoCache);

    @Accessor("mTopologyListeners")
    void setTopologyListeners(CopyOnWriteArrayList<?> listeners);
  }
}
