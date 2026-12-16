package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;

import android.Manifest;
import android.app.MissingForegroundServiceTypeException;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.pm.ServiceInfo.ForegroundServiceType;
import com.google.common.collect.ImmutableMap;
import java.util.Arrays;
import java.util.Map;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;

/**
 * Shadow for {@link Service}.
 *
 * <p>Set the {@code robolectric.validateForegroundServiceTypes} system property to {@code true} to
 * make {@link Service#startForeground} apply the foreground service type checks a device applies
 * from U to an app targeting U or above. It is off by default.
 */
@SuppressWarnings({"UnusedDeclaration"})
@Implements(Service.class)
public class ShadowService extends ShadowContextWrapper {
  @RealObject Service realService;

  private int lastForegroundNotificationId;
  private Notification lastForegroundNotification;
  private boolean lastForegroundNotificationAttached = false;
  private boolean selfStopped = false;
  private boolean foregroundStopped;
  private boolean notificationShouldRemoved;
  private Exception exceptionForStartForeground = null;
  private int stopSelfId;
  private int stopSelfResultId;
  private int foregroundServiceType;

  @Implementation
  protected void onDestroy() {
    if (lastForegroundNotificationAttached) {
      lastForegroundNotificationAttached = false;
      removeForegroundNotification();
    }
  }

  @Implementation
  protected void stopSelf() {
    selfStopped = true;
  }

  @Implementation
  protected void stopSelf(int id) {
    selfStopped = true;
    stopSelfId = id;
  }

  @Implementation
  protected boolean stopSelfResult(int id) {
    selfStopped = true;
    stopSelfResultId = id;
    return true;
  }

  @Implementation
  protected void startForeground(int id, Notification notification) throws Exception {
    if (exceptionForStartForeground != null) {
      throw exceptionForStartForeground;
    }
    validateForegroundServiceType(ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST);
    attachForegroundNotification(id, notification);
    this.foregroundServiceType = 0;
  }

  private void attachForegroundNotification(int id, Notification notification) {
    foregroundStopped = false;
    lastForegroundNotificationId = id;
    lastForegroundNotification = notification;
    lastForegroundNotificationAttached = true;
    notification.flags |= Notification.FLAG_FOREGROUND_SERVICE;
    NotificationManager nm =
        (NotificationManager)
            RuntimeEnvironment.getApplication().getSystemService(Context.NOTIFICATION_SERVICE);
    nm.notify(id, notification);
  }

  @Implementation(minSdk = Q)
  protected void startForeground(
      int id, Notification notification, @ForegroundServiceType int foregroundServiceType)
      throws Exception {
    if (validateForegroundServiceTypes()) {
      if (exceptionForStartForeground != null) {
        throw exceptionForStartForeground;
      }
      validateForegroundServiceType(foregroundServiceType);
      attachForegroundNotification(id, notification);
    } else {
      startForeground(id, notification);
    }
    this.foregroundServiceType = foregroundServiceType;
  }

  private static boolean validateForegroundServiceTypes() {
    return Boolean.getBoolean("robolectric.validateForegroundServiceTypes");
  }

  /**
   * Applies the U checks for an app targeting U or above: the service declares {@code
   * android:foregroundServiceType} in the manifest, the requested types are among the declared
   * ones, and the app has the {@code FOREGROUND_SERVICE_*} permission for each type. Those are
   * normal permissions, granted on a device when the manifest requests them, so one the manifest
   * requests counts as held. The runtime permissions some types also need are not checked, and
   * services not in the manifest are skipped. Only applied when the {@code
   * robolectric.validateForegroundServiceTypes} system property is {@code true}.
   */
  private void validateForegroundServiceType(int requestedType) {
    if (!validateForegroundServiceTypes() || RuntimeEnvironment.getApiLevel() < UPSIDE_DOWN_CAKE) {
      return;
    }
    Context context = RuntimeEnvironment.getApplication();
    if (context.getApplicationInfo().targetSdkVersion < UPSIDE_DOWN_CAKE) {
      return;
    }
    ServiceInfo serviceInfo;
    try {
      serviceInfo =
          context
              .getPackageManager()
              .getServiceInfo(new ComponentName(context, realService.getClass()), 0);
    } catch (PackageManager.NameNotFoundException e) {
      return;
    }
    int manifestType = serviceInfo.getForegroundServiceType();
    int type =
        requestedType == ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST
            ? manifestType
            : requestedType;
    if (type == ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE) {
      throw new MissingForegroundServiceTypeException(
          "Starting FGS without a type callerApp="
              + context.getPackageName()
              + " targetSDK="
              + context.getApplicationInfo().targetSdkVersion);
    }
    if ((type & ~manifestType) != 0) {
      throw new IllegalArgumentException(
          "foregroundServiceType 0x"
              + Integer.toHexString(type)
              + " is not a subset of foregroundServiceType attribute 0x"
              + Integer.toHexString(manifestType)
              + " in service element of manifest file");
    }
    for (Map.Entry<Integer, String> entry : FOREGROUND_SERVICE_TYPE_PERMISSIONS.entrySet()) {
      if ((type & entry.getKey()) != 0 && !hasNormalPermission(context, entry.getValue())) {
        throw new SecurityException(
            "Starting FGS with type 0x"
                + Integer.toHexString(entry.getKey())
                + " callerApp="
                + context.getPackageName()
                + " targetSDK="
                + context.getApplicationInfo().targetSdkVersion
                + " requires permissions: all of the permissions allOf=true ["
                + entry.getValue()
                + "]");
      }
    }
  }

