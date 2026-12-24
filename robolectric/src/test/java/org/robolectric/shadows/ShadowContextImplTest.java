package org.robolectric.shadows;

import static android.content.pm.PackageManager.PERMISSION_DENIED;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.os.Build.VERSION_CODES.O;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.S;
import static android.os.Build.VERSION_CODES.TIRAMISU;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.PendingIntent;
import android.app.WallpaperManager;
import android.bluetooth.BluetoothManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager.NameNotFoundException;
import android.database.sqlite.SQLiteCantOpenDatabaseException;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.view.LayoutInflater;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.runner.intent.IntentCallback;
import androidx.test.runner.intent.IntentMonitorRegistry;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.R;
import org.robolectric.android.util.concurrent.PausedExecutorService;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;

@RunWith(AndroidJUnit4.class)
public class ShadowContextImplTest {
  private final Application context = ApplicationProvider.getApplicationContext();
  private final ShadowContextImpl shadowContext = Shadow.extract(context.getBaseContext());
  private final PausedExecutorService executorService = new PausedExecutorService();

  @Test
  public void deviceProtectedContext() {
    // Regular context should be credential protected, not device protected.
    assertThat(context.isDeviceProtectedStorage()).isFalse();
    assertThat(context.isCredentialProtectedStorage()).isFalse();

    // Device protected storage context should have device protected rather than credential
    // protected storage.
    Context deviceProtectedStorageContext = context.createDeviceProtectedStorageContext();
    assertThat(deviceProtectedStorageContext.isDeviceProtectedStorage()).isTrue();
    assertThat(deviceProtectedStorageContext.isCredentialProtectedStorage()).isFalse();

    // Data dirs of these two contexts must be different locations.
    assertThat(context.getDataDir()).isNotEqualTo(deviceProtectedStorageContext.getDataDir());
  }

  @Test
  public void lockedUser_credentialProtectedStorageUnavailable() throws Exception {
    UserManager userManager = context.getSystemService(UserManager.class);
    Context credentialContext = context.createCredentialProtectedStorageContext();
    Context deviceContext = context.createDeviceProtectedStorageContext();
    context.getApplicationInfo().targetSdkVersion = O;
    shadowOf(userManager).setUserUnlocked(false);

    for (Context ctx : new Context[] {context, credentialContext}) {
      assertThrows(
          FileNotFoundException.class, () -> ctx.openFileOutput("f", Context.MODE_PRIVATE));
      assertThrows(
          SQLiteCantOpenDatabaseException.class,
          () -> ctx.openOrCreateDatabase("d", Context.MODE_PRIVATE, null));
    }

    assertThrows(
        IllegalStateException.class,
        () -> credentialContext.getSharedPreferences("p", Context.MODE_PRIVATE));

    deviceContext.openFileOutput("f", Context.MODE_PRIVATE).close();
    assertThat(deviceContext.getSharedPreferences("p", Context.MODE_PRIVATE)).isNotNull();
    deviceContext.openOrCreateDatabase("d", Context.MODE_PRIVATE, null).close();

    shadowOf(userManager).setUserUnlocked(true);
    context.openFileOutput("f", Context.MODE_PRIVATE).close();
    assertThat(context.getSharedPreferences("p", Context.MODE_PRIVATE)).isNotNull();
    context.openOrCreateDatabase("d", Context.MODE_PRIVATE, null).close();
  }

  @Test
  public void testMoveSharedPreferencesFrom() {
    String PREFS = "PREFS";
    String PREF_NAME = "TOKEN_PREF";

    context
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(PREF_NAME, "token")
        .commit();

    Context dpContext = context.createDeviceProtectedStorageContext();

    assertThat(dpContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains(PREF_NAME))
        .isFalse();
    assertThat(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains(PREF_NAME))
        .isTrue();

    assertThat(dpContext.moveSharedPreferencesFrom(context, PREFS)).isTrue();

    assertThat(dpContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains(PREF_NAME))
        .isTrue();
    assertThat(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains(PREF_NAME))
        .isFalse();
  }

  @Test
  public void getExternalFilesDirs_withType_returnFolderWithGivenTypeName() {
    File[] dirs = context.getExternalFilesDirs("something");
    assertThat(dirs).asList().hasSize(1);
    assertThat(dirs[0].isDirectory()).isTrue();
    assertThat(dirs[0].canWrite()).isTrue();
    assertThat(dirs[0].getName()).isEqualTo("something");
    assertThat(dirs[0].getParentFile().getName()).isEqualTo(context.getPackageName());
  }

