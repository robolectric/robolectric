package org.robolectric.shadows;

import static android.companion.virtual.VirtualDeviceManager.LAUNCH_SUCCESS;
import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static java.util.Objects.requireNonNull;
import static org.robolectric.RuntimeEnvironment.getApiLevel;
import static org.robolectric.util.reflector.Reflector.reflector;
import static org.robolectric.versioning.VersionCalculator.POST_CINNAMON_BUN;

import android.app.PendingIntent;
import android.companion.virtual.IVirtualDevice;
import android.companion.virtual.IVirtualDeviceManager;
import android.companion.virtual.VirtualDevice;
import android.companion.virtual.VirtualDeviceManager;
import android.companion.virtual.VirtualDeviceManager.VirtualDeviceListener;
import android.companion.virtual.VirtualDeviceParams;
import android.companion.virtual.audio.IAudioConfigChangedCallback;
import android.companion.virtual.audio.IAudioRoutingCallback;
import android.companion.virtual.audio.VirtualAudioDevice;
import android.companion.virtual.audio.VirtualAudioDevice.AudioConfigurationChangeCallback;
import android.companion.virtual.camera.VirtualCamera;
import android.companion.virtual.camera.VirtualCameraConfig;
import android.companion.virtual.sensor.VirtualSensor;
import android.companion.virtual.sensor.VirtualSensorCallback;
import android.companion.virtual.sensor.VirtualSensorDirectChannelCallback;
import android.content.Context;
import android.hardware.display.DisplayManagerGlobal;
import android.hardware.display.VirtualDisplay;
import android.hardware.display.VirtualDisplayConfig;
import android.hardware.input.VirtualKeyboard;
import android.hardware.input.VirtualKeyboardConfig;
import android.hardware.input.VirtualMouse;
import android.hardware.input.VirtualMouseConfig;
import android.hardware.input.VirtualTouchscreen;
import android.hardware.input.VirtualTouchscreenConfig;
import android.os.Binder;
import android.os.IBinder;
import android.os.RemoteException;
import android.view.Display;
import android.view.Surface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Filter;
import org.robolectric.annotation.Filter.Order;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.annotation.Resetter;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.Constructor;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.WithType;

/** Shadow for VirtualDeviceManager. */
@Implements(value = VirtualDeviceManager.class, minSdk = UPSIDE_DOWN_CAKE, isInAndroidSdk = false)
public class ShadowVirtualDeviceManager {

  private static final List<VirtualDeviceManager.VirtualDevice> mVirtualDevices =
      new CopyOnWriteArrayList<>();
  // These are VirtualDeviceListeners, which SDK 34 doesn't have.
  private static final Map<Object, Executor> virtualDeviceListeners = new ConcurrentHashMap<>();
  private Context context;
  private IVirtualDeviceManager service;

  @Filter
  protected void __constructor__(IVirtualDeviceManager service, Context context) {
    this.context = context;
    this.service = service;
  }

  @SuppressWarnings("ProtectedImplementationLintCheck")
  @Implementation
  public @ClassName("android.companion.virtual.VirtualDeviceManager$VirtualDevice") Object
      createVirtualDevice(
          int associationId,
          @ClassName("android.companion.virtual.VirtualDeviceParams") Object params) {
    VirtualDeviceManager.VirtualDevice device =
        reflector(DeviceManagerVirtualDeviceReflector.class)
            .newInstance(service, context, associationId, (VirtualDeviceParams) params);
    mVirtualDevices.add(device);
    maybeNotifyVirtualDeviceCreated(device.getDeviceId());
    return device;
  }

  @Implementation(minSdk = VANILLA_ICE_CREAM)
  @Nullable
  protected VirtualDevice getVirtualDevice(int deviceId) {
    return getVirtualDevices().stream()
        .filter(virtualDevice -> virtualDevice.getDeviceId() == deviceId)
        .findFirst()
        .orElse(null);
  }

