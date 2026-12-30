package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;

import android.app.ActivityThread;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.os.Bundle;
import android.os.Process;
import android.os.UserHandle;
import java.util.List;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowActivity.IntentForResult;

@Implements(ContextWrapper.class)
public class ShadowContextWrapper {

  @RealObject private ContextWrapper realContextWrapper;

  /** Returns the broadcast intents sent during the tests (for all users). */
  public List<Intent> getBroadcastIntents() {
    return getShadowInstrumentation().getBroadcastIntents();
  }

  /** Returns the broadcast options when the intent was last sent. */
  public Bundle getBroadcastOptions(Intent intent) {
    return getShadowInstrumentation().getBroadcastOptions(intent);
  }

  /** Returns the broadcast intents sent to the given user. */
  public List<Intent> getBroadcastIntentsForUser(UserHandle userHandle) {
    return getShadowInstrumentation().getBroadcastIntentsForUser(userHandle);
  }

  /** Clears the broadcast intents sent during the tests (for all users). */
  public void clearBroadcastIntents() {
    getShadowInstrumentation().clearBroadcastIntents();
  }

  /**
   * Consumes the most recent {@code Intent} started by {@link
   * ContextWrapper#startActivity(android.content.Intent)} and returns it.
   *
   * @return the most recently started {@code Intent}
   */
  public Intent getNextStartedActivity() {
    return getShadowInstrumentation().getNextStartedActivity();
  }

  /**
   * Returns the most recent {@code Intent} started by {@link
   * ContextWrapper#startActivity(android.content.Intent)} without consuming it.
   *
   * @return the most recently started {@code Intent}
   */
  public Intent peekNextStartedActivity() {
    return getShadowInstrumentation().peekNextStartedActivity();
  }

  /**
   * Consumes the most recent {@code Intent} started in {@code userHandle} (either via {@code
   * startActivityAsUser} or via {@code startActivity} on a context for that user) and returns it.
   * Consuming an intent here also removes it from {@link #getNextStartedActivity()}.
   *
   * @return the most recently started {@code Intent} for {@code userHandle}, or {@code null}
   */
  public Intent getNextStartedActivityForUser(UserHandle userHandle) {
    return getShadowInstrumentation().getNextStartedActivityForUser(userHandle);
  }

  /**
   * Returns the most recent {@code Intent} started in {@code userHandle} without consuming it.
   *
   * @return the most recently started {@code Intent} for {@code userHandle}, or {@code null}
   */
  public Intent peekNextStartedActivityForUser(UserHandle userHandle) {
    return getShadowInstrumentation().peekNextStartedActivityForUser(userHandle);
  }

  /**
   * Returns all {@code Intent}s started by {@link ContextWrapper#startActivity(Intent)} without
   * consuming them.
   *
   * @return the list of {@code Intent}s in the order they were started
   */
  public List<Intent> getAllStartedActivities() {
    return getShadowInstrumentation().getAllStartedActivities();
  }

  /**
   * Clears all {@code Intent}s started by {@link
   * ContextWrapper#startActivity(android.content.Intent)}.
   */
  public void clearNextStartedActivities() {
    getShadowInstrumentation().clearNextStartedActivities();
  }

  /**
   * Consumes the most recent {@code IntentForResult} started by {@link
   * android.content.ContextWrapper#startActivity(android.content.Intent, android.os.Bundle)} and
   * returns it.
   *
   * @return the most recently started {@code IntentForResult}
   */
  public IntentForResult getNextStartedActivityForResult() {
    return getShadowInstrumentation().getNextStartedActivityForResult();
  }

  /**
   * Returns the most recent {@code IntentForResult} started by {@link
   * ContextWrapper#startActivity(android.content.Intent, android.os.Bundle)} without consuming it.
   *
   * @return the most recently started {@code IntentForResult}
   */
  public IntentForResult peekNextStartedActivityForResult() {
    return getShadowInstrumentation().peekNextStartedActivityForResult();
  }

  /**
   * Consumes the oldest {@code Intent} started by {@link
   * android.content.Context#startService(android.content.Intent)} and returns it.
   *
   * @return the oldest started {@code Intent}
   */
  public Intent getNextStartedService() {
    return getShadowInstrumentation().getNextStartedService();
  }