  @Test
  public void getExternalFilesDirs_withNullType_returnFolderWithPackageName() {
    File[] dirs = context.getExternalFilesDirs(null);
    assertThat(dirs).asList().hasSize(1);
    assertThat(dirs[0].isDirectory()).isTrue();
    assertThat(dirs[0].canWrite()).isTrue();
    assertThat(dirs[0].getName()).isEqualTo(context.getPackageName());
  }

  @Test
  public void getSystemService_shouldReturnBluetoothAdapter() {
    assertThat(context.getSystemService(Context.BLUETOOTH_SERVICE))
        .isInstanceOf(BluetoothManager.class);
  }

  @Test
  public void getSystemService_shouldReturnWallpaperManager() {
    assertThat(context.getSystemService(Context.WALLPAPER_SERVICE))
        .isInstanceOf(WallpaperManager.class);
  }

  @Test
  public void setSystemService_getSystemServiceReturnsCustomService() {
    String serviceKey = "custom_service";
    assertThat(context.getSystemService(serviceKey)).isNull();

    TestCustomService customService = new TestCustomService();
    shadowContext.setSystemService(serviceKey, customService);
    assertThat(context.getSystemService(serviceKey)).isSameInstanceAs(customService);
  }

  @Test
  public void setSystemService_getSystemServiceReturnsOverriddenSystemService() {
    String serviceKey = Context.WALLPAPER_SERVICE;
    assertThat(context.getSystemService(serviceKey)).isInstanceOf(WallpaperManager.class);

    TestCustomService customService = new TestCustomService();
    shadowContext.setSystemService(serviceKey, customService);
    assertThat(context.getSystemService(serviceKey)).isSameInstanceAs(customService);
  }

  @Test
  public void removeSystemService_getSystemServiceReturnsNull() {
    shadowContext.removeSystemService(Context.WALLPAPER_SERVICE);
    assertThat(context.getSystemService(Context.WALLPAPER_SERVICE)).isNull();
  }

  @Test
  public void startIntentSender_activityIntent() throws IntentSender.SendIntentException {
    PendingIntent intent =
        PendingIntent.getActivity(
            context,
            0,
            new Intent()
                .setClassName(context, "ActivityIntent")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT);

    context.startIntentSender(intent.getIntentSender(), null, 0, 0, 0);

    assertThat(shadowOf(context).getNextStartedActivity().getComponent().getClassName())
        .isEqualTo("ActivityIntent");
  }

  @Test
  public void startIntentSender_broadcastIntent() throws IntentSender.SendIntentException {
    PendingIntent intent =
        PendingIntent.getBroadcast(
            context,
            0,
            new Intent().setClassName(context, "BroadcastIntent"),
            PendingIntent.FLAG_UPDATE_CURRENT);

    context.startIntentSender(intent.getIntentSender(), null, 0, 0, 0);

    assertThat(shadowOf(context).getBroadcastIntents().get(0).getComponent().getClassName())
        .isEqualTo("BroadcastIntent");
  }

  @Test
  public void startIntentSender_serviceIntent() throws IntentSender.SendIntentException {
    PendingIntent intent =
        PendingIntent.getService(
            context,
            0,
            new Intent().setClassName(context, "ServiceIntent"),
            PendingIntent.FLAG_UPDATE_CURRENT);

    context.startIntentSender(intent.getIntentSender(), null, 0, 0, 0);

    assertThat(shadowOf(context).getNextStartedService().getComponent().getClassName())
        .isEqualTo("ServiceIntent");
  }

  @Test
  public void createPackageContext() throws Exception {
    Context packageContext = context.createPackageContext(context.getPackageName(), 0);

    LayoutInflater inflater =
        (LayoutInflater) context.getSystemService(Context.LAYOUT_INFLATER_SERVICE);
    inflater.cloneInContext(packageContext);

    inflater.inflate(R.layout.remote_views, new FrameLayout(context), false);
  }

  @Test
  public void createPackageContextRemoteViews() {
    RemoteViews remoteViews = new RemoteViews(context.getPackageName(), R.layout.remote_views);
    remoteViews.apply(context, new FrameLayout(context));
  }

  @Test
  public void bindServiceAsUser() {
    Intent serviceIntent = new Intent().setPackage("dummy.package");
    ServiceConnection serviceConnection = buildServiceConnection();
    int flags = 0;

    assertThat(
            context.bindServiceAsUser(
                serviceIntent, serviceConnection, flags, Process.myUserHandle()))
        .isTrue();

    assertThat(shadowOf(context).getBoundServiceConnections()).hasSize(1);
  }