  @Implementation
  @SuppressWarnings("ReturnValueIgnored")
  protected List<VirtualDevice> getVirtualDevices() {
    return mVirtualDevices.stream()
        .map(virtualDevice -> {
          VirtualDeviceReflector accessor = reflector(VirtualDeviceReflector.class);
          String deviceName =
              ((ShadowVirtualDevice) Shadow.extract(virtualDevice)).getParams().getName();
          int[] displayIds = ((ShadowVirtualDevice) Shadow.extract(virtualDevice)).getDisplayIds();
          DeviceManagerVirtualDeviceReflector virtualDeviceReflector =
              reflector(DeviceManagerVirtualDeviceReflector.class, virtualDevice);
          if (getApiLevel() <= UPSIDE_DOWN_CAKE) {
            return accessor.newInstance(virtualDevice.getDeviceId(), deviceName);
          } else if (getApiLevel() <= BAKLAVA) {
            return accessor.newInstanceV(
                ReflectionHelpers.createDelegatingProxy(
                    IVirtualDevice.class, (VirtualDeviceDelegate) () -> displayIds),
                virtualDevice.getDeviceId(),
                virtualDeviceReflector.getPersistentDeviceId(),
                deviceName);
          } else if (getApiLevel() <= CINNAMON_BUN) {
            return accessor.newInstanceC(
                ReflectionHelpers.createDelegatingProxy(
                    IVirtualDevice.class, (VirtualDeviceDelegate) () -> displayIds),
                virtualDevice.getDeviceId(),
                0, /* profile */
                virtualDeviceReflector.getPersistentDeviceId(),
                deviceName,
                deviceName);
          } else {
            return accessor.newInstancePostC(
                ReflectionHelpers.createDelegatingProxy(
                    IVirtualDevice.class, (VirtualDeviceDelegate) () -> displayIds),
                virtualDevice.getDeviceId(),
                0, /* profile */
                virtualDeviceReflector.getPersistentDeviceId(),
                deviceName,
                deviceName,
                Collections.emptySet());
          }
        })
        .collect(Collectors.toList());
  }

  @Implementation
  protected int getDevicePolicy(int deviceId, int policyType) {
    return mVirtualDevices.stream()
        .filter(virtualDevice -> virtualDevice.getDeviceId() == deviceId)
        .findFirst()
        .map(virtualDevice ->
            ((ShadowVirtualDevice) Shadow.extract(virtualDevice))
                .getParams()
                .getDevicePolicy(policyType))
        .orElse(VirtualDeviceParams.DEVICE_POLICY_DEFAULT);
  }

  @Implementation
  protected int getDeviceIdForDisplayId(int displayId) {
    // Returning Context.DEVICE_ID_DEFAULT for Display.INVALID_DISPLAY and unknown displays matches
    // upstream VirtualDeviceManager#getDeviceIdForDisplayId behavior.
    if (displayId == Display.DEFAULT_DISPLAY || displayId == Display.INVALID_DISPLAY) {
      return Context.DEVICE_ID_DEFAULT;
    }
    for (VirtualDeviceManager.VirtualDevice virtualDevice : mVirtualDevices) {
      ShadowVirtualDevice shadowVirtualDevice = Shadow.extract(virtualDevice);
      if (shadowVirtualDevice.ownsDisplay(displayId)) {
        return virtualDevice.getDeviceId();
      }
    }
    return Context.DEVICE_ID_DEFAULT;
  }

  @Implementation(minSdk = POST_CINNAMON_BUN)
  protected int getContextDeviceIdForDisplayId(int displayId) {
    return getDeviceIdForDisplayId(displayId);
  }

  @Implementation
  protected boolean isValidVirtualDeviceId(int deviceId) {
    return mVirtualDevices.stream()
        .anyMatch(virtualDevice -> virtualDevice.getDeviceId() == deviceId);
  }

  @Filter(minSdk = VANILLA_ICE_CREAM, order = Order.AFTER)
  protected void registerVirtualDeviceListener(
      Executor executor,
      @ClassName("android.companion.virtual.VirtualDeviceManager$VirtualDeviceListener")
          Object listener) {
    virtualDeviceListeners.put(listener, executor);
  }

  @Filter(minSdk = VANILLA_ICE_CREAM, order = Order.AFTER)
  protected void unregisterVirtualDeviceListener(
      @ClassName("android.companion.virtual.VirtualDeviceManager$VirtualDeviceListener")
          Object listener) {
    virtualDeviceListeners.remove(listener);
  }

