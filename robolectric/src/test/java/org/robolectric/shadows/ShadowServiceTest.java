package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.TIRAMISU;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest.permission;
import android.app.Application;
import android.app.MissingForegroundServiceTypeException;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ServiceInfo;
import android.media.MediaScannerConnection;
import android.os.IBinder;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.junit.rules.SetSystemPropertyRule;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;

@RunWith(AndroidJUnit4.class)
public class ShadowServiceTest {
  @Rule public SetSystemPropertyRule setSystemPropertyRule = new SetSystemPropertyRule();

  private MyService service;
  private Notification.Builder notBuilder;

  NotificationManager nm2 =
      (NotificationManager)
          ApplicationProvider.getApplicationContext()
              .getSystemService(Context.NOTIFICATION_SERVICE);

  @Before
  public void setup() {
    service = Robolectric.setupService(MyService.class);
    notBuilder =
        new Notification.Builder(service)
            .setSmallIcon(1)
            .setContentTitle("Test")
            .setContentText("Hi there");
  }

  @Test
  public void shouldUnbindServiceAtShadowApplication() {
    Application application = ApplicationProvider.getApplicationContext();
    ServiceConnection conn = Shadow.newInstanceOf(MediaScannerConnection.class);
    service.bindService(new Intent("dummy").setPackage("dummy.package"), conn, 0);
    assertThat(shadowOf(application).getUnboundServiceConnections()).isEmpty();
    service.unbindService(conn);
    assertThat(shadowOf(application).getUnboundServiceConnections()).hasSize(1);
  }

  @Test
  public void shouldUnbindServiceSuccessfully() {
    ServiceConnection conn = Shadow.newInstanceOf(MediaScannerConnection.class);
    service.unbindService(conn);
  }

  @Test
  public void shouldUnbindServiceWithExceptionWhenRequested() {
    shadowOf(RuntimeEnvironment.getApplication()).setUnbindServiceShouldThrowIllegalArgument(true);
    ServiceConnection conn = Shadow.newInstanceOf(MediaScannerConnection.class);
    try {
      service.unbindService(conn);
      fail("Should throw");
    } catch (IllegalArgumentException e) {
      // Expected.
    }
  }

  @Test
  public void startForeground() {
    Notification n = notBuilder.build();
    service.startForeground(23, n);
    assertThat(shadowOf(service).getLastForegroundNotification()).isSameInstanceAs(n);
    assertThat(shadowOf(service).getLastForegroundNotificationId()).isEqualTo(23);
    assertThat(shadowOf(nm2).getNotification(23)).isSameInstanceAs(n);
    assertThat(n.flags & Notification.FLAG_FOREGROUND_SERVICE).isNotEqualTo(0);
  }

  @Test
  @Config(minSdk = Q)
  public void startForegroundWithForegroundServiceType() {
    Notification n = notBuilder.build();
    service.startForeground(23, n, 64);
    assertThat(shadowOf(service).getLastForegroundNotification()).isSameInstanceAs(n);
    assertThat(shadowOf(service).getLastForegroundNotificationId()).isEqualTo(23);
    assertThat(shadowOf(nm2).getNotification(23)).isSameInstanceAs(n);
    assertThat(n.flags & Notification.FLAG_FOREGROUND_SERVICE).isNotEqualTo(0);
    assertThat(service.getForegroundServiceType()).isEqualTo(64);
  }

  @Test
  public void startForegroundWithException() {
    shadowOf(service).setThrowInStartForeground(new RuntimeException("test"));
    Notification n = notBuilder.build();
    RuntimeException e = assertThrows(RuntimeException.class, () -> service.startForeground(23, n));
    assertThat(e).hasMessageThat().isEqualTo("test");
  }

  @Test
  public void stopForeground() {
    service.stopForeground(true);
    assertThat(shadowOf(service).isForegroundStopped()).isTrue();
    assertThat(shadowOf(service).getNotificationShouldRemoved()).isTrue();
  }

  @Test
  public void stopForegroundRemovesNotificationIfAsked() {
    service.startForeground(21, notBuilder.build());
    service.stopForeground(true);
    assertThat(shadowOf(nm2).getNotification(21)).isNull();
  }

  /**
   * According to spec, if the foreground notification is not removed earlier, then it will be
   * removed when the service is destroyed.
   */
  @Test
  public void stopForegroundDoesntRemoveNotificationUnlessAsked() {
    Notification n = notBuilder.build();
    service.startForeground(21, n);
    service.stopForeground(false);
    assertThat(shadowOf(nm2).getNotification(21)).isSameInstanceAs(n);
  }

  @Test
  public void stopForegroundDoesntDetachNotificationUnlessAsked() {
    service.startForeground(21, notBuilder.build());
    service.stopForeground(false);
    assertThat(shadowOf(service).isLastForegroundNotificationAttached()).isTrue();
  }