  /**
   * Returns the oldest {@code Intent} started by {@link
   * android.content.Context#startService(android.content.Intent)} without consuming it.
   *
   * @return the oldest started {@code Intent}
   */
  public Intent peekNextStartedService() {
    return getShadowInstrumentation().peekNextStartedService();
  }

  /**
   * Returns all {@code Intent} started by {@link Context#startService(Intent)} without consuming
   * them.
   *
   * @return the list of {@code Intent}
   */
  public List<Intent> getAllStartedServices() {
    return getShadowInstrumentation().getAllStartedServices();
  }

  /**
   * Clears all {@code Intent} started by {@link
   * android.content.Context#startService(android.content.Intent)}.
   */
  public void clearStartedServices() {
    getShadowInstrumentation().clearStartedServices();
  }

  /**
   * Consumes the {@code Intent} requested to stop a service by {@link
   * android.content.Context#stopService(android.content.Intent)} from the bottom of the stack of
   * stop requests.
   */
  public Intent getNextStoppedService() {
    return getShadowInstrumentation().getNextStoppedService();
  }

  /** Grant the given permissions for the current process and user. */
  public void grantPermissions(String... permissionNames) {
    int deviceId = Context.DEVICE_ID_DEFAULT;
    if (RuntimeEnvironment.getApiLevel() >= UPSIDE_DOWN_CAKE) {
      deviceId = realContextWrapper.getDeviceId();
    }
    getShadowInstrumentation()
        .grantPermissions(deviceId, Process.myPid(), Process.myUid(), permissionNames);
  }

  /** Grant the given permissions for the given process and user. */
  public void grantPermissions(int pid, int uid, String... permissions) {
    int deviceId = Context.DEVICE_ID_DEFAULT;
    if (RuntimeEnvironment.getApiLevel() >= UPSIDE_DOWN_CAKE) {
      deviceId = realContextWrapper.getDeviceId();
    }
    getShadowInstrumentation().grantPermissions(deviceId, pid, uid, permissions);
  }

  /** Grant the given permissions for the given device, current process, and current user. */
  public void grantPermissions(int deviceId, String... permissionNames) {
    getShadowInstrumentation()
        .grantPermissions(deviceId, Process.myPid(), Process.myUid(), permissionNames);
  }

  /**
   * Revoke the given permissions for the current process and user.
   *
   * <p>Has no effect if permissions were not previously granted.
   */
  public void denyPermissions(String... permissionNames) {
    int deviceId = Context.DEVICE_ID_DEFAULT;
    if (RuntimeEnvironment.getApiLevel() >= UPSIDE_DOWN_CAKE) {
      deviceId = realContextWrapper.getDeviceId();
    }
    getShadowInstrumentation()
        .denyPermissions(deviceId, Process.myPid(), Process.myUid(), permissionNames);
  }

  /** Revoke the given permissions for the given process and user. */
  public void denyPermissions(int pid, int uid, String... permissions) {
    int deviceId = Context.DEVICE_ID_DEFAULT;
    if (RuntimeEnvironment.getApiLevel() >= UPSIDE_DOWN_CAKE) {
      deviceId = realContextWrapper.getDeviceId();
    }
    getShadowInstrumentation().denyPermissions(deviceId, pid, uid, permissions);
  }

  /** Revoke the given permissions for the given device, current process, and current user. */
  public void denyPermissions(int deviceId, String... permissionNames) {
    getShadowInstrumentation()
        .denyPermissions(deviceId, Process.myPid(), Process.myUid(), permissionNames);
  }

  static ShadowInstrumentation getShadowInstrumentation() {
    ActivityThread activityThread = (ActivityThread) RuntimeEnvironment.getActivityThread();
    return Shadow.extract(activityThread.getInstrumentation());
  }

  /**
   * Makes {@link Context#getSystemService(String)} return {@code null} for the given system service
   * name, mimicking a device that doesn't have that system service.
   */
  public void removeSystemService(String name) {
    ((ShadowContextImpl) Shadow.extract(realContextWrapper.getBaseContext()))
        .removeSystemService(name);
  }
}