  /** Shadow for inner class VirtualDeviceManager.VirtualDevice. */
  @Implements(
      value = VirtualDeviceManager.VirtualDevice.class,
      minSdk = UPSIDE_DOWN_CAKE,
      isInAndroidSdk = false)
  public static class ShadowVirtualDevice {
    private static final AtomicInteger nextDeviceId = new AtomicInteger(1);
    private static final AtomicInteger nextCameraId = new AtomicInteger(1);
    static final List<VirtualCamera> virtualCameras = new CopyOnWriteArrayList<>();

    @RealObject VirtualDeviceManager.VirtualDevice realVirtualDevice;
    private VirtualDeviceParams params;
    private int deviceId;
    private String persistentDeviceId;
    private PendingIntent pendingIntent;
    private Integer pendingIntentResultCode = LAUNCH_SUCCESS;
    private final AtomicBoolean isClosed = new AtomicBoolean(false);
    private Context context;
    private final List<Integer> displayIds = new CopyOnWriteArrayList<>();
    @Nullable private volatile IAudioRoutingCallback audioRoutingCallback;

    @Filter(order = Order.AFTER)
    protected void __constructor__(
        IVirtualDeviceManager service,
        Context context,
        int associationId,
        VirtualDeviceParams params) {
      this.params = params;
      this.deviceId = nextDeviceId.getAndIncrement();
      this.context = context;
      this.persistentDeviceId = "companion:" + associationId;
      if (getApiLevel() >= UPSIDE_DOWN_CAKE) {
        Object internalDevice =
            reflector(DeviceManagerVirtualDeviceReflector.class, realVirtualDevice)
                .getVirtualDeviceInternal();
        if (internalDevice != null) {
          IVirtualDevice proxy =
              ReflectionHelpers.createDelegatingProxy(
                  IVirtualDevice.class, new VirtualDeviceDelegateImpl());
          reflector(VirtualDeviceInternalReflector.class, internalDevice).setVirtualDevice(proxy);
        }
      }
    }

    @Implementation
    protected int getDeviceId() {
      return deviceId;
    }

    @Implementation
    protected Context createContext() {
      return context.createDeviceContext(deviceId);
    }

    @Implementation(minSdk = VANILLA_ICE_CREAM)
    @Nullable
    protected String getPersistentDeviceId() {
      return persistentDeviceId;
    }

    @SuppressWarnings("ProtectedImplementationLintCheck")
    @Implementation
    public void close() {
      if (isClosed.compareAndSet(false, true)) {
        mVirtualDevices.remove(realVirtualDevice);
        if (realVirtualDevice != null) {
          DeviceManagerVirtualDeviceReflector deviceReflector =
              reflector(DeviceManagerVirtualDeviceReflector.class, realVirtualDevice);
          if (deviceReflector.getVirtualDeviceInternal() != null) {
            deviceReflector.close();
          }
        }
        audioRoutingCallback = null;
        removeDisplays();
        maybeNotifyVirtualDeviceClosed(deviceId);
      }
    }

    public int[] getDisplayIds() {
      return displayIds.stream().mapToInt(i -> (int) i).toArray();
    }

    boolean ownsDisplay(int displayId) {
      return displayIds.contains(displayId);
    }

    public boolean isClosed() {
      return isClosed.get();
    }

    VirtualDeviceParams getParams() {
      return params;
    }

    public List<VirtualCamera> getVirtualCameras() {
      return virtualCameras;
    }

    @Implementation
    protected List<VirtualSensor> getVirtualSensorList() {
      if (params.getVirtualSensorConfigs() == null) {
        return new ArrayList<>();
      }

      return params.getVirtualSensorConfigs().stream()
          .map(config -> {
            VirtualSensor sensor =
                new VirtualSensor(
                    config.hashCode(), config.getType(), config.getName(), null, null);
            ShadowVirtualSensor shadowSensor = Shadow.extract(sensor);
            shadowSensor.setDeviceId(deviceId);
            return sensor;
          })
          .collect(Collectors.toList());
    }

    @Implementation
    protected void launchPendingIntent(
        int displayId,
        @Nonnull PendingIntent pendingIntent,
        @Nonnull Executor executor,
        @Nonnull IntConsumer listener) {
      this.pendingIntent = pendingIntent;
      executor.execute(() -> listener.accept(pendingIntentResultCode));
    }