  /**
   * According to spec, if the foreground notification is not removed earlier, then it will be
   * removed when the service is destroyed.
   */
  @Test
  public void onDestroyRemovesNotification() {
    Notification n = notBuilder.build();
    service.startForeground(21, n);
    service.onDestroy();
    assertThat(shadowOf(nm2).getNotification(21)).isNull();
  }

  /**
   * Since Nougat, it's been possible to detach the foreground notification from the service,
   * allowing it to remain after the service dies.
   */
  @Test
  public void onDestroyDoesntRemoveDetachedNotification() {
    Notification n = notBuilder.build();
    service.startForeground(21, n);
    service.stopForeground(Service.STOP_FOREGROUND_DETACH);
    service.onDestroy();
    assertThat(shadowOf(nm2).getNotification(21)).isSameInstanceAs(n);
  }

  @Test
  public void shouldStopSelf() {
    service.stopSelf();
    assertThat(shadowOf(service).isStoppedBySelf()).isTrue();
  }

  @Test
  public void shouldStopSelfWithId() {
    service.stopSelf(1);
    assertThat(shadowOf(service).isStoppedBySelf()).isTrue();
    assertThat(shadowOf(service).getStopSelfId()).isEqualTo(1);
  }

  @Test
  public void shouldStopSelfResultWithId() {
    service.stopSelfResult(1);
    assertThat(shadowOf(service).isStoppedBySelf()).isTrue();
    assertThat(shadowOf(service).getStopSelfResultId()).isEqualTo(1);
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void startForeground_targetingU_withoutManifestType_throws() {
    setSystemPropertyRule.set("robolectric.validateForegroundServiceTypes", "true");
    targetUWithService(ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE);

    assertThrows(
        MissingForegroundServiceTypeException.class,
        () -> service.startForeground(1, notBuilder.build()));
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void startForeground_targetingU_typeNotInManifest_throws() {
    setSystemPropertyRule.set("robolectric.validateForegroundServiceTypes", "true");
    targetUWithService(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
    shadowOf(RuntimeEnvironment.getApplication())
        .grantPermissions(
            permission.FOREGROUND_SERVICE_DATA_SYNC, permission.FOREGROUND_SERVICE_LOCATION);

    assertThrows(
        IllegalArgumentException.class,
        () ->
            service.startForeground(
                1, notBuilder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION));
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void startForeground_targetingU_withoutTypePermission_throws() {
    setSystemPropertyRule.set("robolectric.validateForegroundServiceTypes", "true");
    targetUWithService(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);

    assertThrows(SecurityException.class, () -> service.startForeground(1, notBuilder.build()));
    assertThat(shadowOf(service).getLastForegroundNotification()).isNull();
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void startForeground_targetingU_withTypePermission_starts() {
    setSystemPropertyRule.set("robolectric.validateForegroundServiceTypes", "true");
    targetUWithService(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
    shadowOf(RuntimeEnvironment.getApplication())
        .grantPermissions(permission.FOREGROUND_SERVICE_DATA_SYNC);

    service.startForeground(1, notBuilder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);

    assertThat(service.getForegroundServiceType())
        .isEqualTo(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void startForeground_targetingU_withTypePermissionInManifest_starts() {
    setSystemPropertyRule.set("robolectric.validateForegroundServiceTypes", "true");
    targetUWithService(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
    Application application = RuntimeEnvironment.getApplication();
    shadowOf(application.getPackageManager())
            .getInternalMutablePackageInfo(application.getPackageName())
            .requestedPermissions =
        new String[] {permission.FOREGROUND_SERVICE_DATA_SYNC};

    service.startForeground(1, notBuilder.build());

    assertThat(shadowOf(service).getLastForegroundNotification()).isNotNull();
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void startForeground_targetingT_withoutManifestType_starts() {
    setSystemPropertyRule.set("robolectric.validateForegroundServiceTypes", "true");
    registerService(ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE);
    RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = TIRAMISU;

    service.startForeground(1, notBuilder.build());

    assertThat(shadowOf(service).getLastForegroundNotification()).isNotNull();
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void startForeground_targetingU_withoutValidationProperty_withoutManifestType_starts() {
    targetUWithService(ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE);

    service.startForeground(1, notBuilder.build());

    assertThat(shadowOf(service).getLastForegroundNotification()).isNotNull();
  }

  private void targetUWithService(int manifestType) {
    RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = UPSIDE_DOWN_CAKE;
    registerService(manifestType);
  }

  private void registerService(int manifestType) {
    Application application = RuntimeEnvironment.getApplication();
    ServiceInfo serviceInfo = new ServiceInfo();
    serviceInfo.packageName = application.getPackageName();
    serviceInfo.name = MyService.class.getName();
    serviceInfo.applicationInfo = application.getApplicationInfo();
    ReflectionHelpers.setField(serviceInfo, "mForegroundServiceType", manifestType);
    shadowOf(application.getPackageManager()).addOrUpdateService(serviceInfo);
  }

  public static class MyService extends Service {
    @Override
    public void onDestroy() {
      super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
      return null;
    }
  }
}
