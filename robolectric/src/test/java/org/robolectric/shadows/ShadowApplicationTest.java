package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.O;
import static com.google.common.truth.Truth.assertThat;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.annotation.LooperMode.Mode.LEGACY;
import static org.robolectric.shadows.ShadowLooper.shadowMainLooper;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Application;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.RestrictionsManager;
import android.content.ServiceConnection;
import android.hardware.SystemSensorManager;
import android.hardware.fingerprint.FingerprintManager;
import android.media.session.MediaSessionManager;
import android.net.nsd.NsdManager;
import android.os.BatteryManager;
import android.os.Binder;
import android.os.Build.VERSION_CODES;
import android.os.IBinder;
import android.os.UserManager;
import android.os.Vibrator;
import android.print.PrintManager;
import android.telephony.SubscriptionManager;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.CaptioningManager;
import android.view.autofill.AutofillManager;
import android.view.textclassifier.TextClassificationManager;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.junit.rules.SetSystemPropertyRule;
import org.robolectric.shadows.testing.TestActivity;
import org.robolectric.util.Scheduler;

@RunWith(AndroidJUnit4.class)
public class ShadowApplicationTest {

  @Rule public SetSystemPropertyRule setSystemPropertyRule = new SetSystemPropertyRule();

  private Application context;

  @Before
  public void setUp() {
    context = ApplicationProvider.getApplicationContext();
  }

  @Test
  public void shouldBeAContext() {
    assertThat(Robolectric.setupActivity(Activity.class).getApplication())
        .isSameInstanceAs(ApplicationProvider.getApplicationContext());
    assertThat(Robolectric.setupActivity(Activity.class).getApplication().getApplicationContext())
        .isSameInstanceAs(ApplicationProvider.getApplicationContext());
  }

  @Test
  public void shouldProvideServices() {
    assertThat(context.getSystemService(Context.ACTIVITY_SERVICE))
        .isInstanceOf(android.app.ActivityManager.class);
    assertThat(context.getSystemService(Context.POWER_SERVICE))
        .isInstanceOf(android.os.PowerManager.class);
    assertThat(context.getSystemService(Context.ALARM_SERVICE))
        .isInstanceOf(android.app.AlarmManager.class);
    assertThat(context.getSystemService(Context.NOTIFICATION_SERVICE))
        .isInstanceOf(android.app.NotificationManager.class);
    assertThat(context.getSystemService(Context.KEYGUARD_SERVICE))
        .isInstanceOf(android.app.KeyguardManager.class);
    assertThat(context.getSystemService(Context.LOCATION_SERVICE))
        .isInstanceOf(android.location.LocationManager.class);
    assertThat(context.getSystemService(Context.SEARCH_SERVICE))
        .isInstanceOf(android.app.SearchManager.class);
    assertThat(context.getSystemService(Context.SENSOR_SERVICE))
        .isInstanceOf(SystemSensorManager.class);
    assertThat(context.getSystemService(Context.STORAGE_SERVICE))
        .isInstanceOf(android.os.storage.StorageManager.class);
    assertThat(context.getSystemService(Context.VIBRATOR_SERVICE)).isInstanceOf(Vibrator.class);
    assertThat(context.getSystemService(Context.CONNECTIVITY_SERVICE))
        .isInstanceOf(android.net.ConnectivityManager.class);
    assertThat(context.getSystemService(Context.WIFI_SERVICE))
        .isInstanceOf(android.net.wifi.WifiManager.class);
    assertThat(context.getSystemService(Context.AUDIO_SERVICE))
        .isInstanceOf(android.media.AudioManager.class);
    assertThat(context.getSystemService(Context.TELEPHONY_SERVICE))
        .isInstanceOf(android.telephony.TelephonyManager.class);
    assertThat(context.getSystemService(Context.INPUT_METHOD_SERVICE))
        .isInstanceOf(android.view.inputmethod.InputMethodManager.class);
    assertThat(context.getSystemService(Context.UI_MODE_SERVICE))
        .isInstanceOf(android.app.UiModeManager.class);
    assertThat(context.getSystemService(Context.DOWNLOAD_SERVICE))
        .isInstanceOf(android.app.DownloadManager.class);
    assertThat(context.getSystemService(Context.DEVICE_POLICY_SERVICE))
        .isInstanceOf(android.app.admin.DevicePolicyManager.class);
    assertThat(context.getSystemService(Context.DROPBOX_SERVICE))
        .isInstanceOf(android.os.DropBoxManager.class);
    assertThat(context.getSystemService(Context.MEDIA_ROUTER_SERVICE))
        .isInstanceOf(android.media.MediaRouter.class);
    assertThat(context.getSystemService(Context.ACCESSIBILITY_SERVICE))
        .isInstanceOf(AccessibilityManager.class);
    assertThat(context.getSystemService(Context.NSD_SERVICE)).isInstanceOf(NsdManager.class);
  }