    @Implementation
    protected VirtualMouse createVirtualMouse(
        @Nonnull VirtualDisplay display,
        @Nonnull String inputDeviceName,
        int vendorId,
        int productId) {
      return createVirtualMouse(
          new VirtualMouseConfig.Builder().setInputDeviceName(inputDeviceName).build());
    }

    @Implementation
    protected VirtualMouse createVirtualMouse(@Nonnull VirtualMouseConfig config) {
      IBinder token =
          new Binder("android.hardware.input.VirtualMouse:" + config.getInputDeviceName());
      VirtualMouseReflector accessor = reflector(VirtualMouseReflector.class);
      if (getApiLevel() <= UPSIDE_DOWN_CAKE) {
        return accessor.newInstance(ReflectionHelpers.createNullProxy(IVirtualDevice.class), token);
      } else if (getApiLevel() <= BAKLAVA) {
        return accessor.newInstanceV(
            config, ReflectionHelpers.createNullProxy(IVirtualDevice.class), token);
      } else {
        return accessor.newInstanceC(
            config,
            ReflectionHelpers.createNullProxy(loadClass("android.hardware.input.IVirtualMouse")));
      }
    }

    @Implementation(minSdk = VANILLA_ICE_CREAM)
    protected @ClassName("android.companion.virtual.camera.VirtualCamera") Object
        createVirtualCamera(
            @ClassName("android.companion.virtual.camera.VirtualCameraConfig") Object config) {
      String id = String.valueOf(nextCameraId.getAndIncrement());

      IVirtualDevice virtualDevice = ReflectionHelpers.createNullProxy(IVirtualDevice.class);
      VirtualCamera virtualCamera =
          new VirtualCamera(virtualDevice, id, (VirtualCameraConfig) config);
      virtualCameras.add(virtualCamera);
      return virtualCamera;
    }

    @Implementation
    protected void setShowPointerIcon(boolean showPointerIcon) {
      // no-op
    }

    @Implementation
    protected VirtualTouchscreen createVirtualTouchscreen(
        @Nonnull VirtualDisplay display,
        @Nonnull String inputDeviceName,
        int vendorId,
        int productId) {
      int displayWidth = 720;
      int displayHeight = 1280;
      return createVirtualTouchscreen(
          new VirtualTouchscreenConfig.Builder(displayWidth, displayHeight)
              .setInputDeviceName(inputDeviceName)
              .build());
    }

    @Implementation
    protected VirtualTouchscreen createVirtualTouchscreen(
        @Nonnull VirtualTouchscreenConfig config) {
      IBinder token =
          new Binder("android.hardware.input.VirtualTouchscreen:" + config.getInputDeviceName());
      VirtualTouchscreenReflector accessor = reflector(VirtualTouchscreenReflector.class);
      if (getApiLevel() <= UPSIDE_DOWN_CAKE) {
        return accessor.newInstance(ReflectionHelpers.createNullProxy(IVirtualDevice.class), token);
      } else if (getApiLevel() <= BAKLAVA) {
        return accessor.newInstanceV(
            config, ReflectionHelpers.createNullProxy(IVirtualDevice.class), token);
      } else {
        return accessor.newInstanceC(
            config,
            ReflectionHelpers.createNullProxy(
                loadClass("android.hardware.input.IVirtualTouchscreen")));
      }
    }

    @Implementation
    protected VirtualKeyboard createVirtualKeyboard(@Nonnull VirtualKeyboardConfig config) {
      IBinder token =
          new Binder("android.hardware.input.VirtualKeyboard:" + config.getInputDeviceName());
      VirtualKeyboardReflector accessor = reflector(VirtualKeyboardReflector.class);
      if (getApiLevel() <= UPSIDE_DOWN_CAKE) {
        return accessor.newInstance(ReflectionHelpers.createNullProxy(IVirtualDevice.class), token);
      } else if (getApiLevel() <= BAKLAVA) {
        return accessor.newInstanceV(
            config, ReflectionHelpers.createNullProxy(IVirtualDevice.class), token);
      } else {
        return accessor.newInstanceC(
            config,
            ReflectionHelpers.createNullProxy(
                loadClass("android.hardware.input.IVirtualKeyboard")));
      }
    }

    private static Class<?> loadClass(String className) {
      try {
        return Class.forName(className);
      } catch (ClassNotFoundException e) {
        throw new RuntimeException(e);
      }
    }