  @Test
  public void bindServiceAsUser_shouldThrowOnImplicitIntent() {
    Intent serviceIntent = new Intent();
    ServiceConnection serviceConnection = buildServiceConnection();
    int flags = 0;

    assertThrows(
        IllegalArgumentException.class,
        () ->
            context.bindServiceAsUser(
                serviceIntent, serviceConnection, flags, Process.myUserHandle()));
  }

  @Test
  public void bindService() {
    Intent serviceIntent = new Intent().setPackage("dummy.package");
    ServiceConnection serviceConnection = buildServiceConnection();
    int flags = 0;

    assertThat(context.bindService(serviceIntent, serviceConnection, flags)).isTrue();

    assertThat(shadowOf(context).getBoundServiceConnections()).hasSize(1);
  }

  @Test
  public void bindService_shouldThrowOnImplicitIntent() {
    Intent serviceIntent = new Intent();
    ServiceConnection serviceConnection = buildServiceConnection();
    int flags = 0;

    assertThrows(
        IllegalArgumentException.class,
        () -> context.bindService(serviceIntent, serviceConnection, flags));
  }

  @Test
  public void bindService_unbindable() {
    String action = "foo-action";
    Intent serviceIntent = new Intent(action).setPackage("dummy.package");
    ServiceConnection serviceConnection = buildServiceConnection();
    int flags = 0;
    shadowOf(context).declareActionUnbindable(action);

    assertThat(context.bindService(serviceIntent, serviceConnection, flags)).isFalse();
  }

  @Test
  @Config(minSdk = Q)
  public void bindService_withExecutor_callsServiceConnectedOnExecutor() {
    Intent serviceIntent = new Intent().setPackage("dummy.package");
    TestServiceConnection serviceConnection = buildServiceConnection();
    int flags = 0;

    assertThat(context.bindService(serviceIntent, flags, executorService, serviceConnection))
        .isTrue();
    assertThat(serviceConnection.isConnected).isFalse();
    executorService.runAll();

    assertThat(shadowOf(context).getBoundServiceConnections()).hasSize(1);
    assertThat(serviceConnection.isConnected).isTrue();
  }

  @Test
  public void bindService_noSpecifiedExecutor_callsServiceConnectedOnHandler() {
    Intent serviceIntent = new Intent().setPackage("dummy.package");
    TestServiceConnection serviceConnection = buildServiceConnection();
    int flags = 0;

    assertThat(context.bindService(serviceIntent, serviceConnection, flags)).isTrue();
    assertThat(serviceConnection.isConnected).isFalse();
    ShadowLooper.idleMainLooper();

    assertThat(shadowOf(context).getBoundServiceConnections()).hasSize(1);
    assertThat(serviceConnection.isConnected).isTrue();
  }