  @Test
  public void shouldProvideServicesAvailableInAllSdKs() {
    assertThat(context.getSystemService(Context.DISPLAY_SERVICE))
        .isInstanceOf(android.hardware.display.DisplayManager.class);
    assertThat(context.getSystemService(Context.USER_SERVICE)).isInstanceOf(UserManager.class);
    assertThat(context.getSystemService(Context.MEDIA_SESSION_SERVICE))
        .isInstanceOf(MediaSessionManager.class);
    assertThat(context.getSystemService(Context.BATTERY_SERVICE))
        .isInstanceOf(BatteryManager.class);
    assertThat(context.getSystemService(Context.RESTRICTIONS_SERVICE))
        .isInstanceOf(RestrictionsManager.class);
    assertThat(context.getSystemService(Context.PRINT_SERVICE)).isInstanceOf(PrintManager.class);
    assertThat(context.getSystemService(Context.CAPTIONING_SERVICE))
        .isInstanceOf(CaptioningManager.class);
  }

  @Test
  public void shouldProvideServicesIntroducedInLollipopMr1() {
    assertThat(context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE))
        .isInstanceOf(SubscriptionManager.class);
  }

  @Test
  @Config(maxSdk = BAKLAVA)
  public void shouldProvideServicesIntroducedMarshmallow() {
    assertThat(context.getSystemService(Context.FINGERPRINT_SERVICE))
        .isInstanceOf(FingerprintManager.class);
  }

  @Test
  @Config(minSdk = O)
  public void shouldProvideServicesIntroducedOreo() {
    // Context.AUTOFILL_MANAGER_SERVICE is marked @hide and this is the documented way to obtain
    // this service.
    AutofillManager autofillManager = context.getSystemService(AutofillManager.class);
    assertThat(autofillManager).isNotNull();

    assertThat(context.getSystemService(Context.TEXT_CLASSIFICATION_SERVICE))
        .isInstanceOf(TextClassificationManager.class);
  }

  @Test
  public void shouldProvideLayoutInflater() {
    Object systemService = context.getSystemService(Context.LAYOUT_INFLATER_SERVICE);
    assertThat(systemService).isInstanceOf(LayoutInflater.class);
  }

  @Test
  public void shouldCorrectlyInstantiatedAccessibilityService() {
    AccessibilityManager accessibilityManager =
        (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);

    AccessibilityManager.TouchExplorationStateChangeListener listener = enabled -> {};
    assertThat(accessibilityManager.addTouchExplorationStateChangeListener(listener)).isTrue();
    assertThat(accessibilityManager.removeTouchExplorationStateChangeListener(listener)).isTrue();
  }

  @Test
  public void bindServiceShouldThrowIfSetToThrow() {
    TestService service = new TestService();
    ComponentName expectedComponentName = new ComponentName("", "");
    Binder expectedBinder = new Binder();
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindService(expectedComponentName, expectedBinder);
    SecurityException expectedException = new SecurityException("expected");
    Shadows.shadowOf(context).setThrowInBindService(expectedException);

    try {
      context.bindService(new Intent("").setPackage("package"), service, Context.BIND_AUTO_CREATE);
      fail("bindService should throw SecurityException!");
    } catch (SecurityException thrownException) {
      assertThat(thrownException).isEqualTo(expectedException);
    }
  }

  @Test
  public void
      setBindServiceCallsOnServiceConnectedDirectly_setToTrue_onServiceConnectedCalledDuringCall() {
    TestService service = new TestService();
    ComponentName expectedComponentName = new ComponentName("", "");
    Binder expectedBinder = new Binder();
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindService(expectedComponentName, expectedBinder);
    Shadows.shadowOf(context).setBindServiceCallsOnServiceConnectedDirectly(true);

    context.bindService(new Intent("").setPackage("package"), service, Context.BIND_AUTO_CREATE);

    assertThat(service.service).isNotNull();
  }

  @Test
  public void
      setBindServiceCallsOnServiceConnectedDirectly_setToTrue_locksUntilBound_onServiceConnectedCalledDuringCall()
          throws InterruptedException {
    final CountDownLatch latch = new CountDownLatch(1);
    TestService service =
        new TestService() {
          @Override
          public void onServiceConnected(ComponentName name, IBinder service) {
            super.onServiceConnected(name, service);
            latch.countDown();
          }
        };
    ComponentName expectedComponentName = new ComponentName("", "");
    Binder expectedBinder = new Binder();
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindService(expectedComponentName, expectedBinder);
    Shadows.shadowOf(context).setBindServiceCallsOnServiceConnectedDirectly(true);

    context.bindService(new Intent("").setPackage("package"), service, Context.BIND_AUTO_CREATE);

    // Lock waiting for onService connected to finish
    assertThat(latch.await(1000, MILLISECONDS)).isTrue();
    assertThat(service.service).isNotNull();
  }

  @Test
  public void
      setBindServiceCallsOnServiceConnectedDirectly_setToFalse_onServiceConnectedNotCalledDuringCall() {
    TestService service = new TestService();
    ComponentName expectedComponentName = new ComponentName("", "");
    Binder expectedBinder = new Binder();
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindService(expectedComponentName, expectedBinder);
    Shadows.shadowOf(context).setBindServiceCallsOnServiceConnectedDirectly(false);

    context.bindService(new Intent("").setPackage("package"), service, Context.BIND_AUTO_CREATE);

    assertThat(service.service).isNull();
  }

  @Test
  public void
      setBindServiceCallsOnServiceConnectedDirectly_setToFalse_locksUntilBound_onServiceConnectedCalledDuringCall()
          throws InterruptedException {
    final CountDownLatch latch = new CountDownLatch(1);
    TestService service =
        new TestService() {
          @Override
          public void onServiceConnected(ComponentName name, IBinder service) {
            super.onServiceConnected(name, service);
            latch.countDown();
          }
        };
    ComponentName expectedComponentName = new ComponentName("", "");
    Binder expectedBinder = new Binder();
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindService(expectedComponentName, expectedBinder);
    Shadows.shadowOf(context).setBindServiceCallsOnServiceConnectedDirectly(false);

    context.bindService(new Intent("").setPackage("package"), service, Context.BIND_AUTO_CREATE);

    // Lock waiting for onService connected to finish
    assertThat(latch.await(1000, MILLISECONDS)).isFalse();
    assertThat(service.service).isNull();

    // After idling the callback has been made.
    ShadowLooper.idleMainLooper();

    assertThat(latch.await(1000, MILLISECONDS)).isTrue();
    assertThat(service.service).isNotNull();
  }

  @Test
  public void
      setBindServiceCallsOnServiceConnectedDirectly_notSet_onServiceConnectedNotCalledDuringCall() {
    TestService service = new TestService();
    ComponentName expectedComponentName = new ComponentName("", "");
    Binder expectedBinder = new Binder();
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindService(expectedComponentName, expectedBinder);

    context.bindService(new Intent("").setPackage("package"), service, Context.BIND_AUTO_CREATE);

    assertThat(service.service).isNull();
  }

  @Test
  public void bindServiceShouldCallOnServiceConnectedWithDefaultValues_ifFlagUnset() {
    Shadows.shadowOf(context).setUnbindServiceCallsOnServiceDisconnected(false);
    TestService service = new TestService();
    ComponentName expectedComponentName = new ComponentName("", "");
    Binder expectedBinder = new Binder();
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindService(expectedComponentName, expectedBinder);
    context.bindService(new Intent("").setPackage("package"), service, Context.BIND_AUTO_CREATE);
    shadowMainLooper().idle();
    assertThat(service.name).isEqualTo(expectedComponentName);
    assertThat(service.service).isEqualTo(expectedBinder);
    assertThat(service.nameDisconnected).isNull();
  }

  @Test
  public void bindServiceShouldCallOnServiceConnectedWithDefaultValues_ifFlagSet() {
    Shadows.shadowOf(context).setUnbindServiceCallsOnServiceDisconnected(true);
    TestService service = new TestService();
    ComponentName expectedComponentName = new ComponentName("", "");
    Binder expectedBinder = new Binder();
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindService(expectedComponentName, expectedBinder);
    context.bindService(new Intent("").setPackage("package"), service, Context.BIND_AUTO_CREATE);
    shadowMainLooper().idle();
    assertThat(service.name).isEqualTo(expectedComponentName);
    assertThat(service.service).isEqualTo(expectedBinder);
    assertThat(service.nameDisconnected).isNull();
    context.unbindService(service);
    shadowMainLooper().idle();
    assertThat(service.nameDisconnected).isEqualTo(expectedComponentName);
  }

  @Test
  public void bindServiceShouldCallOnServiceConnectedWithNullValues() {
    TestService service = new TestService();
    context.bindService(new Intent("").setPackage("package"), service, Context.BIND_AUTO_CREATE);
    assertThat(service.name).isNull();
    assertThat(service.service).isNull();
  }

  @Test
  public void bindServiceShouldCallOnServiceConnectedWhenNotPaused() {
    shadowMainLooper().pause();
    ComponentName expectedComponentName = new ComponentName("", "");
    Binder expectedBinder = new Binder();
    Intent expectedIntent = new Intent("expected").setPackage("package");
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindServiceForIntent(
            expectedIntent, expectedComponentName, expectedBinder);

    TestService service = new TestService();
    assertThat(context.bindService(expectedIntent, service, Context.BIND_AUTO_CREATE)).isTrue();

    assertThat(service.name).isNull();
    assertThat(service.service).isNull();

    shadowMainLooper().idle();

    assertThat(service.name).isEqualTo(expectedComponentName);
    assertThat(service.service).isEqualTo(expectedBinder);
  }

  @Test
  public void unbindServiceShouldNotCallOnServiceDisconnected_ifFlagUnset() {
    Shadows.shadowOf(context).setUnbindServiceCallsOnServiceDisconnected(false);
    TestService service = new TestService();
    ComponentName expectedComponentName = new ComponentName("", "");
    Binder expectedBinder = new Binder();
    Intent expectedIntent = new Intent("expected").setPackage("package");
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindServiceForIntent(
            expectedIntent, expectedComponentName, expectedBinder);
    context.bindService(expectedIntent, service, Context.BIND_AUTO_CREATE);

    context.unbindService(service);

    shadowMainLooper().idle();
    assertThat(service.name).isEqualTo(expectedComponentName);
    assertThat(service.service).isEqualTo(expectedBinder);
    assertThat(service.nameDisconnected).isNull();
  }

  @Test
  public void unbindServiceShouldCallOnServiceDisconnectedWhenNotPaused_ifFlagSet() {
    Shadows.shadowOf(context).setUnbindServiceCallsOnServiceDisconnected(true);
    TestService service = new TestService();
    ComponentName expectedComponentName = new ComponentName("", "");
    Binder expectedBinder = new Binder();
    Intent expectedIntent = new Intent("expected").setPackage("package");
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindServiceForIntent(
            expectedIntent, expectedComponentName, expectedBinder);
    context.bindService(expectedIntent, service, Context.BIND_AUTO_CREATE);
    shadowMainLooper().pause();

    context.unbindService(service);
    assertThat(service.nameDisconnected).isNull();
    shadowMainLooper().idle();
    assertThat(service.nameDisconnected).isEqualTo(expectedComponentName);
  }

  @Test
  public void unbindServiceAddsEntryToUnboundServicesCollection() {
    TestService service = new TestService();
    ComponentName expectedComponentName = new ComponentName("", "");
    Binder expectedBinder = new Binder();
    Intent expectedIntent = new Intent("expected").setPackage("package");
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindServiceForIntent(
            expectedIntent, expectedComponentName, expectedBinder);
    context.bindService(expectedIntent, service, Context.BIND_AUTO_CREATE);
    context.unbindService(service);
    assertThat(Shadows.shadowOf(context).getUnboundServiceConnections()).hasSize(1);
    assertThat(Shadows.shadowOf(context).getUnboundServiceConnections().get(0))
        .isSameInstanceAs(service);
  }

  @Test
  public void declaringActionUnbindableMakesBindServiceReturnFalse() {
    shadowMainLooper().pause();
    TestService service = new TestService();
    ComponentName expectedComponentName = new ComponentName("", "");
    Binder expectedBinder = new Binder();
    Intent expectedIntent = new Intent("refuseToBind").setPackage("package");
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindServiceForIntent(
            expectedIntent, expectedComponentName, expectedBinder);
    Shadows.shadowOf(context).declareActionUnbindable(expectedIntent.getAction());
    assertFalse(context.bindService(expectedIntent, service, Context.BIND_AUTO_CREATE));
    shadowMainLooper().idle();
    assertThat(service.name).isNull();
    assertThat(service.service).isNull();
    assertThat(Shadows.shadowOf(context).peekNextStartedService()).isNull();
  }

  @Test
  public void declaringComponentUnbindableMakesBindServiceReturnFalse_intentWithComponent() {
    shadowMainLooper().pause();
    TestService service = new TestService();
    ComponentName expectedComponentName = new ComponentName("unbindable", "service");
    Intent intent = new Intent("unbindable").setComponent(expectedComponentName);
    Shadows.shadowOf(context).declareComponentUnbindable(expectedComponentName);
    assertThat(context.bindService(intent, service, Context.BIND_AUTO_CREATE)).isFalse();
    shadowMainLooper().idle();
    assertThat(service.name).isNull();
    assertThat(service.service).isNull();
    assertThat(Shadows.shadowOf(context).peekNextStartedService()).isNull();
  }

  @Test
  public void declaringComponentUnbindableMakesBindServiceReturnFalse_intentWithoutComponent() {
    shadowMainLooper().pause();
    TestService service = new TestService();
    ComponentName expectedComponentName = new ComponentName("unbindable", "service");
    Binder expectedBinder = new Binder();
    Intent expectedIntent = new Intent("expected").setPackage("package");
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindServiceForIntent(
            expectedIntent, expectedComponentName, expectedBinder);
    Shadows.shadowOf(context).declareComponentUnbindable(expectedComponentName);
    assertThat(context.bindService(expectedIntent, service, Context.BIND_AUTO_CREATE)).isFalse();
    shadowMainLooper().idle();
    assertThat(service.name).isNull();
    assertThat(service.service).isNull();
    assertThat(Shadows.shadowOf(context).peekNextStartedService()).isNull();
  }

  @Test
  public void declaringComponentUnbindableMakesBindServiceReturnFalse_defaultComponent() {
    shadowMainLooper().pause();
    TestService service = new TestService();
    ComponentName expectedComponentName = new ComponentName("unbindable", "service");
    Binder expectedBinder = new Binder();
    Intent expectedIntent = new Intent("expected").setPackage("package");
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindService(expectedComponentName, expectedBinder);
    Shadows.shadowOf(context).declareComponentUnbindable(expectedComponentName);
    assertThat(context.bindService(expectedIntent, service, Context.BIND_AUTO_CREATE)).isFalse();
    shadowMainLooper().idle();
    assertThat(service.name).isNull();
    assertThat(service.service).isNull();
    assertThat(Shadows.shadowOf(context).peekNextStartedService()).isNull();
  }

  @Test
  public void bindServiceWithMultipleIntentsMapping() {
    TestService service = new TestService();
    ComponentName expectedComponentNameOne = new ComponentName("package", "one");
    Binder expectedBinderOne = new Binder();
    Intent expectedIntentOne = new Intent("expected_one").setPackage("package");
    ComponentName expectedComponentNameTwo = new ComponentName("package", "two");
    Binder expectedBinderTwo = new Binder();
    Intent expectedIntentTwo = new Intent("expected_two").setPackage("package");
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindServiceForIntent(
            expectedIntentOne, expectedComponentNameOne, expectedBinderOne);
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindServiceForIntent(
            expectedIntentTwo, expectedComponentNameTwo, expectedBinderTwo);
    context.bindService(expectedIntentOne, service, Context.BIND_AUTO_CREATE);
    shadowMainLooper().idle();
    assertThat(service.name).isEqualTo(expectedComponentNameOne);
    assertThat(service.service).isEqualTo(expectedBinderOne);
    context.bindService(expectedIntentTwo, service, Context.BIND_AUTO_CREATE);
    shadowMainLooper().idle();
    assertThat(service.name).isEqualTo(expectedComponentNameTwo);
    assertThat(service.service).isEqualTo(expectedBinderTwo);
  }

  @Test
  public void bindServiceWithMultipleIntentsMappingWithDefault() {
    TestService service = new TestService();
    ComponentName expectedComponentNameOne = new ComponentName("package", "one");
    Binder expectedBinderOne = new Binder();
    Intent expectedIntentOne = new Intent("expected_one").setPackage("package");
    ComponentName expectedComponentNameTwo = new ComponentName("package", "two");
    Binder expectedBinderTwo = new Binder();
    Intent expectedIntentTwo = new Intent("expected_two").setPackage("package");
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindServiceForIntent(
            expectedIntentOne, expectedComponentNameOne, expectedBinderOne);
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindServiceForIntent(
            expectedIntentTwo, expectedComponentNameTwo, expectedBinderTwo);
    context.bindService(expectedIntentOne, service, Context.BIND_AUTO_CREATE);
    shadowMainLooper().idle();
    assertThat(service.name).isEqualTo(expectedComponentNameOne);
    assertThat(service.service).isEqualTo(expectedBinderOne);
    context.bindService(expectedIntentTwo, service, Context.BIND_AUTO_CREATE);
    shadowMainLooper().idle();
    assertThat(service.name).isEqualTo(expectedComponentNameTwo);
    assertThat(service.service).isEqualTo(expectedBinderTwo);
    context.bindService(
        new Intent("unknown").setPackage("package"), service, Context.BIND_AUTO_CREATE);
    shadowMainLooper().idle();
    assertThat(service.name).isNull();
    assertThat(service.service).isNull();
  }

  @Test
  public void unbindServiceWithMultipleIntentsMapping() {
    TestService serviceOne = new TestService();
    ComponentName expectedComponentNameOne = new ComponentName("package", "one");
    Binder expectedBinderOne = new Binder();
    Intent expectedIntentOne = new Intent("expected_one").setPackage("package");
    TestService serviceTwo = new TestService();
    ComponentName expectedComponentNameTwo = new ComponentName("package", "two");
    Binder expectedBinderTwo = new Binder();
    Intent expectedIntentTwo = new Intent("expected_two").setPackage("package");
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindServiceForIntent(
            expectedIntentOne, expectedComponentNameOne, expectedBinderOne);
    Shadows.shadowOf(context)
        .setComponentNameAndServiceForBindServiceForIntent(
            expectedIntentTwo, expectedComponentNameTwo, expectedBinderTwo);

    context.bindService(expectedIntentOne, serviceOne, Context.BIND_AUTO_CREATE);
    shadowMainLooper().idle();
    assertThat(serviceOne.nameDisconnected).isNull();
    context.unbindService(serviceOne);
    shadowMainLooper().idle();
    assertThat(serviceOne.name).isEqualTo(expectedComponentNameOne);

    context.bindService(expectedIntentTwo, serviceTwo, Context.BIND_AUTO_CREATE);
    shadowMainLooper().idle();
    assertThat(serviceTwo.nameDisconnected).isNull();
    context.unbindService(serviceTwo);
    shadowMainLooper().idle();
    assertThat(serviceTwo.name).isEqualTo(expectedComponentNameTwo);

    TestService serviceDefault = new TestService();
    context.bindService(
        new Intent("default").setPackage("package"), serviceDefault, Context.BIND_AUTO_CREATE);
    shadowMainLooper().idle();
    assertThat(serviceDefault.nameDisconnected).isNull();
    context.unbindService(serviceDefault);
    shadowMainLooper().idle();
    assertThat(serviceDefault.name).isNull();
  }

  @Test
  public void shouldHaveStoppedServiceIntentAndIndicateServiceWasntRunning() {

    Activity activity = Robolectric.setupActivity(Activity.class);

    Intent intent = getSomeActionIntent("some.action");

    boolean wasRunning = activity.stopService(intent);

    assertFalse(wasRunning);
    assertThat(Shadows.shadowOf(context).getNextStoppedService()).isEqualTo(intent);
  }

  private Intent getSomeActionIntent(String action) {
    Intent intent = new Intent();
    intent.setAction(action);
    intent.setPackage("package");
    return intent;
  }

  @Test
  public void shouldHaveStoppedServiceIntentAndIndicateServiceWasRunning() {

    Activity activity = Robolectric.setupActivity(Activity.class);

    Intent intent = getSomeActionIntent("some.action");

    activity.startService(intent);

    boolean wasRunning = activity.stopService(intent);

    assertTrue(wasRunning);
    assertThat(shadowOf(context).getNextStoppedService()).isEqualTo(intent);
  }

  @Test
  public void shouldHaveStoppedServiceByStartedComponent() {

    Activity activity = Robolectric.setupActivity(Activity.class);

    ComponentName componentName = new ComponentName("package.test", "package.test.TestClass");
    Intent startServiceIntent = new Intent().setComponent(componentName);

    ComponentName startedComponent = activity.startService(startServiceIntent);
    assertThat(startedComponent.getPackageName()).isEqualTo("package.test");
    assertThat(startedComponent.getClassName()).isEqualTo("package.test.TestClass");

    Intent stopServiceIntent = new Intent().setComponent(startedComponent);
    stopServiceIntent.putExtra("someExtra", "someValue");
    boolean wasRunning = activity.stopService(stopServiceIntent);

    assertTrue(wasRunning);
    final Intent nextStoppedService = shadowOf(context).getNextStoppedService();
    assertThat(nextStoppedService.filterEquals(startServiceIntent)).isTrue();
    assertThat(nextStoppedService.getStringExtra("someExtra")).isEqualTo("someValue");
  }

  @Test
  public void shouldClearStartedServiceIntents() {
    context.startService(getSomeActionIntent("some.action"));
    context.startService(getSomeActionIntent("another.action"));

    shadowOf(context).clearStartedServices();

    assertNull(shadowOf(context).getNextStartedService());
  }

  @Test
  public void getAllStartedServices() {
    Intent intent1 = getSomeActionIntent("some.action");
    Intent intent2 = getSomeActionIntent("another.action");

    context.startService(intent1);
    context.startService(intent2);
    List<Intent> startedServiceIntents = shadowOf(context).getAllStartedServices();

    assertThat(startedServiceIntents).hasSize(2);
    assertThat(startedServiceIntents.get(0).filterEquals(intent1)).isTrue();
    assertThat(startedServiceIntents.get(1).filterEquals(intent2)).isTrue();
    assertNotNull(shadowOf(context).getNextStartedService());
    assertNotNull(shadowOf(context).getNextStartedService());
    assertNull(shadowOf(context).getNextStartedService());
  }

  @Test
  public void shouldThrowIfContainsRegisteredReceiverOfAction() {
    Activity activity = Robolectric.setupActivity(Activity.class);
    activity.registerReceiver(new TestBroadcastReceiver(), new IntentFilter("Foo"));

    try {
      shadowOf(context).assertNoBroadcastListenersOfActionRegistered(activity, "Foo");

      fail("should have thrown IllegalStateException");
    } catch (IllegalStateException e) {
      // ok
    }
  }

  @Test
  public void shouldNotThrowIfDoesNotContainsRegisteredReceiverOfAction() {
    Activity activity = Robolectric.setupActivity(Activity.class);
    activity.registerReceiver(new TestBroadcastReceiver(), new IntentFilter("Foo"));

    shadowOf(context).assertNoBroadcastListenersOfActionRegistered(activity, "Bar");
  }

  @Test
  public void canAnswerIfReceiverIsRegisteredForIntent() throws Exception {
    BroadcastReceiver expectedReceiver = new TestBroadcastReceiver();
    assertFalse(shadowOf(context).hasReceiverForIntent(new Intent("Foo")));
    context.registerReceiver(expectedReceiver, new IntentFilter("Foo"));

    assertTrue(shadowOf(context).hasReceiverForIntent(new Intent("Foo")));
  }

  @Test
  public void canFindAllReceiversForAnIntent() {
    BroadcastReceiver expectedReceiver = new TestBroadcastReceiver();
    assertFalse(shadowOf(context).hasReceiverForIntent(new Intent("Foo")));
    context.registerReceiver(expectedReceiver, new IntentFilter("Foo"));
    context.registerReceiver(expectedReceiver, new IntentFilter("Foo"));

    assertThat(shadowOf(context).getReceiversForIntent(new Intent("Foo"))).hasSize(2);
  }

  @Test
  public void broadcasts_shouldBeLogged() {
    Intent broadcastIntent = new Intent("foo");
    context.sendBroadcast(broadcastIntent);

    List<Intent> broadcastIntents = shadowOf(context).getBroadcastIntents();
    assertThat(broadcastIntents).hasSize(1);
    assertThat(broadcastIntents.get(0)).isEqualTo(broadcastIntent);
  }

  @Test
  public void clearRegisteredReceivers_clearsReceivers() {
    Activity activity = Robolectric.setupActivity(Activity.class);
    activity.registerReceiver(new TestBroadcastReceiver(), new IntentFilter("Foo"));

    assertThat(shadowOf(context).getRegisteredReceivers()).isNotEmpty();

    shadowOf(context).clearRegisteredReceivers();

    assertThat(shadowOf(context).getRegisteredReceivers()).isEmpty();
  }

  @Test
  public void sendStickyBroadcast() {
    Intent broadcastIntent = new Intent("Foo");
    context.sendStickyBroadcast(broadcastIntent);

    // Register after the broadcast has fired. We should immediately get a sticky event.
    TestBroadcastReceiver receiver = new TestBroadcastReceiver();
    context.registerReceiver(receiver, new IntentFilter("Foo"));
    assertTrue(receiver.isSticky);

    // Fire the broadcast again, and we should get a non-sticky event.
    context.sendStickyBroadcast(broadcastIntent);
    shadowMainLooper().idle();
    assertFalse(receiver.isSticky);
  }

  @Test
  public void sendBroadcastWithPermission() {
    Intent broadcastIntent = new Intent("Foo");
    String permission = "org.robolectric.SOME_PERMISSION";

    TestBroadcastReceiver receiverWithoutPermission = new TestBroadcastReceiver();
    context.registerReceiver(receiverWithoutPermission, new IntentFilter("Foo"));
    TestBroadcastReceiver receiverWithPermission = new TestBroadcastReceiver();
    context.registerReceiver(
        receiverWithPermission, new IntentFilter("Foo"), permission, /* scheduler= */ null);

    context.sendBroadcast(broadcastIntent);
    shadowMainLooper().idle();
    assertThat(receiverWithoutPermission.intent).isEqualTo(broadcastIntent);
    assertThat(receiverWithPermission.intent).isNull();
    receiverWithoutPermission.intent = null;

    shadowOf(context).grantPermissions(permission);
    context.sendBroadcast(broadcastIntent);
    shadowMainLooper().idle();
    assertThat(receiverWithoutPermission.intent).isEqualTo(broadcastIntent);
    assertThat(receiverWithPermission.intent).isEqualTo(broadcastIntent);
  }

  @SuppressLint("UnspecifiedRegisterReceiverFlag")
  @Test
  @Config(
      manifest = "TestAndroidManifestWithTargetSdk34.xml",
      minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  public void
      registerReceiver_withoutAnyExportedFlagsAndTargetSdk34OnAndroidFromU_throwsSecurityException() {
    setSystemPropertyRule.set("robolectric.validateReceiverExportFlags", "true");

    IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);

    assertThrows(
        SecurityException.class,
        () -> context.registerReceiver(new TestBroadcastReceiver(), filter));
  }

  @SuppressLint("UnspecifiedRegisterReceiverFlag")
  @Test
  @Config(
      manifest = "TestAndroidManifestWithTargetSdk34.xml",
      minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  public void registerReceiver_withoutExportedFlagsForProtectedBroadcastsOnly_succeeds() {
    setSystemPropertyRule.set("robolectric.validateReceiverExportFlags", "true");
    IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
    filter.addAction(Intent.ACTION_BATTERY_CHANGED);

    context.registerReceiver(new TestBroadcastReceiver(), filter);
  }

  @SuppressLint("UnspecifiedRegisterReceiverFlag")
  @Test
  @Config(
      manifest = "TestAndroidManifestWithTargetSdk34.xml",
      minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  public void
      registerReceiver_withoutExportedFlagsForProtectedAndOtherBroadcasts_throwsSecurityException() {
    setSystemPropertyRule.set("robolectric.validateReceiverExportFlags", "true");
    IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
    filter.addAction("org.robolectric.CUSTOM_ACTION");

    assertThrows(
        SecurityException.class,
        () -> context.registerReceiver(new TestBroadcastReceiver(), filter));
  }

  @Test
  @Config(
      manifest = "TestAndroidManifestWithTargetSdk34.xml",
      minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  public void registerReceiver_withReceiverExportedFlagAndTargetSdk34OnAndroidFromU_succeed() {
    setSystemPropertyRule.set("robolectric.validateReceiverExportFlags", "true");
    IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
    context.registerReceiver(new TestBroadcastReceiver(), filter, Context.RECEIVER_EXPORTED);
  }

  @Test
  @Config(
      manifest = "TestAndroidManifestWithTargetSdk34.xml",
      minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  public void registerReceiver_withReceiverNotExportedFlagAndTargetSdk34OnAndroidFromU_succeed() {
    setSystemPropertyRule.set("robolectric.validateReceiverExportFlags", "true");
    IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
    context.registerReceiver(new TestBroadcastReceiver(), filter, Context.RECEIVER_NOT_EXPORTED);
  }

  @Test
  @Config(manifest = "TestAndroidManifest.xml", minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  public void
      registerReceiver_withoutAnyExportedFlagsAndTargetSdk23OnAndroidFromU_notThrowsSecurityException() {
    setSystemPropertyRule.set("robolectric.validateReceiverExportFlags", "true");
    IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
    context.registerReceiver(new TestBroadcastReceiver(), filter);
  }

  @Test
  @Config(
      manifest = "TestAndroidManifestWithTargetSdk34.xml",
      minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  public void
      registerReceiver_withBothExportedFlagsAndTargetSdk34OnAndroidFromU_throwsIllegalArgumentException() {
    setSystemPropertyRule.set("robolectric.validateReceiverExportFlags", "true");
    IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
    assertThrows(
        IllegalArgumentException.class,
        () ->
            context.registerReceiver(
                new TestBroadcastReceiver(),
                filter,
                Context.RECEIVER_EXPORTED | Context.RECEIVER_NOT_EXPORTED));
  }

  @Test
  @Config(manifest = "TestAndroidManifest.xml", minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  public void
      registerReceiver_withBothExportedFlagsAndTargetSdk23OnAndroidFromU_throwsIllegalArgumentException() {
    setSystemPropertyRule.set("robolectric.validateReceiverExportFlags", "true");
    IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
    assertThrows(
        IllegalArgumentException.class,
        () ->
            context.registerReceiver(
                new TestBroadcastReceiver(),
                filter,
                Context.RECEIVER_EXPORTED | Context.RECEIVER_NOT_EXPORTED));
  }

  @Test
  public void shouldRememberResourcesAfterLazilyLoading() {
    assertSame(context.getResources(), context.getResources());
  }

  @Test
  public void startActivity_whenActivityCheckingEnabled_doesntFindResolveInfo() {
    shadowOf(context).checkActivities(true);

    String action = "com.does.not.exist.android.app.v2.mobile";

    try {
      context.startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      fail("Expected startActivity to throw ActivityNotFoundException!");
    } catch (ActivityNotFoundException e) {
      assertThat(e.getMessage()).contains(action);
      assertThat(shadowOf(context).getNextStartedActivity()).isNull();
    }
  }

  @Test
  public void startActivity_whenActivityCheckingEnabled_findsResolveInfo() {
    shadowOf(context).checkActivities(true);

    context.startActivity(
        new Intent()
            .setClassName(context, TestActivity.class.getName())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));

    assertThat(shadowOf(context).getNextStartedActivity()).isNotNull();
  }

  @Test
  public void bindServiceShouldAddServiceConnectionToListOfBoundServiceConnections() {
    final ServiceConnection expectedServiceConnection = new EmptyServiceConnection();

    assertThat(Shadows.shadowOf(context).getBoundServiceConnections()).isEmpty();
    assertThat(
            context.bindService(
                new Intent("connect").setPackage("dummy.package"), expectedServiceConnection, 0))
        .isTrue();
    assertThat(Shadows.shadowOf(context).getBoundServiceConnections()).hasSize(1);
    assertThat(Shadows.shadowOf(context).getBoundServiceConnections().get(0))
        .isSameInstanceAs(expectedServiceConnection);
  }

  @Test
  public void
      bindServiceShouldAddServiceConnectionToListOfBoundServiceConnectionsEvenIfServiceUnbindable() {
    final ServiceConnection expectedServiceConnection = new EmptyServiceConnection();
    final String unboundableAction = "refuse";
    final Intent serviceIntent = new Intent(unboundableAction).setPackage("dummy.package");
    Shadows.shadowOf(context).declareActionUnbindable(unboundableAction);
    assertThat(Shadows.shadowOf(context).getBoundServiceConnections()).isEmpty();
    assertThat(context.bindService(serviceIntent, expectedServiceConnection, 0)).isFalse();
    assertThat(Shadows.shadowOf(context).getBoundServiceConnections()).hasSize(1);
    assertThat(Shadows.shadowOf(context).getBoundServiceConnections().get(0))
        .isSameInstanceAs(expectedServiceConnection);
  }

  @Test
  public void unbindServiceShouldRemoveServiceConnectionFromListOfBoundServiceConnections() {
    final ServiceConnection expectedServiceConnection = new EmptyServiceConnection();

    assertThat(
            context.bindService(
                new Intent("connect").setPackage("dummy.package"), expectedServiceConnection, 0))
        .isTrue();
    assertThat(Shadows.shadowOf(context).getBoundServiceConnections()).hasSize(1);
    assertThat(Shadows.shadowOf(context).getUnboundServiceConnections()).isEmpty();
    context.unbindService(expectedServiceConnection);
    assertThat(Shadows.shadowOf(context).getBoundServiceConnections()).isEmpty();
    assertThat(Shadows.shadowOf(context).getUnboundServiceConnections()).hasSize(1);
    assertThat(Shadows.shadowOf(context).getUnboundServiceConnections().get(0))
        .isSameInstanceAs(expectedServiceConnection);
  }

  @Test
  @LooperMode(LEGACY)
  @Config(maxSdk = BAKLAVA)
  public void getBackgroundThreadScheduler_shouldMatchRobolectricValue() {
    assertThat(Shadows.shadowOf(context).getBackgroundThreadScheduler())
        .isSameInstanceAs(Robolectric.getBackgroundThreadScheduler());
  }

  @Test
  @LooperMode(LEGACY)
  @Config(maxSdk = BAKLAVA)
  public void getBackgroundThreadScheduler_shouldDifferFromRuntimeEnvironment_byDefault() {
    Scheduler s = new Scheduler();
    RuntimeEnvironment.setMasterScheduler(s);
    assertThat(Shadows.shadowOf(context).getBackgroundThreadScheduler())
        .isNotSameInstanceAs(RuntimeEnvironment.getMasterScheduler());
  }

  @Test
  @LooperMode(LEGACY)
  @Config(maxSdk = BAKLAVA)
  public void
      getBackgroundThreadScheduler_shouldDifferFromRuntimeEnvironment_withAdvancedScheduling() {
    Scheduler s = new Scheduler();
    RuntimeEnvironment.setMasterScheduler(s);
    assertThat(Shadows.shadowOf(context).getBackgroundThreadScheduler()).isNotSameInstanceAs(s);
  }

  @Test
  public void getLatestPopupWindow() {
    PopupWindow pw = new PopupWindow(new LinearLayout(context));

    pw.showAtLocation(new LinearLayout(context), Gravity.CENTER, 0, 0);

    PopupWindow latestPopupWindow =
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).getLatestPopupWindow();
    assertThat(latestPopupWindow).isSameInstanceAs(pw);
  }

  @Test
  @Config(minSdk = VERSION_CODES.P)
  public void shouldReturnNonDefaultProcessName() {
    ShadowApplication.setProcessName("org.foo:bar");
    assertThat(Application.getProcessName()).isEqualTo("org.foo:bar");
  }

  /////////////////////////////

  private static class EmptyServiceConnection implements ServiceConnection {
    @Override
    public void onServiceConnected(ComponentName name, IBinder service) {}

    @Override
    public void onServiceDisconnected(ComponentName name) {}
  }

  public static class TestBroadcastReceiver extends BroadcastReceiver {
    public Context context;
    public Intent intent;
    public boolean isSticky;

    @Override
    public void onReceive(Context context, Intent intent) {
      this.context = context;
      this.intent = intent;
      this.isSticky = isInitialStickyBroadcast();
    }
  }
}