  private static boolean hasNormalPermission(Context context, String permission) {
    if (context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
      return true;
    }
    try {
      String[] requested =
          context
              .getPackageManager()
              .getPackageInfo(context.getPackageName(), PackageManager.GET_PERMISSIONS)
              .requestedPermissions;
      return requested != null && Arrays.asList(requested).contains(permission);
    } catch (PackageManager.NameNotFoundException e) {
      return false;
    }
  }

  private static final ImmutableMap<Integer, String> FOREGROUND_SERVICE_TYPE_PERMISSIONS =
      ImmutableMap.<Integer, String>builder()
          .put(
              ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA,
              Manifest.permission.FOREGROUND_SERVICE_CAMERA)
          .put(
              ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
              Manifest.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE)
          .put(
              ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
              Manifest.permission.FOREGROUND_SERVICE_DATA_SYNC)
          .put(
              ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH,
              Manifest.permission.FOREGROUND_SERVICE_HEALTH)
          .put(
              ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
              Manifest.permission.FOREGROUND_SERVICE_LOCATION)
          .put(
              ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
              Manifest.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK)
          .put(
              ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING,
              Manifest.permission.FOREGROUND_SERVICE_MEDIA_PROCESSING)
          .put(
              ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
              Manifest.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION)
          .put(
              ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
              Manifest.permission.FOREGROUND_SERVICE_MICROPHONE)
          .put(
              ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL,
              Manifest.permission.FOREGROUND_SERVICE_PHONE_CALL)
          .put(
              ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING,
              Manifest.permission.FOREGROUND_SERVICE_REMOTE_MESSAGING)
          .put(
              ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
              Manifest.permission.FOREGROUND_SERVICE_SPECIAL_USE)
          .put(
              ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
              Manifest.permission.FOREGROUND_SERVICE_SYSTEM_EXEMPTED)
          .buildOrThrow();

  @Implementation
  protected void stopForeground(boolean removeNotification) {
    foregroundStopped = true;
    notificationShouldRemoved = removeNotification;
    if (removeNotification) {
      removeForegroundNotification();
    }
  }

  @Implementation(minSdk = Q)
  @ForegroundServiceType
  protected int getForegroundServiceType() {
    return foregroundServiceType;
  }

  @Implementation
  protected void stopForeground(int flags) {
    if ((flags & Service.STOP_FOREGROUND_DETACH) != 0) {
      lastForegroundNotificationAttached = false;
    }
    stopForeground((flags & Service.STOP_FOREGROUND_REMOVE) != 0);
  }

  private void removeForegroundNotification() {
    NotificationManager nm =
        (NotificationManager)
            RuntimeEnvironment.getApplication().getSystemService(Context.NOTIFICATION_SERVICE);
    nm.cancel(lastForegroundNotificationId);
    lastForegroundNotification = null;
    lastForegroundNotificationAttached = false;
  }

  public int getLastForegroundNotificationId() {
    return lastForegroundNotificationId;
  }

  public Notification getLastForegroundNotification() {
    return lastForegroundNotification;
  }

  /**
   * Returns whether the last foreground notification is still "attached" to the service, meaning it
   * will be removed when the service is destroyed.
   */
  public boolean isLastForegroundNotificationAttached() {
    return lastForegroundNotificationAttached;
  }

  /**
   * @return Is this service stopped by self.
   */
  public boolean isStoppedBySelf() {
    return selfStopped;
  }

  public boolean isForegroundStopped() {
    return foregroundStopped;
  }

  public boolean getNotificationShouldRemoved() {
    return notificationShouldRemoved;
  }

  /**
   * Returns id passed to {@link #stopSelf(int)} method. Make sure to check result of {@link
   * #isStoppedBySelf()} first.
   */
  public int getStopSelfId() {
    return stopSelfId;
  }

  /**
   * Returns id passed to {@link #stopSelfResult(int)} method. Make sure to check result of {@link
   * #isStoppedBySelf()} first.
   */
  public int getStopSelfResultId() {
    return stopSelfResultId;
  }

  /**
   * Configures the ShadowService so that calls to startForeground() will throw the given Exception.
   * It can throw: {@link android.app.ForegroundServiceStartNotAllowedException}:
   * https://developer.android.com/reference/android/app/ForegroundServiceStartNotAllowedException
   * Or {@link android.app.InvalidForegroundServiceTypeException}:
   * https://developer.android.com/reference/android/app/InvalidForegroundServiceTypeException Or
   * {@link android.app.MissingForegroundServiceTypeException}:
   * https://developer.android.com/reference/android/app/MissingForegroundServiceTypeException Or
   * {@link java.lang.SecurityException}:
   * https://developer.android.com/reference/java/lang/SecurityException
   *
   * <p>Details in:
   * https://developer.android.com/reference/android/app/Service#startForeground(int,%20android.app.Notification)
   */
  public void setThrowInStartForeground(Exception e) {
    exceptionForStartForeground = e;
  }
}