    @SuppressWarnings("ProtectedImplementationLintCheck")
    @Implementation
    public VirtualDisplay createVirtualDisplay(
        @Nonnull VirtualDisplayConfig config,
        @Nullable Executor executor,
        @Nullable VirtualDisplay.Callback callback) {
      // Pre-register the display ID that DisplayManagerGlobal will assign so that synchronous
      // DisplayListener.onDisplayAdded callbacks can see it in getDisplayIds() and
      // getDeviceIdForDisplayId().
      DisplayManagerGlobal displayManagerGlobal = DisplayManagerGlobal.getInstance();
      ShadowDisplayManagerGlobal shadowDisplayManagerGlobal = Shadow.extract(displayManagerGlobal);
      int nextDisplayId = shadowDisplayManagerGlobal.getNextDisplayId();
      displayIds.add(nextDisplayId);
      Runnable onDisplayRemoved = () -> displayIds.remove(Integer.valueOf(nextDisplayId));
      shadowDisplayManagerGlobal.registerDisplayRemovalCallback(nextDisplayId, onDisplayRemoved);
      VirtualDisplay virtualDisplay = null;
      try {
        virtualDisplay =
            displayManagerGlobal.createVirtualDisplay(context, null, config, callback, executor);
      } finally {
        if (virtualDisplay == null) {
          shadowDisplayManagerGlobal.unregisterDisplayRemovalCallback(
              nextDisplayId, onDisplayRemoved);
          displayIds.remove(Integer.valueOf(nextDisplayId));
        }
      }
      return virtualDisplay;
    }

    @Implementation
    protected VirtualDisplay createVirtualDisplay(
        int width,
        int height,
        int densityDpi,
        Surface surface,
        int flags,
        Executor executor,
        VirtualDisplay.Callback callback) {
      VirtualDisplayConfig config =
          new VirtualDisplayConfig.Builder("VirtualDisplay-" + deviceId, width, height, densityDpi)
              .setFlags(flags)
              .setSurface(surface)
              .build();
      return createVirtualDisplay(config, executor, callback);
    }

    @Implementation(minSdk = VANILLA_ICE_CREAM, maxSdk = VANILLA_ICE_CREAM)
    protected VirtualAudioDevice createVirtualAudioDevice(
        @Nonnull VirtualDisplay display,
        @Nullable Executor executor,
        @Nullable AudioConfigurationChangeCallback callback) {
      // On VANILLA_ICE_CREAM, VirtualDeviceInternal.createVirtualAudioDevice references
      // android.companion.virtualdevice.flags.Flags.deviceAwareRecordAudioPermission(), which may
      // be stripped from reduced runtime jars. Its default value on V is true (matching Baklava+,
      // where the flag check was removed).
      requireNonNull(display, "display must not be null");
      Object internalDevice =
          reflector(DeviceManagerVirtualDeviceReflector.class, realVirtualDevice)
              .getVirtualDeviceInternal();
      VirtualDeviceInternalReflector internalReflector =
          reflector(VirtualDeviceInternalReflector.class, internalDevice);
      VirtualAudioDevice virtualAudioDevice = internalReflector.getVirtualAudioDevice();
      if (virtualAudioDevice == null) {
        Context appContext =
            params != null
                    && params.getDevicePolicy(VirtualDeviceParams.POLICY_TYPE_AUDIO)
                        == VirtualDeviceParams.DEVICE_POLICY_CUSTOM
                ? context.createDeviceContext(deviceId)
                : context;
        virtualAudioDevice =
            new VirtualAudioDevice(
                appContext,
                internalReflector.getVirtualDevice(),
                display,
                executor,
                callback,
                () -> internalReflector.setVirtualAudioDevice(null));
        internalReflector.setVirtualAudioDevice(virtualAudioDevice);
      }
      return virtualAudioDevice;
    }

    public void setPendingIntentCallbackResultCode(int resultCode) {
      this.pendingIntentResultCode = resultCode;
    }

    public PendingIntent getLastLaunchedPendingIntent() {
      return pendingIntent;
    }

    public VirtualSensorCallback getVirtualSensorCallback() {
      return params.getVirtualSensorCallback() == null
          ? null
          : reflector(
                  VirtualSensorCallbackDelegateReflector.class, params.getVirtualSensorCallback())
              .getCallback();
    }

