package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static android.os.Build.VERSION_CODES.N_MR1;
import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.R;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;
import static org.robolectric.util.ReflectionHelpers.callConstructor;
import static org.robolectric.util.ReflectionHelpers.getStaticField;

import android.Manifest;
import android.annotation.RequiresApi;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.usb.UsbAccessory;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.hardware.usb.UsbPort;
import android.hardware.usb.UsbPortStatus;
import android.os.ParcelFileDescriptor;
import com.google.common.base.Preconditions;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.HiddenApi;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.annotation.Resetter;
import org.robolectric.util.reflector.ForType;

/** Robolectric implementation of {@link android.hardware.usb.UsbManager}. */
@Implements(UsbManager.class)
public class ShadowUsbManager {

  @RealObject private UsbManager realUsbManager;

  /**
   * A mapping from the package names to a list of USB devices for which permissions are granted.
   */
  private static final HashMap<String, List<UsbDevice>> grantedDevicePermissions = new HashMap<>();

  /**
   * A mapping from the package names to a list of USB accessories for which permissions are
   * granted.
   */
  private static final HashMap<String, List<UsbAccessory>> grantedAccessoryPermissions =
      new HashMap<>();

  /**
   * A mapping from the USB device names to the USB device instances.
   *
   * @see UsbManager#getDeviceList()
   */
  private static final HashMap<String, UsbDevice> usbDevices = new HashMap<>();

  /** A mapping from USB port ID to the port object. */
  private static final HashMap<String, UsbPort> usbPorts = new HashMap<>();

  /** A mapping from USB port to the status of that port. */
  private static final HashMap<UsbPort, UsbPortStatus> usbPortStatuses = new HashMap<>();

  private static UsbAccessory attachedUsbAccessory = null;

  /** Permission requests waiting for the user's answer, keyed by device or accessory. */
  private static final Map<Object, List<PendingIntent>> pendingPermissionRequests =
      new LinkedHashMap<>();

  @Resetter
  public static void reset() {
    grantedDevicePermissions.clear();
    grantedAccessoryPermissions.clear();
    usbDevices.clear();
    usbPorts.clear();
    usbPortStatuses.clear();
    attachedUsbAccessory = null;
    pendingPermissionRequests.clear();
  }

  /**
   * As on a device: if the app already has permission for {@code device}, answers at once with
   * {@link UsbManager#EXTRA_PERMISSION_GRANTED} true; if the device captures video and the app may
   * not use the camera, answers at once with false and shows no dialog; otherwise the request
   * waits, as for the user to answer the permission dialog, until the test calls {@link
   * #answerPermissionRequest(UsbDevice, boolean)}.
   */
  @Implementation
  protected void requestPermission(UsbDevice device, PendingIntent pi) {
    if (hasPermission(device)) {
      sendPermissionResult(pi, deviceResult(device), true);
    } else if (!isCameraPermissionGranted(device)) {
      sendPermissionResult(pi, deviceResult(device), false);
    } else {
      addPendingPermissionRequest(device, pi);
    }
  }

  /** As {@link #requestPermission(UsbDevice, PendingIntent)}, for an accessory. */
  @Implementation
  protected void requestPermission(UsbAccessory accessory, PendingIntent pi) {
    if (hasPermission(accessory)) {
      sendPermissionResult(pi, accessoryResult(accessory), true);
    } else {
      addPendingPermissionRequest(accessory, pi);
    }
  }

  /** Whether a permission request for {@code device} is waiting for the user's answer. */
  public boolean hasPendingPermissionRequest(UsbDevice device) {
    return pendingPermissionRequests.containsKey(device);
  }

  /** Whether a permission request for {@code accessory} is waiting for the user's answer. */
  public boolean hasPendingPermissionRequest(UsbAccessory accessory) {
    return pendingPermissionRequests.containsKey(accessory);
  }

  /**
   * Answers the pending permission requests for {@code device} as the user would in the permission
   * dialog. If {@code granted}, the app is granted permission for the device first.
   */
  public void answerPermissionRequest(UsbDevice device, boolean granted) {
    if (granted && !hasPermission(device)) {
      grantPermission(device);
    }
    for (PendingIntent pi : removePendingPermissionRequests(device)) {
      sendPermissionResult(pi, deviceResult(device), granted);
    }
  }

