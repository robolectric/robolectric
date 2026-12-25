package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.O;
import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.S;
import static android.os.Build.VERSION_CODES.TIRAMISU;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static org.robolectric.shadow.api.Shadow.directlyOn;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.annotation.RequiresPermission;
import android.app.Activity;
import android.app.ActivityThread;
import android.app.Instrumentation;
import android.app.LoadedApk;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.IContentProvider;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.IntentSender;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteCantOpenDatabaseException;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteDatabase.CursorFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.FileUtils;
import android.os.Handler;
import android.os.IBinder;
import android.os.UserHandle;
import android.os.UserManager;
import com.google.common.base.Strings;
import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.annotation.Resetter;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowInstrumentation.InstrumentationReflector;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.Static;

@Implements(className = ShadowContextImpl.CLASS_NAME)
@SuppressWarnings("NewApi")
public class ShadowContextImpl {

  public static final String CLASS_NAME = "android.app.ContextImpl";

  private static final String LOCKED_STORAGE_MESSAGE =
      "Credential protected storage is unavailable while the user is locked: ";

  @RealObject private Context realContextImpl;

  private final Map<String, Object> systemServices = new HashMap<>();
  private final Set<String> removedSystemServices = new HashSet<>();
  private final Object contentResolverLock = new Object();

  @GuardedBy("contentResolverLock")
  private ContentResolver contentResolver;

  private Integer userId;

  /**
   * Returns the handle to a system-level service by name. If the service is not available in
   * Robolectric, or it is set to unavailable in {@link
   * ShadowServiceManager#setServiceAvailability}, {@code null} will be returned.
   */
  @Implementation
  @Nullable
  protected Object getSystemService(String name) {
    if (removedSystemServices.contains(name)) {
      return null;
    }
    if (!systemServices.containsKey(name)) {
      return reflector(ContextImplReflector.class, realContextImpl).getSystemService(name);
    }
    return systemServices.get(name);
  }

  public void setSystemService(String key, Object service) {
    systemServices.put(key, service);
  }

  /**
   * Makes {@link #getSystemService(String)} return {@code null} for the given system service name,
   * mimicking a device that doesn't have that system service.
   */
  public void removeSystemService(String name) {
    removedSystemServices.add(name);
  }

  @Implementation
  protected void startIntentSender(
      IntentSender intent,
      Intent fillInIntent,
      int flagsMask,
      int flagsValues,
      int extraFlags,
      Bundle options)
      throws IntentSender.SendIntentException {
    intent.sendIntent(realContextImpl, 0, fillInIntent, null, null, null);
  }

  @Implementation
  protected ClassLoader getClassLoader() {
    return this.getClass().getClassLoader();
  }

  @Implementation
  protected int checkCallingPermission(String permission) {
    return checkPermission(permission, android.os.Process.myPid(), android.os.Process.myUid());
  }

  @Implementation
  protected int checkCallingOrSelfPermission(String permission) {
    return checkCallingPermission(permission);
  }

  @Implementation
  protected ContentResolver getContentResolver() {
    synchronized (contentResolverLock) {
      if (contentResolver == null) {
        contentResolver =
            new ContentResolver(realContextImpl) {
              @Override
              protected IContentProvider acquireProvider(Context c, String name) {
                return null;
              }

              @Override
              public boolean releaseProvider(IContentProvider icp) {
                return false;
              }

              @Override
              protected IContentProvider acquireUnstableProvider(Context c, String name) {
                return null;
              }

              @Override
              public boolean releaseUnstableProvider(IContentProvider icp) {
                return false;
              }

              @Override
              public void unstableProviderDied(IContentProvider icp) {}
            };
      }
      return contentResolver;
    }
  }

  @Implementation
  protected void sendBroadcast(Intent intent) {
    getShadowInstrumentation()
        .sendBroadcastWithPermission(
            intent, /* userHandle= */ null, /* receiverPermission= */ null, realContextImpl);
  }

  @Implementation
  protected void sendBroadcast(Intent intent, String receiverPermission) {
    getShadowInstrumentation()
        .sendBroadcastWithPermission(
            intent, /* userHandle= */ null, receiverPermission, realContextImpl);
  }