    public VirtualSensorDirectChannelCallback getVirtualSensorDirectChannelCallback() {
      return params.getVirtualSensorCallback() == null
          ? null
          : reflector(
                  VirtualSensorCallbackDelegateReflector.class, params.getVirtualSensorCallback())
              .getDirectChannelCallback();
    }

    /**
     * Notifies the active virtual audio session that the set of app UIDs needing audio routing has
     * changed, triggering creation (when {@code appUids} is non-empty) or release (when empty) of
     * the backing {@link android.media.AudioRecord} and/or {@link android.media.AudioTrack}
     * streams.
     *
     * <p>Must be called after starting audio capture or injection via {@link
     * android.companion.virtual.audio.VirtualAudioDevice}. Creating the backing audio streams
     * requires {@link android.Manifest.permission#MODIFY_AUDIO_ROUTING} to be granted on the
     * context (for {@link VirtualDeviceParams#DEVICE_POLICY_CUSTOM} audio policy, grant the
     * permission for this virtual device's {@link #getDeviceId()}).
     */
    public void notifyAppsNeedingAudioRoutingChanged(int... appUids) {
      requireNonNull(appUids, "appUids must not be null");
      IAudioRoutingCallback callback = audioRoutingCallback;
      if (callback == null) {
        throw new IllegalStateException("No active virtual audio session");
      }
      try {
        callback.onAppsNeedingAudioRoutingChanged(appUids);
      } catch (RemoteException e) {
        throw e.rethrowFromSystemServer();
      }
    }

    @Resetter
    public static void reset() {
      nextDeviceId.set(1);
      nextCameraId.set(1);
      for (VirtualDeviceManager.VirtualDevice virtualDevice : mVirtualDevices) {
        ((ShadowVirtualDevice) Shadow.extract(virtualDevice)).close();
      }
      mVirtualDevices.clear();
      virtualCameras.clear();
    }

    private class VirtualDeviceDelegateImpl {
      @SuppressWarnings("unused")
      public int getDeviceId() {
        return deviceId;
      }

      @SuppressWarnings("unused")
      public int getDevicePolicy(int policyType) {
        return params == null
            ? VirtualDeviceParams.DEVICE_POLICY_DEFAULT
            : params.getDevicePolicy(policyType);
      }

      @SuppressWarnings("unused")
      public void onAudioSessionStarting(
          int displayId,
          IAudioRoutingCallback routingCallback,
          IAudioConfigChangedCallback configChangedCallback) {
        audioRoutingCallback = routingCallback;
      }

      @SuppressWarnings("unused")
      public void onAudioSessionEnded() {
        audioRoutingCallback = null;
      }
    }

    private void removeDisplays() {
      if (displayIds.isEmpty()) {
        return;
      }
      DisplayManagerGlobal displayManagerGlobal = ShadowDisplayManagerGlobal.getGlobalInstance();
      if (displayManagerGlobal != null) {
        ShadowDisplayManagerGlobal shadowDisplayManagerGlobal =
            Shadow.extract(displayManagerGlobal);
        for (int displayId : new ArrayList<>(displayIds)) {
          if (displayIds.remove(Integer.valueOf(displayId))) {
            shadowDisplayManagerGlobal.removeDisplay(displayId);
          }
        }
      } else {
        displayIds.clear();
      }
    }
  }

  @Resetter
  public static void reset() {
    virtualDeviceListeners.clear();
  }

  private static void maybeNotifyVirtualDeviceCreated(int deviceId) {
    maybeNotifyVirtualDeviceListeners(
        listener -> ((VirtualDeviceListener) listener).onVirtualDeviceCreated(deviceId));
  }

  private static void maybeNotifyVirtualDeviceClosed(int deviceId) {
    maybeNotifyVirtualDeviceListeners(
        listener -> ((VirtualDeviceListener) listener).onVirtualDeviceClosed(deviceId));
  }

  private static void maybeNotifyVirtualDeviceListeners(Consumer<Object> action) {
    if (getApiLevel() > UPSIDE_DOWN_CAKE) {
      for (Map.Entry<Object, Executor> entry : virtualDeviceListeners.entrySet()) {
        Object listener = entry.getKey();
        Executor executor = entry.getValue();
        executor.execute(() -> action.accept(listener));
      }
    }
  }