  /** As {@link #answerPermissionRequest(UsbDevice, boolean)}, for an accessory. */
  public void answerPermissionRequest(UsbAccessory accessory, boolean granted) {
    if (granted && !hasPermission(accessory)) {
      grantPermission(accessory);
    }
    for (PendingIntent pi : removePendingPermissionRequests(accessory)) {
      sendPermissionResult(pi, accessoryResult(accessory), granted);
    }
  }

  private static void addPendingPermissionRequest(Object target, PendingIntent pi) {
    pendingPermissionRequests.computeIfAbsent(target, t -> new ArrayList<>()).add(pi);
  }

  private static List<PendingIntent> removePendingPermissionRequests(Object target) {
    List<PendingIntent> requests = pendingPermissionRequests.remove(target);
    return requests != null ? requests : new ArrayList<>();
  }

  /**
   * As in the USB service from R: a device that captures video needs the app to hold {@link
   * Manifest.permission#CAMERA}, if the app targets P or later.
   */
  private static boolean isCameraPermissionGranted(UsbDevice device) {
    if (RuntimeEnvironment.getApiLevel() < R || !device.getHasVideoCapture()) {
      return true;
    }
    Context context = RuntimeEnvironment.getApplication();
    return context.getApplicationInfo().targetSdkVersion < P
        || context.checkSelfPermission(Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED;
  }

  private static Intent deviceResult(UsbDevice device) {
    return new Intent().putExtra(UsbManager.EXTRA_DEVICE, device);
  }

  private static Intent accessoryResult(UsbAccessory accessory) {
    return new Intent().putExtra(UsbManager.EXTRA_ACCESSORY, accessory);
  }

  private static void sendPermissionResult(PendingIntent pi, Intent result, boolean granted) {
    result.putExtra(UsbManager.EXTRA_PERMISSION_GRANTED, granted);
    try {
      pi.send(RuntimeEnvironment.getApplication(), 0, result);
    } catch (PendingIntent.CanceledException e) {
      // As on a device, a cancelled PendingIntent gets no answer.
    }
  }

  /**
   * Returns true if the caller has permission to access the device. As on a device, an app that may
   * not use the camera has no permission for a device that captures video.
   */
  @Implementation
  protected boolean hasPermission(UsbDevice device) {
    if (!isCameraPermissionGranted(device)) {
      return false;
    }
    return hasPermissionForPackage(device, RuntimeEnvironment.getApplication().getPackageName());
  }

  /** Returns true if the given package has permission to access the device. */
  public boolean hasPermissionForPackage(UsbDevice device, String packageName) {
    List<UsbDevice> usbDevices = grantedDevicePermissions.get(packageName);
    return usbDevices != null && usbDevices.contains(device);
  }

  /** Returns true if the caller has permission to access the accessory. */
  @Implementation
  protected boolean hasPermission(UsbAccessory accessory) {
    return hasPermissionForPackage(accessory, RuntimeEnvironment.getApplication().getPackageName());
  }

  /** Returns true if the given package has permission to access the device. */
  public boolean hasPermissionForPackage(UsbAccessory accessory, String packageName) {
    List<UsbAccessory> usbAccessories = grantedAccessoryPermissions.get(packageName);
    return usbAccessories != null && usbAccessories.contains(accessory);
  }

  @Implementation
  @HiddenApi
  protected void grantPermission(UsbDevice device) {
    grantPermission(device, RuntimeEnvironment.getApplication().getPackageName());
  }

  @Implementation(minSdk = N_MR1)
  @HiddenApi // SystemApi
  protected void grantPermission(UsbDevice device, String packageName) {
    List<UsbDevice> usbDevices = grantedDevicePermissions.get(packageName);
    if (usbDevices == null) {
      usbDevices = new ArrayList<>();
      grantedDevicePermissions.put(packageName, usbDevices);
    }
    usbDevices.add(device);
  }

  /** Grants permission for the accessory. */
  public void grantPermission(UsbAccessory accessory) {
    String packageName = RuntimeEnvironment.getApplication().getPackageName();
    List<UsbAccessory> usbAccessories = grantedAccessoryPermissions.get(packageName);
    if (usbAccessories == null) {
      usbAccessories = new ArrayList<>();
      grantedAccessoryPermissions.put(packageName, usbAccessories);
    }
    usbAccessories.add(accessory);
  }

  /**
   * Revokes permission to a USB device granted to a package. This method does nothing if the
   * package doesn't have permission to access the device.
   */
  @Implementation(minSdk = CINNAMON_BUN)
  @SuppressWarnings("ProtectedImplementationLintCheck")
  public void revokePermission(UsbDevice device, String packageName) {
    List<UsbDevice> usbDevices = grantedDevicePermissions.get(packageName);
    if (usbDevices != null) {
      usbDevices.remove(device);
    }
  }

  /**
   * Revokes permission to a USB accessory granted to a package. This method does nothing if the
   * package doesn't have permission to access the accessory.
   */
  public void revokePermission(UsbAccessory accessory, String packageName) {
    List<UsbAccessory> usbAccessories = grantedAccessoryPermissions.get(packageName);
    if (usbAccessories != null) {
      usbAccessories.remove(accessory);
    }
  }

  /**
   * Returns a HashMap containing all USB devices currently attached. USB device name is the key for
   * the returned HashMap. The result will be empty if no devices are attached, or if USB host mode
   * is inactive or unsupported.
   */
  @Implementation
  protected HashMap<String, UsbDevice> getDeviceList() {
    return new HashMap<>(usbDevices);
  }

  @Implementation
  protected UsbAccessory[] getAccessoryList() {
    // Currently Android only supports having a single accessory attached, and if nothing
    // is attached, this method actually returns null in the real implementation.
    if (attachedUsbAccessory == null) {
      return null;
    }

    return new UsbAccessory[] {attachedUsbAccessory};
  }

  /** Sets the currently attached Usb accessory returned in #getAccessoryList. */
  public void setAttachedUsbAccessory(UsbAccessory usbAccessory) {
    attachedUsbAccessory = usbAccessory;
  }

  /**
   * Adds a USB device into available USB devices map with permission value. If the USB device
   * already exists, updates the USB device with new permission value.
   */
  public void addOrUpdateUsbDevice(UsbDevice usbDevice, boolean hasPermission) {
    Objects.requireNonNull(usbDevice);
    Objects.requireNonNull(usbDevice.getDeviceName());
    usbDevices.put(usbDevice.getDeviceName(), usbDevice);
    if (hasPermission) {
      grantPermission(usbDevice);
    } else {
      revokePermission(usbDevice, RuntimeEnvironment.getApplication().getPackageName());
    }
  }

  /** Removes a USB device from available USB devices map. */
  public void removeUsbDevice(UsbDevice usbDevice) {
    Objects.requireNonNull(usbDevice);
    usbDevices.remove(usbDevice.getDeviceName());
    revokePermission(usbDevice, RuntimeEnvironment.getApplication().getPackageName());
  }

  @Implementation(maxSdk = P)
  @HiddenApi
  protected @ClassName("android.hardware.usb.UsbPort[]") Object getPorts() {
    return usbPortStatuses.keySet().toArray(new UsbPort[0]);
  }

  @Implementation(minSdk = Q, methodName = "getPorts")
  @HiddenApi
  protected List</*android.hardware.usb.UsbPort*/ ?> getPortsFromQ() {
    return new ArrayList<>(usbPortStatuses.keySet());
  }

  /** Remove all added ports from UsbManager. */
  public void clearPorts() {
    usbPorts.clear();
    usbPortStatuses.clear();
  }

  /** Adds a USB port with given ID to UsbManager. */
  public void addPort(String portId) {
    if (RuntimeEnvironment.getApiLevel() >= Q) {
      addPort(
          portId,
          UsbPortStatus.MODE_DUAL,
          UsbPortStatus.POWER_ROLE_SINK,
          UsbPortStatus.DATA_ROLE_DEVICE,
          0);
      return;
    }

    UsbPort usbPort =
        callConstructor(
            UsbPort.class,
            from(String.class, portId),
            from(int.class, getStaticField(UsbPort.class, "MODE_DUAL")));
    usbPorts.put(portId, usbPort);
    usbPortStatuses.put(
        usbPort,
        (UsbPortStatus)
            createUsbPortStatus(
                getStaticField(UsbPort.class, "MODE_DUAL"),
                getStaticField(UsbPort.class, "POWER_ROLE_SINK"),
                getStaticField(UsbPort.class, "DATA_ROLE_DEVICE"),
                0));
  }

  /** Adds a USB port with given ID and {@link UsbPortStatus} parameters to UsbManager for Q+. */
  @RequiresApi(Q)
  public void addPort(
      String portId,
      int statusCurrentMode,
      int statusCurrentPowerRole,
      int statusCurrentDataRole,
      int statusSupportedRoleCombinations) {
    Preconditions.checkState(RuntimeEnvironment.getApiLevel() >= Q);
    UsbPort usbPort = (UsbPort) createUsbPort(realUsbManager, portId, statusCurrentMode);
    usbPorts.put(portId, usbPort);
    usbPortStatuses.put(
        usbPort,
        (UsbPortStatus)
            createUsbPortStatus(
                statusCurrentMode,
                statusCurrentPowerRole,
                statusCurrentDataRole,
                statusSupportedRoleCombinations));
  }

  /**
   * Returns the {@link UsbPortStatus} corresponding to the {@link UsbPort} with given {@code
   * portId} if present; otherwise returns {@code null}.
   */
  @Nullable
  public /* UsbPortStatus */ Object getPortStatus(String portId) {
    return usbPortStatuses.get(usbPorts.get(portId));
  }

  @Implementation
  @HiddenApi
  protected UsbPortStatus getPortStatus(UsbPort port) {
    return usbPortStatuses.get(port);
  }

  @Implementation
  @HiddenApi
  protected void setPortRoles(UsbPort port, int powerRole, int dataRole) {
    UsbPortStatus status = usbPortStatuses.get(port);
    usbPortStatuses.put(
        port,
        (UsbPortStatus)
            createUsbPortStatus(
                status.getCurrentMode(),
                powerRole,
                dataRole,
                status.getSupportedRoleCombinations()));
    RuntimeEnvironment.getApplication()
        .sendBroadcast(new Intent(UsbManager.ACTION_USB_PORT_CHANGED));
  }

  /** Opens a file descriptor from a temporary file. */
  @Implementation
  protected UsbDeviceConnection openDevice(UsbDevice device) {
    return createUsbDeviceConnection(device);
  }

  /** Opens a file descriptor from a temporary file. */
  @Implementation
  protected ParcelFileDescriptor openAccessory(UsbAccessory accessory) {
    try {
      File tmpUsbDir =
          RuntimeEnvironment.getTempDirectory().createIfNotExists("usb-accessory").toFile();
      return ParcelFileDescriptor.open(
          new File(tmpUsbDir, "usb-accessory-file"), ParcelFileDescriptor.MODE_READ_WRITE);
    } catch (FileNotFoundException error) {
      throw new RuntimeException("Error shadowing openAccessory", error);
    }
  }

  /**
   * Helper method for creating a {@link UsbPortStatus}.
   *
   * <p>Returns Object to avoid referencing the API M+ UsbPortStatus when running on older
   * platforms.
   */
  private static Object createUsbPortStatus(
      int currentMode, int currentPowerRole, int currentDataRole, int supportedRoleCombinations) {
    if (RuntimeEnvironment.getApiLevel() >= Q) {
      return new UsbPortStatus(
          currentMode, currentPowerRole, currentDataRole, supportedRoleCombinations, 0, 0);
    }
    return callConstructor(
        UsbPortStatus.class,
        from(int.class, currentMode),
        from(int.class, currentPowerRole),
        from(int.class, currentDataRole),
        from(int.class, supportedRoleCombinations));
  }

  /**
   * Helper method for creating a {@link UsbPort}.
   *
   * <p>Returns Object to avoid referencing the API M+ UsbPort when running on older platforms.
   */
  private static Object createUsbPort(UsbManager usbManager, String id, int supportedModes) {
    if (RuntimeEnvironment.getApiLevel() >= Q) {
      return new UsbPort(usbManager, id, supportedModes, 0, false, false);
    }
    return callConstructor(
        UsbPort.class,
        from(UsbManager.class, usbManager),
        from(String.class, id),
        from(int.class, supportedModes));
  }

  /** Helper method for creating a {@link UsbDeviceConnection}. */
  private static UsbDeviceConnection createUsbDeviceConnection(UsbDevice device) {
    return callConstructor(UsbDeviceConnection.class, from(UsbDevice.class, device));
  }

  /** Accessor interface for {@link UsbManager}'s internals. */
  @ForType(UsbManager.class)
  public interface UsbManagerReflector {

    UsbPort[] getPorts();

    UsbPortStatus getPortStatus(UsbPort port);

    void setPortRoles(UsbPort port, int powerRole, int dataRole);
  }

  /** Accessor interface for {@link UsbManager}'s internals (Q+). */
  @ForType(UsbManager.class)
  public interface UsbManagerQReflector {

    List<UsbPort> getPorts();
  }
}