  @Implementation(minSdk = TIRAMISU)
  protected void sendBroadcast(Intent intent, String receiverPermission, Bundle options) {
    getShadowInstrumentation()
        .sendBroadcastWithPermission(
            intent, receiverPermission, realContextImpl, options, /* resultCode= */ 0);
  }

  @Implementation
  @RequiresPermission(android.Manifest.permission.INTERACT_ACROSS_USERS)
  protected void sendBroadcastAsUser(@RequiresPermission Intent intent, UserHandle user) {
    getShadowInstrumentation()
        .sendBroadcastWithPermission(intent, user, /* receiverPermission= */ null, realContextImpl);
  }

  @Implementation
  @RequiresPermission(android.Manifest.permission.INTERACT_ACROSS_USERS)
  protected void sendBroadcastAsUser(
      @RequiresPermission Intent intent, UserHandle user, @Nullable String receiverPermission) {
    getShadowInstrumentation()
        .sendBroadcastWithPermission(intent, user, receiverPermission, realContextImpl);
  }

  @Implementation(minSdk = TIRAMISU)
  @RequiresPermission(android.Manifest.permission.INTERACT_ACROSS_USERS)
  protected void sendBroadcastAsUser(
      @RequiresPermission Intent intent,
      UserHandle user,
      @Nullable String receiverPermission,
      @Nullable Bundle options) {
    getShadowInstrumentation()
        .sendBroadcastWithPermission(
            intent, user, receiverPermission, realContextImpl, options, /* resultCode= */ 0);
  }

  @Implementation
  protected void sendOrderedBroadcast(Intent intent, String receiverPermission) {
    getShadowInstrumentation()
        .sendOrderedBroadcastWithPermission(intent, receiverPermission, realContextImpl);
  }

  @Implementation
  protected void sendOrderedBroadcast(
      Intent intent,
      String receiverPermission,
      BroadcastReceiver resultReceiver,
      Handler scheduler,
      int initialCode,
      String initialData,
      Bundle initialExtras) {
    getShadowInstrumentation()
        .sendOrderedBroadcastAsUser(
            intent,
            /* userHandle= */ null,
            receiverPermission,
            resultReceiver,
            scheduler,
            initialCode,
            initialData,
            initialExtras,
            realContextImpl);
  }

  /**
   * Allows the test to query for the broadcasts for specific users, for everything else behaves as
   * {@link #sendOrderedBroadcastAsUser}.
   */
  @Implementation
  protected void sendOrderedBroadcastAsUser(
      Intent intent,
      UserHandle userHandle,
      String receiverPermission,
      BroadcastReceiver resultReceiver,
      Handler scheduler,
      int initialCode,
      String initialData,
      Bundle initialExtras) {
    getShadowInstrumentation()
        .sendOrderedBroadcastAsUser(
            intent,
            userHandle,
            receiverPermission,
            resultReceiver,
            scheduler,
            initialCode,
            initialData,
            initialExtras,
            realContextImpl);
  }

  /** Behaves as {@link #sendOrderedBroadcastAsUser}. Currently ignores appOp and options. */
  @Implementation
  protected void sendOrderedBroadcastAsUser(
      Intent intent,
      UserHandle userHandle,
      String receiverPermission,
      int appOp,
      Bundle options,
      BroadcastReceiver resultReceiver,
      Handler scheduler,
      int initialCode,
      String initialData,
      Bundle initialExtras) {
    sendOrderedBroadcastAsUser(
        intent,
        userHandle,
        receiverPermission,
        resultReceiver,
        scheduler,
        initialCode,
        initialData,
        initialExtras);
  }

  @Implementation
  protected void sendStickyBroadcast(Intent intent) {
    getShadowInstrumentation().sendStickyBroadcast(intent, realContextImpl);
  }

  @Implementation
  protected int checkPermission(String permission, int pid, int uid) {
    int deviceId = Context.DEVICE_ID_DEFAULT;
    if (RuntimeEnvironment.getApiLevel() >= UPSIDE_DOWN_CAKE) {
      deviceId = realContextImpl.getDeviceId();
    }
    return getShadowInstrumentation().checkPermission(permission, pid, uid, deviceId);
  }

  @Implementation
  protected void grantUriPermission(String toPackage, Uri uri, int modeFlags) {
    getShadowInstrumentation().grantUriPermission(realContextImpl, toPackage, uri, modeFlags);
  }