  @ForType(
      className =
          "android.companion.virtual.VirtualDeviceParams$Builder$VirtualSensorCallbackDelegate")
  private interface VirtualSensorCallbackDelegateReflector {
    @Accessor("mCallback")
    VirtualSensorCallback getCallback();

    @Accessor("mDirectChannelCallback")
    VirtualSensorDirectChannelCallback getDirectChannelCallback();
  }

  @ForType(VirtualMouse.class)
  private interface VirtualMouseReflector {
    @Constructor
    VirtualMouse newInstanceV(
        VirtualMouseConfig config, IVirtualDevice virtualDevice, IBinder token);

    @Constructor
    VirtualMouse newInstanceC(
        VirtualMouseConfig config,
        @WithType("android.hardware.input.IVirtualMouse") Object virtualDevice);

    @Constructor
    VirtualMouse newInstance(IVirtualDevice virtualDevice, IBinder token);
  }

  @ForType(VirtualTouchscreen.class)
  private interface VirtualTouchscreenReflector {
    @Constructor
    VirtualTouchscreen newInstanceV(
        VirtualTouchscreenConfig config, IVirtualDevice virtualDevice, IBinder token);

    @Constructor
    VirtualTouchscreen newInstanceC(
        VirtualTouchscreenConfig config,
        @WithType("android.hardware.input.IVirtualTouchscreen") Object virtualDevice);

    @Constructor
    VirtualTouchscreen newInstance(IVirtualDevice virtualDevice, IBinder token);
  }

  @ForType(VirtualKeyboard.class)
  private interface VirtualKeyboardReflector {
    @Constructor
    VirtualKeyboard newInstanceV(
        VirtualKeyboardConfig config, IVirtualDevice virtualDevice, IBinder token);

    @Constructor
    VirtualKeyboard newInstanceC(
        VirtualKeyboardConfig config,
        @WithType("android.hardware.input.IVirtualKeyboard") Object virtualDevice);

    @Constructor
    VirtualKeyboard newInstance(IVirtualDevice virtualDevice, IBinder token);
  }

  @ForType(VirtualDevice.class)
  private interface VirtualDeviceReflector {
    @Constructor
    VirtualDevice newInstanceV(
        IVirtualDevice virtualDevice, int id, String persistentId, String name);

    @Constructor
    VirtualDevice newInstanceC(
        IVirtualDevice virtualDevice,
        int id,
        int profileId,
        String persistentId,
        String name,
        CharSequence displayName);

    @Constructor
    VirtualDevice newInstancePostC(
        IVirtualDevice virtualDevice,
        int id,
        int profileId,
        String persistentId,
        String name,
        CharSequence displayName,
        Set<String> requiredDisplayCategories);

    @Constructor
    VirtualDevice newInstance(int id, String name);
  }

  @ForType(className = "android.companion.virtual.VirtualDeviceInternal")
  interface VirtualDeviceInternalReflector {
    @Accessor("mVirtualDevice")
    IVirtualDevice getVirtualDevice();

    @Accessor("mVirtualDevice")
    void setVirtualDevice(IVirtualDevice virtualDevice);

    @Accessor("mVirtualAudioDevice")
    @Nullable
    VirtualAudioDevice getVirtualAudioDevice();

    @Accessor("mVirtualAudioDevice")
    void setVirtualAudioDevice(@Nullable VirtualAudioDevice virtualAudioDevice);
  }

  @ForType(VirtualDeviceManager.VirtualDevice.class)
  interface DeviceManagerVirtualDeviceReflector {
    @Direct
    void close();

    String getPersistentDeviceId();

    @Accessor("mVirtualDeviceInternal")
    Object getVirtualDeviceInternal();

    @Constructor
    VirtualDeviceManager.VirtualDevice newInstance(
        IVirtualDeviceManager service,
        Context context,
        int associationId,
        VirtualDeviceParams params);

    VirtualDisplay createVirtualDisplay(
        int width,
        int height,
        int densityDpi,
        Surface surface,
        int flags,
        Executor executor,
        VirtualDisplay.Callback callback);
  }

  private interface VirtualDeviceDelegate {
    @SuppressWarnings("unused")
    int[] getDisplayIds();
  }
}