  @Test
  public void bindServiceAsUser_withNullHandler_throws() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            context
                .getBaseContext()
                .bindServiceAsUser(
                    newBindServiceIntent(),
                    buildServiceConnection(),
                    0,
                    null,
                    Process.myUserHandle()));
  }

  @Test
  public void bindServiceAsUser_withHandler_callsServiceConnectedOnHandler() {
    HandlerThread handlerThread = new HandlerThread("bindServiceAsUser");
    handlerThread.start();
    Handler handler = new Handler(handlerThread.getLooper());
    IBinder binder = setUpBinderForBindService();
    TestServiceConnection serviceConnection = buildServiceConnection();

    // ContextWrapper does not forward this overload before O, so call ContextImpl directly.
    assertThat(
            context
                .getBaseContext()
                .bindServiceAsUser(
                    newBindServiceIntent(), serviceConnection, 0, handler, Process.myUserHandle()))
        .isTrue();
    shadowOf(handlerThread.getLooper()).idle();

    assertThat(serviceConnection.connectedThread).isSameInstanceAs(handlerThread);
    assertConnectedAndUnbind(serviceConnection, binder);
    handlerThread.quit();
  }

  @Test
  @Config(minSdk = Q)
  public void bindIsolatedService_callsServiceConnectedOnExecutor() {
    IBinder binder = setUpBinderForBindService();
    TestServiceConnection serviceConnection = buildServiceConnection();

    assertThat(
            context.bindIsolatedService(
                newBindServiceIntent(), 0, "instance", executorService, serviceConnection))
        .isTrue();
    assertThat(serviceConnection.isConnected).isFalse();
    executorService.runAll();

    assertConnectedAndUnbind(serviceConnection, binder);
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void bindService_withBindServiceFlags() {
    IBinder binder = setUpBinderForBindService();
    TestServiceConnection serviceConnection = buildServiceConnection();

    assertThat(
            context.bindService(
                newBindServiceIntent(), serviceConnection, Context.BindServiceFlags.of(0)))
        .isTrue();
    ShadowLooper.idleMainLooper();

    assertConnectedAndUnbind(serviceConnection, binder);
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void bindService_withBindServiceFlagsAndExecutor_callsServiceConnectedOnExecutor() {
    IBinder binder = setUpBinderForBindService();
    TestServiceConnection serviceConnection = buildServiceConnection();

    assertThat(
            context.bindService(
                newBindServiceIntent(),
                Context.BindServiceFlags.of(0),
                executorService,
                serviceConnection))
        .isTrue();
    assertThat(serviceConnection.isConnected).isFalse();
    executorService.runAll();

    assertConnectedAndUnbind(serviceConnection, binder);
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void bindIsolatedService_withBindServiceFlags_callsServiceConnectedOnExecutor() {
    IBinder binder = setUpBinderForBindService();
    TestServiceConnection serviceConnection = buildServiceConnection();

    // ContextWrapper does not forward this overload, so call ContextImpl directly.
    assertThat(
            context
                .getBaseContext()
                .bindIsolatedService(
                    newBindServiceIntent(),
                    Context.BindServiceFlags.of(0),
                    "instance",
                    executorService,
                    serviceConnection))
        .isTrue();
    assertThat(serviceConnection.isConnected).isFalse();
    executorService.runAll();

    assertConnectedAndUnbind(serviceConnection, binder);
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void bindServiceAsUser_withBindServiceFlags() {
    IBinder binder = setUpBinderForBindService();
    TestServiceConnection serviceConnection = buildServiceConnection();

    assertThat(
            context.bindServiceAsUser(
                newBindServiceIntent(),
                serviceConnection,
                Context.BindServiceFlags.of(0),
                Process.myUserHandle()))
        .isTrue();
    ShadowLooper.idleMainLooper();

    assertConnectedAndUnbind(serviceConnection, binder);
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void bindServiceAsUser_withBindServiceFlagsAndHandler_callsServiceConnectedOnHandler() {
    HandlerThread handlerThread = new HandlerThread("bindServiceAsUser");
    handlerThread.start();
    Handler handler = new Handler(handlerThread.getLooper());
    IBinder binder = setUpBinderForBindService();
    TestServiceConnection serviceConnection = buildServiceConnection();

    assertThat(
            context.bindServiceAsUser(
                newBindServiceIntent(),
                serviceConnection,
                Context.BindServiceFlags.of(0),
                handler,
                Process.myUserHandle()))
        .isTrue();
    shadowOf(handlerThread.getLooper()).idle();

    assertThat(serviceConnection.connectedThread).isSameInstanceAs(handlerThread);
    assertConnectedAndUnbind(serviceConnection, binder);
    handlerThread.quit();
  }

  @Test
  public void startService_shouldThrowOnImplicitIntent() {
    assertThrows(
        IllegalArgumentException.class, () -> context.startService(new Intent("dummy_action")));
  }

  @Test
  public void startServiceAsUser_shouldThrowOnImplicitIntent() {
    assertThrows(
        IllegalArgumentException.class,
        () -> context.startServiceAsUser(new Intent("dummy_action"), Process.myUserHandle()));
  }

  @Test
  public void stopService_shouldThrowOnImplicitIntent() {
    assertThrows(
        IllegalArgumentException.class, () -> context.stopService(new Intent("dummy_action")));
  }

  @Test
  public void sendBroadcastAsUser_sendBroadcast() {
    UserHandle userHandle = Process.myUserHandle();
    String action = "foo-action";
    Intent intent = new Intent(action);
    context.sendBroadcastAsUser(intent, userHandle);

    assertThat(shadowOf(context).getBroadcastIntents().get(0).getAction()).isEqualTo(action);
    assertThat(shadowOf(context).getBroadcastIntentsForUser(userHandle).get(0).getAction())
        .isEqualTo(action);
  }

  @Test
  @Config(minSdk = TIRAMISU)
  public void sendBroadcastAsUserWithBundle_sendBroadcast() {
    UserHandle userHandle = Process.myUserHandle();
    String action = "foo-action";
    Bundle options = new Bundle();
    Intent intent = new Intent(action);
    context.sendBroadcastAsUser(intent, userHandle, null, options);

    assertThat(shadowOf(context).getBroadcastIntents().get(0).getAction()).isEqualTo(action);
    assertThat(shadowOf(context).getBroadcastIntentsForUser(userHandle).get(0).getAction())
        .isEqualTo(action);
    assertThat(shadowOf(context).getBroadcastOptions(intent)).isEqualTo(options);
  }

  @Test
  @Config(minSdk = TIRAMISU)
  public void sendBroadcastWithBundle_sendBroadcast() {
    String action = "foo-action";
    Bundle options = new Bundle();
    Intent intent = new Intent(action);
    context.sendBroadcast(intent, null, options);

    assertThat(shadowOf(context).getBroadcastIntents().get(0).getAction()).isEqualTo(action);
    assertThat(shadowOf(context).getBroadcastOptions(intent)).isEqualTo(options);
  }

  @Test
  public void sendOrderedBroadcastAsUser_sendsBroadcast() {
    UserHandle userHandle = Process.myUserHandle();
    String action = "foo-action";
    Intent intent = new Intent(action);
    context.sendOrderedBroadcastAsUser(
        intent,
        userHandle,
        /* receiverPermission= */ null,
        /* resultReceiver= */ null,
        /* scheduler= */ null,
        /* initialCode= */ 0,
        /* initialData= */ null,
        /* initialExtras= */ null);

    assertThat(shadowOf(context).getBroadcastIntents().get(0).getAction()).isEqualTo(action);
    assertThat(shadowOf(context).getBroadcastIntentsForUser(userHandle).get(0).getAction())
        .isEqualTo(action);
  }

  @Test
  public void createPackageContext_absent() {
    assertThrows(
        NameNotFoundException.class, () -> context.createPackageContext("does.not.exist", 0));
  }

  @Test
  public void startActivityAsUser() {
    UserHandle targetUser = UserHandle.of(10);
    UserHandle otherUser = UserHandle.of(11);
    Intent intent = new Intent();
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    Bundle options = new Bundle();

    context.startActivityAsUser(intent, options, targetUser);

    assertThat(shadowOf(context).peekNextStartedActivityForUser(targetUser)).isEqualTo(intent);
    assertThat(shadowOf(context).peekNextStartedActivity()).isEqualTo(intent);
    assertThat(shadowOf(context).getNextStartedActivityForUser(otherUser)).isNull();
    assertThat(shadowOf(context).getNextStartedActivityForUser(targetUser)).isEqualTo(intent);
    assertThat(shadowOf(context).getNextStartedActivityForUser(targetUser)).isNull();
    assertThat(shadowOf(context).getNextStartedActivity()).isNull();
  }

  @Test
  public void startActivityAsUser_withoutNewTaskFlag_recordsTargetUser() {
    UserHandle targetUser = UserHandle.of(10);
    Intent intent = new Intent("com.example.ACTION");

    context.startActivityAsUser(intent, /* options= */ null, targetUser);

    assertThat(shadowOf(context).getNextStartedActivityForUser(targetUser)).isEqualTo(intent);
  }

  @Test
  @Config(minSdk = O)
  public void startActivityAsUser_signalsIntentMonitor() {
    List<Intent> signaledIntents = new ArrayList<>();
    IntentCallback callback = signaledIntents::add;
    IntentMonitorRegistry.getInstance().addIntentCallback(callback);
    try {
      Intent intent = new Intent("com.example.ACTION");

      context.startActivityAsUser(intent, /* options= */ null, UserHandle.of(10));

      assertThat(signaledIntents).hasSize(1);
      assertThat(signaledIntents.get(0).getAction()).isEqualTo("com.example.ACTION");
    } finally {
      IntentMonitorRegistry.getInstance().removeIntentCallback(callback);
    }
  }

  @Test
  public void startActivityAsUser_consumedViaGetNextStartedActivity_alsoConsumesForUser() {
    UserHandle targetUser = UserHandle.of(10);
    Intent intent = new Intent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

    context.startActivityAsUser(intent, /* options= */ null, targetUser);

    assertThat(shadowOf(context).getNextStartedActivity()).isEqualTo(intent);
    assertThat(shadowOf(context).getNextStartedActivityForUser(targetUser)).isNull();
  }

  @Test
  public void startActivity_recordsCallingContextUser() {
    Intent intent = new Intent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

    context.startActivity(intent);

    assertThat(shadowOf(context).getNextStartedActivityForUser(UserHandle.of(10))).isNull();
    assertThat(shadowOf(context).getNextStartedActivityForUser(Process.myUserHandle()))
        .isEqualTo(intent);
    assertThat(shadowOf(context).getNextStartedActivity()).isNull();
  }

  @Test
  public void clearNextStartedActivities_clearsPerUserActivities() {
    UserHandle targetUser = UserHandle.of(10);
    Intent intent = new Intent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

    context.startActivityAsUser(intent, /* options= */ null, targetUser);
    shadowOf(context).clearNextStartedActivities();

    assertThat(shadowOf(context).getNextStartedActivityForUser(targetUser)).isNull();
    assertThat(shadowOf(context).getNextStartedActivity()).isNull();
  }

  @Test
  public void getUserId_returns0() {
    assertThat(context.getUserId()).isEqualTo(0);
  }

  @Test
  public void getUserId_userIdHasBeenSet_returnsCorrectUserId() {
    int userId = 10;
    shadowContext.setUserId(userId);

    assertThat(context.getUserId()).isEqualTo(userId);
  }

  @Test
  public void checkUriPermission_deniedByDefaultForNonRootUid() {
    Uri uri = Uri.parse("content://com.example.provider/items/1");

    assertThat(
            context.checkUriPermission(
                uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
    assertThat(
            context.checkUriPermission(
                uri, /* pid= */ -1, /* uid= */ 12345, Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  public void checkUriPermission_grantedForRootUid() {
    Uri uri = Uri.parse("content://com.example.provider/items/1");

    assertThat(
            context.checkUriPermission(
                uri, /* pid= */ 0, Process.ROOT_UID, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
  }

  @Test
  public void grantUriPermission_readOnly_grantsReadToTargetPackageUidOnly() {
    Uri uri = Uri.parse("content://com.example.provider/items/1");
    installPackageWithUid("com.target.pkg", 12345);
    installPackageWithUid("com.other.pkg", 12346);

    context.grantUriPermission("com.target.pkg", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                uri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
    assertThat(
            context.checkUriPermission(
                uri,
                /* pid= */ -1,
                12345,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
                /* callerToken= */ new Binder()))
        .isEqualTo(PERMISSION_GRANTED);
    assertThat(
            context.checkUriPermission(
                uri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
    assertThat(
            context.checkUriPermission(
                uri,
                /* pid= */ -1,
                12345,
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
    assertThat(
            context.checkUriPermission(
                uri, /* pid= */ -1, 12346, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
    assertThat(
            context.checkUriPermission(
                uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  public void grantUriPermission_incrementalWriteGrant_combinesWithExistingReadGrant() {
    Uri uri = Uri.parse("content://com.example.provider/items/1");
    installPackageWithUid("com.target.pkg", 12345);
    context.grantUriPermission("com.target.pkg", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    context.grantUriPermission("com.target.pkg", uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                uri,
                /* pid= */ -1,
                12345,
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
  }

  @Test
  public void grantUriPermission_selfPackage_grantsToProcessMyUid() {
    Uri uri = Uri.parse("content://com.example.provider/items/1");

    context.grantUriPermission(
        context.getPackageName(), uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
    assertThat(context.checkCallingOrSelfUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
  }

  @Test
  public void grantUriPermission_nullTargetPackage_throwsIllegalArgumentException() {
    Uri contentUri = Uri.parse("content://com.example.provider/items/1");

    assertThrows(
        IllegalArgumentException.class,
        () ->
            context.grantUriPermission(
                /* toPackage= */ null, contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION));
  }

  @Test
  public void grantUriPermission_disallowedModeFlags_throwsIllegalArgumentException() {
    Uri contentUri = Uri.parse("content://com.example.provider/items/1");
    String packageName = context.getPackageName();

    assertThrows(
        IllegalArgumentException.class,
        () -> context.grantUriPermission(packageName, contentUri, Intent.FLAG_ACTIVITY_NEW_TASK));
  }

  @Test
  public void grantUriPermission_nonAccessModeFlags_doesNotGrant() {
    Uri contentUri = Uri.parse("content://com.example.provider/items/1");
    String packageName = context.getPackageName();

    context.grantUriPermission(packageName, /* uri= */ null, Intent.FLAG_GRANT_READ_URI_PERMISSION);
    context.grantUriPermission(packageName, contentUri, /* modeFlags= */ 0);
    context.grantUriPermission(
        packageName, contentUri, Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
    context.grantUriPermission(packageName, contentUri, Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                contentUri,
                Process.myPid(),
                Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  public void grantUriPermission_nonContentScheme_doesNotGrant() {
    Uri fileUri = Uri.parse("file:///sdcard/test.txt");

    context.grantUriPermission(
        context.getPackageName(), fileUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                fileUri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  public void grantUriPermission_uninstalledTargetPackage_doesNotGrant() {
    Uri contentUri = Uri.parse("content://com.example.provider/items/1");

    context.grantUriPermission(
        "com.uninstalled.pkg", contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                contentUri, /* pid= */ -1, 99999, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  public void grantUriPermission_prefixFlag_matchesSubpathsAndRevokes() {
    Uri prefixUri = Uri.parse("content://com.example.provider/dir");
    Uri childUri = Uri.parse("content://com.example.provider/dir/sub/file.txt");
    Uri siblingUri = Uri.parse("content://com.example.provider/dir2/file.txt");
    installPackageWithUid("com.target.pkg", 12345);

    context.grantUriPermission(
        "com.target.pkg",
        prefixUri,
        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                prefixUri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
    assertThat(
            context.checkUriPermission(
                childUri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
    assertThat(
            context.checkUriPermission(
                siblingUri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
    assertThat(
            context.checkUriPermission(
                prefixUri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);

    context.revokeUriPermission(prefixUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                prefixUri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
    assertThat(
            context.checkUriPermission(
                childUri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  public void checkUriPermission_multipleMatchingGrants_evaluatesEachGrant() {
    Uri prefixUri = Uri.parse("content://com.example.provider/dir");
    Uri childUri = Uri.parse("content://com.example.provider/dir/sub/file.txt");
    installPackageWithUid("com.target.pkg", 12345);

    // Grant exact WRITE first, then prefix READ; checking READ on childUri must not stop at the
    // first URI match, while checking READ | WRITE requires a single grant with both flags.
    context.grantUriPermission("com.target.pkg", childUri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
    context.grantUriPermission(
        "com.target.pkg",
        prefixUri,
        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                childUri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
    assertThat(
            context.checkUriPermission(
                childUri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
    assertThat(
            context.checkUriPermission(
                childUri,
                /* pid= */ -1,
                12345,
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  public void revokeUriPermission_partialFlags_revokesOnlySpecifiedFlag() {
    Uri childUri = Uri.parse("content://com.example.provider/dir/nested/1");
    installPackageWithUid("com.target.pkg", 12345);
    context.grantUriPermission(
        "com.target.pkg",
        childUri,
        Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);

    context.revokeUriPermission(childUri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                childUri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
    assertThat(
            context.checkUriPermission(
                childUri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  public void revokeUriPermission_parentPrefix_revokesChildGrant() {
    Uri parentUri = Uri.parse("content://com.example.provider/dir");
    Uri childUri = Uri.parse("content://com.example.provider/dir/nested/1");
    installPackageWithUid("com.target.pkg", 12345);
    context.grantUriPermission("com.target.pkg", childUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    context.revokeUriPermission(parentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                childUri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  public void grantUriPermission_afterRevoke_restoresPermission() {
    Uri uri = Uri.parse("content://com.example.provider/dir/nested/1");
    installPackageWithUid("com.target.pkg", 12345);
    context.grantUriPermission("com.target.pkg", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
    context.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    context.grantUriPermission("com.target.pkg", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                uri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
  }

  @Test
  public void grantUriPermission_withoutPersistableFlag_deniesPersistableCheck() {
    Uri uri = Uri.parse("content://com.example.provider/items/1");
    installPackageWithUid("com.target.pkg", 12345);

    context.grantUriPermission("com.target.pkg", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                uri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
    assertThat(
            context.checkUriPermission(
                uri,
                /* pid= */ -1,
                12345,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  public void grantUriPermission_withPersistableFlag_grantsAndRevokesPersistableCheck() {
    Uri uri = Uri.parse("content://com.example.provider/items/1");
    installPackageWithUid("com.target.pkg", 12345);

    context.grantUriPermission(
        "com.target.pkg",
        uri,
        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                uri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
    assertThat(
            context.checkUriPermission(
                uri,
                /* pid= */ -1,
                12345,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);

    context.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                uri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
    assertThat(
            context.checkUriPermission(
                uri,
                /* pid= */ -1,
                12345,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  @Config(minSdk = O)
  public void revokeUriPermission_withTargetPackage_revokesOnlyTargetPackage() {
    Uri uri = Uri.parse("content://com.example.provider/items/1");
    installPackageWithUid("com.pkg.one", 12345);
    installPackageWithUid("com.pkg.two", 12346);

    context.grantUriPermission("com.pkg.one", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
    context.grantUriPermission("com.pkg.two", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    context.revokeUriPermission("com.pkg.one", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                uri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
    assertThat(
            context.checkUriPermission(
                uri, /* pid= */ -1, 12346, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
  }

  @Test
  @Config(minSdk = S)
  public void checkUriPermissions_returnsResultsForEachUri() {
    Uri grantedUri = Uri.parse("content://com.example.provider/items/1");
    Uri deniedUri = Uri.parse("content://com.example.provider/items/2");
    installPackageWithUid("com.target.pkg", 12345);

    context.grantUriPermission("com.target.pkg", grantedUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    int[] results =
        context.checkUriPermissions(
            Arrays.asList(grantedUri, deniedUri),
            /* pid= */ -1,
            12345,
            Intent.FLAG_GRANT_READ_URI_PERMISSION);

    assertThat(results).asList().containsExactly(PERMISSION_GRANTED, PERMISSION_DENIED).inOrder();
  }

  @Test
  public void checkCallingUriPermission_andEnforceUriPermission() {
    Uri uri = Uri.parse("content://com.example.provider/items/1");
    installPackageWithUid("com.caller.pkg", 12345);

    assertThrows(
        SecurityException.class,
        () ->
            context.enforceUriPermission(
                uri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION, "denied"));

    context.grantUriPermission("com.caller.pkg", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
    context.enforceUriPermission(
        uri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION, "granted");

    // When calling PID == Process.myPid(), checkCallingUriPermission returns PERMISSION_DENIED.
    ShadowBinder.reset();
    assertThat(context.checkCallingUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);

    try {
      ShadowBinder.setCallingPid(Process.myPid() + 1);
      ShadowBinder.setCallingUid(12345);
      assertThat(context.checkCallingUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION))
          .isEqualTo(PERMISSION_GRANTED);
    } finally {
      ShadowBinder.reset();
    }
  }

  @Test
  public void uriPermission_stripsUserIdFromAuthority() {
    Uri uriWithUser = Uri.parse("content://0@com.example.provider/items/1");
    Uri uriWithoutUser = Uri.parse("content://com.example.provider/items/1");
    installPackageWithUid("com.target.pkg", 12345);

    context.grantUriPermission(
        "com.target.pkg", uriWithUser, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                uriWithoutUser, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
    assertThat(
            context.checkUriPermission(
                uriWithUser, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);

    context.revokeUriPermission(uriWithoutUser, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                uriWithUser, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  public void uriPermission_isolatesDifferentSourceUsers() {
    Uri user0Uri = Uri.parse("content://0@com.example.provider/items/1");
    Uri user10Uri = Uri.parse("content://10@com.example.provider/items/1");
    Uri uriWithoutUser = Uri.parse("content://com.example.provider/items/1");
    installPackageWithUid("com.target.pkg", 12345);

    context.grantUriPermission("com.target.pkg", user0Uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                user10Uri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);

    shadowContext.setUserId(10);
    assertThat(
            context.checkUriPermission(
                uriWithoutUser, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);

    context.revokeUriPermission(user10Uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
    shadowContext.setUserId(0);
    assertThat(
            context.checkUriPermission(
                user0Uri, /* pid= */ -1, 12345, Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
  }

  private void installPackageWithUid(String packageName, int uid) {
    PackageInfo packageInfo = new PackageInfo();
    packageInfo.packageName = packageName;
    ApplicationInfo applicationInfo = new ApplicationInfo();
    applicationInfo.packageName = packageName;
    applicationInfo.uid = uid;
    applicationInfo.flags = ApplicationInfo.FLAG_INSTALLED;
    packageInfo.applicationInfo = applicationInfo;
    shadowOf(context.getPackageManager()).installPackage(packageInfo);
  }

  private TestServiceConnection buildServiceConnection() {
    return new TestServiceConnection();
  }

  private static Intent newBindServiceIntent() {
    return new Intent().setComponent(new ComponentName("dummy.package", "dummy.Service"));
  }

  private IBinder setUpBinderForBindService() {
    IBinder binder = new Binder();
    shadowOf(context)
        .setComponentNameAndServiceForBindService(
            new ComponentName("dummy.package", "dummy.Service"), binder);
    return binder;
  }

  private void assertConnectedAndUnbind(TestServiceConnection serviceConnection, IBinder binder) {
    assertThat(serviceConnection.isConnected).isTrue();
    assertThat(serviceConnection.service).isSameInstanceAs(binder);
    assertThat(shadowOf(context).getBoundServiceConnections()).containsExactly(serviceConnection);

    context.unbindService(serviceConnection);
    ShadowLooper.idleMainLooper();

    assertThat(shadowOf(context).getBoundServiceConnections()).isEmpty();
    assertThat(shadowOf(context).getUnboundServiceConnections()).containsExactly(serviceConnection);
  }

  private static class TestServiceConnection implements ServiceConnection {
    boolean isConnected;
    IBinder service;
    Thread connectedThread;

    @Override
    public void onServiceConnected(ComponentName name, IBinder service) {
      isConnected = true;
      this.service = service;
      connectedThread = Thread.currentThread();
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
      isConnected = false;
    }
  }

  private static class TestCustomService {}
}