  @Implementation
  protected void revokeUriPermission(Uri uri, int modeFlags) {
    getShadowInstrumentation()
        .revokeUriPermission(realContextImpl, /* toPackage= */ null, uri, modeFlags);
  }

  @Implementation(minSdk = O)
  protected void revokeUriPermission(String toPackage, Uri uri, int modeFlags) {
    getShadowInstrumentation().revokeUriPermission(realContextImpl, toPackage, uri, modeFlags);
  }

  @Implementation
  protected int checkUriPermission(Uri uri, int pid, int uid, int modeFlags) {
    return getShadowInstrumentation().checkUriPermission(realContextImpl, uri, pid, uid, modeFlags);
  }

  @Implementation
  protected int checkUriPermission(Uri uri, int pid, int uid, int modeFlags, IBinder callerToken) {
    return checkUriPermission(uri, pid, uid, modeFlags);
  }

  @Implementation(minSdk = S)
  protected int[] checkUriPermissions(List<Uri> uris, int pid, int uid, int modeFlags) {
    return getShadowInstrumentation()
        .checkUriPermissions(realContextImpl, uris, pid, uid, modeFlags);
  }

  @Implementation
  protected Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter) {
    return getShadowInstrumentation().registerReceiver(receiver, filter, 0, realContextImpl);
  }

  @Implementation(minSdk = O)
  protected Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter, int flags) {
    return getShadowInstrumentation().registerReceiver(receiver, filter, flags, realContextImpl);
  }

  @Implementation
  protected Intent registerReceiver(
      BroadcastReceiver receiver,
      IntentFilter filter,
      String broadcastPermission,
      Handler scheduler) {
    return getShadowInstrumentation()
        .registerReceiver(receiver, filter, broadcastPermission, scheduler, 0, realContextImpl);
  }

  @Implementation(minSdk = O)
  protected Intent registerReceiver(
      BroadcastReceiver receiver,
      IntentFilter filter,
      String broadcastPermission,
      Handler scheduler,
      int flags) {
    return getShadowInstrumentation()
        .registerReceiver(receiver, filter, broadcastPermission, scheduler, flags, realContextImpl);
  }

  @Implementation
  protected Intent registerReceiverAsUser(
      BroadcastReceiver receiver,
      UserHandle user,
      IntentFilter filter,
      String broadcastPermission,
      Handler scheduler) {
    return getShadowInstrumentation()
        .registerReceiverWithContext(
            receiver, filter, broadcastPermission, scheduler, 0, realContextImpl);
  }

  @Implementation
  protected void unregisterReceiver(BroadcastReceiver broadcastReceiver) {
    getShadowInstrumentation().unregisterReceiver(broadcastReceiver);
  }

  @Implementation
  protected ComponentName startService(Intent service) {
    validateServiceIntent(service);
    return getShadowInstrumentation().startService(service);
  }

  @Implementation
  protected ComponentName startServiceAsUser(Intent service, UserHandle user) {
    validateServiceIntent(service);
    return getShadowInstrumentation().startService(service);
  }

  @Implementation(minSdk = O)
  protected ComponentName startForegroundService(Intent service) {
    return startService(service);
  }

  @Implementation
  protected boolean stopService(Intent name) {
    validateServiceIntent(name);
    return getShadowInstrumentation().stopService(name);
  }

  // All of ContextImpl's public bindService, bindIsolatedService and bindServiceAsUser overloads
  // call the private bindServiceCommon, so it is the only bind method that needs a shadow. Its
  // signature changed in Q (instance names and executors) and U (long flags).
  @Implementation(maxSdk = P)
  protected boolean bindServiceCommon(
      Intent service, ServiceConnection conn, int flags, Handler handler, UserHandle user) {
    return bindService(service, conn, flags, handler, null);
  }

  @Implementation(minSdk = Q, maxSdk = TIRAMISU)
  protected boolean bindServiceCommon(
      Intent service,
      ServiceConnection conn,
      int flags,
      String instanceName,
      Handler handler,
      Executor executor,
      UserHandle user) {
    return bindService(service, conn, flags, handler, executor);
  }

  @Implementation(minSdk = UPSIDE_DOWN_CAKE)
  protected boolean bindServiceCommon(
      Intent service,
      ServiceConnection conn,
      long flags,
      String instanceName,
      Handler handler,
      Executor executor,
      UserHandle user) {
    return bindService(service, conn, (int) flags, handler, executor);
  }

  // The relevant portions of bindServiceCommon, binding through ShadowInstrumentation instead of
  // ActivityManager. The UserHandle is ignored.
  private boolean bindService(
      Intent service,
      ServiceConnection conn,
      int flags,
      @Nullable Handler handler,
      @Nullable Executor executor) {
    if (conn == null) {
      throw new IllegalArgumentException("connection is null");
    }
    if (handler != null && executor != null) {
      throw new IllegalArgumentException("Handler and Executor both supplied");
    }
    validateServiceIntent(service);
    if (executor != null) {
      return getShadowInstrumentation().bindService(service, flags, executor, conn);
    }
    if (handler != null) {
      return getShadowInstrumentation().bindService(service, flags, handler::post, conn);
    }
    return getShadowInstrumentation().bindService(service, conn, flags);
  }

  @Implementation
  protected void unbindService(final ServiceConnection serviceConnection) {
    getShadowInstrumentation().unbindService(serviceConnection);
  }

  // This is a private method in ContextImpl so we copy the relevant portions of it here.
  @Implementation
  protected void validateServiceIntent(Intent service) {
    if (service.getComponent() == null && service.getPackage() == null) {
      throw new IllegalArgumentException("Service Intent must be explicit: " + service);
    }
  }

  /**
   * Dispatches to {@link Instrumentation#execStartActivity} with {@code user} so started activities
   * can be inspected via {@link ShadowContextWrapper#getNextStartedActivity()} and {@link
   * ShadowContextWrapper#getNextStartedActivityForUser(UserHandle)}.
   */
  @Implementation
  protected void startActivityAsUser(Intent intent, Bundle options, UserHandle user) {
    // TODO: Remove this once {@link com.android.server.wm.ActivityTaskManagerService} is
    // properly shadowed.
    ActivityThread activityThread = (ActivityThread) RuntimeEnvironment.getActivityThread();
    Instrumentation instrumentation = activityThread.getInstrumentation();
    Context outerContext = reflector(ContextImplReflector.class, realContextImpl).getOuterContext();
    if (RuntimeEnvironment.getApiLevel() >= O) {
      reflector(InstrumentationReflector.class, instrumentation)
          .execStartActivity(
              outerContext,
              activityThread.getApplicationThread(),
              /* token= */ null,
              /* target= */ (String) null,
              intent,
              /* requestCode= */ -1,
              options,
              user);
    } else {
      reflector(InstrumentationReflector.class, instrumentation)
          .execStartActivity(
              outerContext,
              activityThread.getApplicationThread(),
              /* token= */ null,
              /* target= */ (Activity) null,
              intent,
              /* requestCode= */ -1,
              options,
              user);
    }
  }

  /**
   * Fails with {@link FileNotFoundException} when writing to credential protected storage while the
   * user is locked, see {@link ShadowUserManager#setUserUnlocked(boolean)}.
   */
  @Implementation
  protected FileOutputStream openFileOutput(String name, int mode) throws FileNotFoundException {
    if (isCredentialStorageLocked()) {
      throw new FileNotFoundException(LOCKED_STORAGE_MESSAGE + name);
    }
    return reflector(ContextImplReflector.class, realContextImpl).openFileOutput(name, mode);
  }

  /**
   * Fails with {@link SQLiteCantOpenDatabaseException} when opening a database in credential
   * protected storage while the user is locked, see {@link
   * ShadowUserManager#setUserUnlocked(boolean)}.
   */
  @Implementation
  protected SQLiteDatabase openOrCreateDatabase(
      String name, int mode, CursorFactory factory, DatabaseErrorHandler errorHandler) {
    if (isCredentialStorageLocked()) {
      throw new SQLiteCantOpenDatabaseException(LOCKED_STORAGE_MESSAGE + name);
    }
    return reflector(ContextImplReflector.class, realContextImpl)
        .openOrCreateDatabase(name, mode, factory, errorHandler);
  }

  private boolean isCredentialStorageLocked() {
    return !realContextImpl.isDeviceProtectedStorage()
        && !realContextImpl.getSystemService(UserManager.class).isUserUnlocked();
  }

  /** Set the user id returned by {@link #getUserId()}. */
  public void setUserId(int userId) {
    this.userId = userId;
  }

  @Implementation
  protected int getUserId() {
    if (userId != null) {
      return userId;
    } else {
      return directlyOn(realContextImpl, ShadowContextImpl.CLASS_NAME, "getUserId");
    }
  }

  @Implementation
  protected File getExternalFilesDir(String type) {
    File externalDir = Environment.getExternalStoragePublicDirectory(/* type= */ null);
    if (externalDir == null) {
      return null;
    }

    File externalFilesDir =
        new File(externalDir, "Android/data/" + realContextImpl.getPackageName());
    if (type != null) {
      externalFilesDir = new File(externalFilesDir, type);
    }
    externalFilesDir.mkdirs();
    return externalFilesDir;
  }

  @Implementation
  protected File[] getExternalFilesDirs(String type) {
    return new File[] {getExternalFilesDir(type)};
  }

  @Resetter
  public static void reset() {
    Class<?> contextImplClass =
        ReflectionHelpers.loadClass(
            ShadowContextImpl.class.getClassLoader(), "android.app.ContextImpl");
    ReflectionHelpers.setStaticField(contextImplClass, "sSharedPrefsCache", null);
  }

  private ShadowInstrumentation getShadowInstrumentation() {
    ActivityThread activityThread = (ActivityThread) RuntimeEnvironment.getActivityThread();
    return Shadow.extract(activityThread.getInstrumentation());
  }

  @Implementation
  public File getDatabasePath(String name) {
    File databaseFile;
    // Windows is an abomination.
    if (File.separatorChar == '\\' && Paths.get(name).isAbsolute()) {
      String dirPath = name.substring(0, name.lastIndexOf(File.separatorChar));
      File dir = new File(dirPath);
      name = name.substring(name.lastIndexOf(File.separatorChar));
      databaseFile = new File(dir, name);
      if (!dir.isDirectory() && dir.mkdir()) {
        FileUtils.setPermissions(dir.getPath(), 505, -1, -1);
      }
    } else {
      databaseFile = reflector(ContextImplReflector.class, realContextImpl).getDatabasePath(name);
    }

    File parent = databaseFile.getParentFile();
    if (parent != null && !parent.isDirectory()) {
      parent.mkdirs();
    }
    return databaseFile;
  }

  @Implementation
  protected SharedPreferences getSharedPreferences(String name, int mode) {
    // Like AOSP, only credential protected contexts of apps targeting O or later fail.
    if (realContextImpl.isCredentialProtectedStorage()
        && realContextImpl.getApplicationInfo().targetSdkVersion >= O
        && isCredentialStorageLocked()) {
      throw new IllegalStateException(LOCKED_STORAGE_MESSAGE + name);
    }
    // Windows does not allow colons in file names, which may be used in shared preference
    // names. URL-encode any colons in Windows.
    if (!Strings.isNullOrEmpty(name) && File.separatorChar == '\\') {
      name = name.replace(":", "%3A");
    }
    return reflector(ContextImplReflector.class, realContextImpl).getSharedPreferences(name, mode);
  }

  /** Reflector interface for {@link android.app.ContextImpl}'s internals. */
  @ForType(className = CLASS_NAME)
  public interface ContextImplReflector {
    @Static
    Context createSystemContext(ActivityThread activityThread);

    @Static
    Context createAppContext(ActivityThread activityThread, LoadedApk loadedApk);

    @Static
    Context createActivityContext(
        ActivityThread mainThread,
        LoadedApk packageInfo,
        ActivityInfo activityInfo,
        IBinder activityToken,
        int displayId,
        Configuration overrideConfiguration);

    void setOuterContext(Context context);

    Context getOuterContext();

    @Direct
    Object getSystemService(String name);

    void startActivity(Intent intent, Bundle options);

    @Direct
    File getDatabasePath(String name);

    @Direct
    SharedPreferences getSharedPreferences(String name, int mode);

    @Direct
    SQLiteDatabase openOrCreateDatabase(
        String name, int mode, CursorFactory factory, DatabaseErrorHandler errorHandler);

    @Direct
    FileOutputStream openFileOutput(String name, int mode) throws FileNotFoundException;

    @Accessor("mClassLoader")
    void setClassLoader(ClassLoader classLoader);
  }
}
