package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static android.os.Build.VERSION_CODES.N_MR1;
import static android.os.Build.VERSION_CODES.O;
import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.R;
import static android.os.Build.VERSION_CODES.S;
import static android.os.Build.VERSION_CODES.TIRAMISU;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static java.util.Objects.requireNonNull;

import android.accounts.IAccountManager;
import android.app.IAlarmManager;
import android.app.IGrammaticalInflectionManager;
import android.app.ILocaleManager;
import android.app.INotificationManager;
import android.app.ISearchManager;
import android.app.IUiModeManager;
import android.app.IWallpaperManager;
import android.app.admin.IDevicePolicyManager;
import android.app.ambientcontext.IAmbientContextManager;
import android.app.appfunctions.IAppFunctionManager;
import android.app.appsearch.aidl.IAppSearchManager;
import android.app.job.IJobScheduler;
import android.app.ondeviceintelligence.IOnDeviceIntelligenceManager;
import android.app.role.IRoleManager;
import android.app.slice.ISliceManager;
import android.app.supervision.ISupervisionManager;
import android.app.timedetector.ITimeDetectorService;
import android.app.timezonedetector.ITimeZoneDetectorService;
import android.app.trust.ITrustManager;
import android.app.usage.IStorageStatsManager;
import android.app.usage.IUsageStatsManager;
import android.app.wearable.IWearableSensingManager;
import android.bluetooth.IBluetooth;
import android.bluetooth.IBluetoothManager;
import android.companion.ICompanionDeviceManager;
import android.companion.virtual.IVirtualDeviceManager;
import android.content.Context;
import android.content.IClipboard;
import android.content.IRestrictionsManager;
import android.content.integrity.IAppIntegrityManager;
import android.content.pm.ICrossProfileApps;
import android.content.pm.ILauncherApps;
import android.content.pm.IShortcutService;
import android.content.rollback.IRollbackManager;
import android.credentials.ICredentialManager;
import android.hardware.ISensorPrivacyManager;
import android.hardware.biometrics.IAuthService;
import android.hardware.biometrics.IBiometricService;
import android.hardware.devicestate.IDeviceStateManager;
import android.hardware.display.IColorDisplayManager;
import android.hardware.fingerprint.IFingerprintService;
import android.hardware.input.IInputManager;
import android.hardware.location.IContextHubService;
import android.hardware.usb.IUsbManager;
import android.location.ICountryDetector;
import android.location.ILocationManager;
import android.media.IAudioService;
import android.media.IMediaRouterService;
import android.media.metrics.IMediaMetricsManager;
import android.media.session.ISessionManager;
import android.net.IConnectivityManager;
import android.net.IIpSecService;
import android.net.INetworkPolicyManager;
import android.net.INetworkScoreService;
import android.net.ITetheringConnector;
import android.net.IVpnManager;
import android.net.nsd.INsdManager;
import android.net.vcn.IVcnManagementService;
import android.net.wifi.IWifiManager;
import android.net.wifi.IWifiScanner;
import android.net.wifi.aware.IWifiAwareManager;
import android.net.wifi.p2p.IWifiP2pManager;
import android.net.wifi.rtt.IWifiRttManager;
import android.nfc.INfcAdapter;
import android.os.BatteryStats;
import android.os.Binder;
import android.os.IBatteryPropertiesRegistrar;
import android.os.IBinder;
import android.os.IDumpstate;
import android.os.IInterface;
import android.os.IPowerManager;
import android.os.IProfilingService;
import android.os.IThermalService;
import android.os.IUserManager;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.storage.IStorageManager;
import android.permission.ILegacyPermissionManager;
import android.permission.IPermissionManager;
import android.ranging.IRangingAdapter;
import android.safetycenter.ISafetyCenterManager;
import android.security.IFileIntegrityService;
import android.security.advancedprotection.IAdvancedProtectionService;
import android.security.authenticationpolicy.IAuthenticationPolicyService;
import android.security.intrusiondetection.IIntrusionDetectionService;
import android.service.gatekeeper.IGateKeeperService;
import android.speech.IRecognitionServiceManager;
import android.system.keystore2.IKeystoreService;
import android.uwb.IUwbAdapter;
import android.view.IWindowManager;
import android.view.contentcapture.IContentCaptureManager;
import android.view.translation.ITranslationManager;
import com.android.internal.app.IAppOpsService;
import com.android.internal.app.IBatteryStats;
import com.android.internal.app.ISoundTriggerService;
import com.android.internal.app.IVoiceInteractionManagerService;
import com.android.internal.appwidget.IAppWidgetService;
import com.android.internal.compat.IPlatformCompat;
import com.android.internal.os.IDropBoxManagerService;
import com.android.internal.statusbar.IStatusBar;
import com.android.internal.telephony.ITelephony;
import com.android.internal.telephony.ITelephonyRegistry;
import com.android.internal.textservice.ITextServicesManager;
import com.android.internal.view.IInputMethodManager;
import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Resetter;
import org.robolectric.util.ReflectionHelpers;

/** Shadow for {@link ServiceManager}. */
@SuppressWarnings("NewApi")
@Implements(value = ServiceManager.class, isInAndroidSdk = false)
public class ShadowServiceManager {

  // A mutable map that contains a list of binder services. It is mutable so entries can be added by
  // ShadowServiceManager subclasses. This is useful to support prerelease SDKs.
  protected static final Map<String, BinderService> binderServices = buildBinderServicesMap();

  @GuardedBy("ShadowServiceManager.class")
  private static final Set<String> unavailableServices = new HashSet<>();

  @GuardedBy("ShadowServiceManager.class")
  private static final Set<String> declaredServices = new HashSet<>();

  /** Represents the type of implementation to use for the Binder interface */
  private enum BinderType {
    /* use ReflectionHelpers.createNullProxy */
    NULL_PROXY,
    /* use ReflectionHelpers.createDeepProxy */
    DEEP_PROXY,
    /* use ReflectionHelpers.createDelegatingProxy */
    DELEGATING_PROXY,

    /**
     * Use a real concrete implementation of the binder interface. One technique is to use the aidl
     * compiler generated 'Default' implementation of the binder interface, and use shadows to fill
     * in the missing functionality and adjust to differences across the supported Android platform
     * versions
     */
    CONCRETE
  }

  /**
   * A data class that holds descriptor information about binder services. It also holds the cached
   * binder object if it is requested by {@link #getService(String)}.
   */
  private static final class BinderService {

    private final Class<? extends IInterface> clazz;
    private final String className;
    private final BinderType binderType;
    private Binder cachedBinder;
    private final Object delegate;

    BinderService(
        Class<? extends IInterface> clazz,
        String className,
        BinderType binderType,
        @Nullable Object delegate) {
      this.clazz = clazz;
      this.className = className;
      this.binderType = binderType;
      this.delegate = delegate;
      if (binderType == BinderType.DELEGATING_PROXY || binderType == BinderType.CONCRETE) {
        requireNonNull(delegate);
      }
    }

    @GuardedBy("ShadowServiceManager.class")
    IBinder getBinder() {
      if (cachedBinder == null) {
        cachedBinder = new Binder();
        cachedBinder.attachInterface(createBinderImplementation(), className);
      }
      return cachedBinder;
    }

    private IInterface createBinderImplementation() {
      switch (binderType) {
        case NULL_PROXY:
          // This creates a proxy that returns null or zero for all methods, with the exception of
          // asBinder(), which returns the cached binder.
          return ReflectionHelpers.createDelegatingProxy(
              clazz,
              new Object() {
                @SuppressWarnings("unused")
                IBinder asBinder() {
                  return cachedBinder;
                }
              });
        case DEEP_PROXY:
          return ReflectionHelpers.createDeepProxy(clazz);
        case DELEGATING_PROXY:
          return ReflectionHelpers.createDelegatingProxy(clazz, delegate);
        case CONCRETE:
          return (IInterface) delegate;
      }
      throw new IllegalStateException("unrecognized binder type " + binderType);
    }

    void reset() {
      if (delegate instanceof ResettableService) {
        ((ResettableService) delegate).reset();
      }
    }
  }

  private static Map<String, BinderService> buildBinderServicesMap() {
    Map<String, BinderService> binderServices = new HashMap<>();
    addBinderService(binderServices, Context.CLIPBOARD_SERVICE, IClipboard.class);
    addBinderService(binderServices, Context.WIFI_P2P_SERVICE, IWifiP2pManager.class);
    addBinderService(binderServices, Context.ACCOUNT_SERVICE, IAccountManager.class);
    addBinderService(binderServices, Context.USB_SERVICE, IUsbManager.class);
    addBinderService(binderServices, Context.LOCATION_SERVICE, ILocationManager.class);
    addBinderService(binderServices, Context.INPUT_METHOD_SERVICE, IInputMethodManager.class);
    addBinderService(binderServices, Context.ALARM_SERVICE, IAlarmManager.class);
    addBinderService(binderServices, Context.POWER_SERVICE, IPowerManager.class);
    addBinderService(binderServices, BatteryStats.SERVICE_NAME, IBatteryStats.class);
    addBinderService(binderServices, Context.DROPBOX_SERVICE, IDropBoxManagerService.class);
    addBinderService(binderServices, Context.DEVICE_POLICY_SERVICE, IDevicePolicyManager.class);
    addBinderService(binderServices, Context.TELEPHONY_SERVICE, ITelephony.class);
    addBinderService(binderServices, Context.CONNECTIVITY_SERVICE, IConnectivityManager.class);
    addBinderService(binderServices, Context.WIFI_SERVICE, IWifiManager.class);
    addBinderService(binderServices, Context.SEARCH_SERVICE, ISearchManager.class);
    addBinderService(binderServices, Context.UI_MODE_SERVICE, IUiModeManager.class);
    addBinderService(binderServices, Context.NETWORK_POLICY_SERVICE, INetworkPolicyManager.class);
    addBinderService(binderServices, Context.INPUT_SERVICE, IInputManager.class);
    addBinderService(binderServices, Context.COUNTRY_DETECTOR, ICountryDetector.class);
    addBinderService(binderServices, Context.NSD_SERVICE, INsdManager.class);
    addBinderService(binderServices, Context.AUDIO_SERVICE, IAudioService.class);
    addBinderService(binderServices, Context.APPWIDGET_SERVICE, IAppWidgetService.class);
    addBinderService(binderServices, Context.NOTIFICATION_SERVICE, INotificationManager.class);
    addBinderService(binderServices, Context.WALLPAPER_SERVICE, IWallpaperManager.class);
    addBinderService(binderServices, Context.BLUETOOTH_SERVICE, IBluetooth.class);
    addBinderService(
        binderServices,
        Context.WINDOW_SERVICE,
        IWindowManager.class,
        BinderType.DELEGATING_PROXY,
        new WindowManagerServiceDelegate());
    addBinderService(binderServices, Context.NFC_SERVICE, INfcAdapter.class, BinderType.DEEP_PROXY);
    addBinderService(binderServices, Context.USER_SERVICE, IUserManager.class);
    addBinderService(
        binderServices, Context.TEXT_SERVICES_MANAGER_SERVICE, ITextServicesManager.class);
    if (RuntimeEnvironment.getApiLevel() >= Q) {
      // use the android-generated 'Default' stub implementation of the IBluetoothManager system
      // service. The advantage of doing this is it can be shadowed to add functionality.
      // See ShadowIBluetoothManager
      addBinderService(
          binderServices,
          "bluetooth_manager",
          IBluetoothManager.class,
          BinderType.CONCRETE,
          new IBluetoothManager.Default());
    } else {
      addBinderService(
          binderServices,
          "bluetooth_manager",
          IBluetoothManager.class,
          BinderType.DELEGATING_PROXY,
          new IBluetoothManagerDelegateS());
    }

    addBinderService(binderServices, Context.APP_OPS_SERVICE, IAppOpsService.class);
    addBinderService(binderServices, "batteryproperties", IBatteryPropertiesRegistrar.class);

    addBinderService(binderServices, Context.RESTRICTIONS_SERVICE, IRestrictionsManager.class);
    addBinderService(binderServices, Context.TRUST_SERVICE, ITrustManager.class);
    addBinderService(binderServices, Context.JOB_SCHEDULER_SERVICE, IJobScheduler.class);
    addBinderService(binderServices, Context.NETWORK_SCORE_SERVICE, INetworkScoreService.class);
    addBinderService(binderServices, Context.USAGE_STATS_SERVICE, IUsageStatsManager.class);
    addBinderService(
        binderServices,
        Context.MEDIA_ROUTER_SERVICE,
        IMediaRouterService.class,
        BinderType.DELEGATING_PROXY,
        new MediaRouterServiceDelegate());
    addBinderService(
        binderServices,
        Context.MEDIA_SESSION_SERVICE,
        ISessionManager.class,
        BinderType.DEEP_PROXY);
    addBinderService(
        binderServices,
        Context.VOICE_INTERACTION_MANAGER_SERVICE,
        IVoiceInteractionManagerService.class,
        BinderType.DEEP_PROXY);
    addBinderService(
        binderServices,
        Context.LAUNCHER_APPS_SERVICE,
        ILauncherApps.class,
        BinderType.DELEGATING_PROXY,
        new LauncherAppsDelegate());

    addBinderService(binderServices, Context.FINGERPRINT_SERVICE, IFingerprintService.class);
    addBinderService(binderServices, Context.CONTEXTHUB_SERVICE, IContextHubService.class);
    addBinderService(binderServices, Context.SOUND_TRIGGER_SERVICE, ISoundTriggerService.class);
    addBinderService(
        binderServices,
        Context.WIFI_SCANNING_SERVICE,
        IWifiScanner.class,
        BinderType.DELEGATING_PROXY,
        new WifiScannerDelegate());
    if (RuntimeEnvironment.getApiLevel() >= N_MR1) {
      addBinderService(binderServices, Context.SHORTCUT_SERVICE, IShortcutService.class);
    }
    if (RuntimeEnvironment.getApiLevel() >= O) {
      addBinderService(binderServices, "mount", IStorageManager.class);
      addBinderService(binderServices, Context.WIFI_AWARE_SERVICE, IWifiAwareManager.class);
      addBinderService(binderServices, Context.STORAGE_STATS_SERVICE, IStorageStatsManager.class);
      addBinderService(
          binderServices, Context.COMPANION_DEVICE_SERVICE, ICompanionDeviceManager.class);
    } else {
      addBinderService(binderServices, "mount", "android.os.storage.IMountService");
    }
    if (RuntimeEnvironment.getApiLevel() >= P) {
      addBinderService(binderServices, Context.SLICE_SERVICE, ISliceManager.class);
      addBinderService(binderServices, Context.CROSS_PROFILE_APPS_SERVICE, ICrossProfileApps.class);
      addBinderService(binderServices, Context.WIFI_RTT_RANGING_SERVICE, IWifiRttManager.class);
      addBinderService(binderServices, Context.IPSEC_SERVICE, IIpSecService.class);
    }
    if (RuntimeEnvironment.getApiLevel() >= Q) {
      addBinderService(binderServices, Context.BIOMETRIC_SERVICE, IBiometricService.class);
      addBinderService(
          binderServices, Context.CONTENT_CAPTURE_MANAGER_SERVICE, IContentCaptureManager.class);
      addBinderService(binderServices, Context.ROLE_SERVICE, IRoleManager.class);
      addBinderService(binderServices, Context.ROLLBACK_SERVICE, IRollbackManager.class);
      addBinderService(binderServices, Context.THERMAL_SERVICE, IThermalService.class);
      addBinderService(binderServices, Context.BUGREPORT_SERVICE, IDumpstate.class);
      addBinderService(binderServices, Context.COLOR_DISPLAY_SERVICE, IColorDisplayManager.class);
    }
    if (RuntimeEnvironment.getApiLevel() >= R) {
      addBinderService(binderServices, Context.APP_INTEGRITY_SERVICE, IAppIntegrityManager.class);
      addBinderService(binderServices, Context.AUTH_SERVICE, IAuthService.class);
      addBinderService(binderServices, Context.TETHERING_SERVICE, ITetheringConnector.class);
      addBinderService(binderServices, "telephony.registry", ITelephonyRegistry.class);
      addBinderService(binderServices, Context.PLATFORM_COMPAT_SERVICE, IPlatformCompat.class);
      addBinderService(binderServices, Context.FILE_INTEGRITY_SERVICE, IFileIntegrityService.class);
    }
    if (RuntimeEnvironment.getApiLevel() >= S) {
      addBinderService(
          binderServices,
          KeystoreServiceDelegate.SERVICE_NAME,
          IKeystoreService.class,
          BinderType.CONCRETE,
          new KeystoreServiceDelegate());
      addBinderService(
          binderServices,
          Context.GATEKEEPER_SERVICE,
          IGateKeeperService.class,
          BinderType.CONCRETE,
          new GateKeeperServiceDelegate());
      addBinderService(binderServices, "permissionmgr", IPermissionManager.class);
      addBinderService(
          binderServices, Context.TIME_ZONE_DETECTOR_SERVICE, ITimeZoneDetectorService.class);
      addBinderService(binderServices, Context.TIME_DETECTOR_SERVICE, ITimeDetectorService.class);
      addBinderService(
          binderServices, Context.SPEECH_RECOGNITION_SERVICE, IRecognitionServiceManager.class);
      addBinderService(
          binderServices, Context.LEGACY_PERMISSION_SERVICE, ILegacyPermissionManager.class);
      addBinderService(binderServices, Context.UWB_SERVICE, IUwbAdapter.class);
      addBinderService(binderServices, Context.VCN_MANAGEMENT_SERVICE, IVcnManagementService.class);
      addBinderService(
          binderServices, Context.TRANSLATION_MANAGER_SERVICE, ITranslationManager.class);
      addBinderService(binderServices, Context.SENSOR_PRIVACY_SERVICE, ISensorPrivacyManager.class);
      addBinderService(binderServices, Context.VPN_MANAGEMENT_SERVICE, IVpnManager.class);
      addBinderService(binderServices, Context.MEDIA_METRICS_SERVICE, IMediaMetricsManager.class);
    }
    if (RuntimeEnvironment.getApiLevel() >= TIRAMISU) {
      addBinderService(
          binderServices, Context.AMBIENT_CONTEXT_SERVICE, IAmbientContextManager.class);
      addBinderService(binderServices, Context.LOCALE_SERVICE, ILocaleManager.class);
      addBinderService(binderServices, Context.SAFETY_CENTER_SERVICE, ISafetyCenterManager.class);
      addBinderService(binderServices, Context.STATUS_BAR_SERVICE, IStatusBar.class);
    }
    if (RuntimeEnvironment.getApiLevel() >= UPSIDE_DOWN_CAKE) {
      addBinderService(binderServices, Context.VIRTUAL_DEVICE_SERVICE, IVirtualDeviceManager.class);
      addBinderService(
          binderServices,
          Context.CREDENTIAL_SERVICE,
          ICredentialManager.class,
          BinderType.DELEGATING_PROXY,
          new ShadowCredentialManager.ServiceDelegate());
      addBinderService(
          binderServices, Context.WEARABLE_SENSING_SERVICE, IWearableSensingManager.class);
      addBinderService(
          binderServices,
          Context.GRAMMATICAL_INFLECTION_SERVICE,
          IGrammaticalInflectionManager.class);
    }
    if (RuntimeEnvironment.getApiLevel() >= VANILLA_ICE_CREAM) {
      // TODO: replace strings with references once compiling against V
      addBinderService(
          binderServices,
          "sensitive_content_protection_service" /* Context.SENSITIVE_CONTENT_PROTECTION_SERVICE */,
          "android.view.ISensitiveContentProtectionManager"
          /*ISensitiveContentProtectionManager.class*/ );

      addBinderServiceIfClassExists(
          binderServices,
          "protolog_configuration" /* Context.PROTOLOG_CONFIGURATION_SERVICE, */,
          "com.android.internal.protolog.ProtoLogConfigurationService"
          /* new ProtoLogConfigurationServiceImpl.class */ );

      addBinderService(
          binderServices,
          Context.ON_DEVICE_INTELLIGENCE_SERVICE,
          IOnDeviceIntelligenceManager.class.getName());
      addBinderService(binderServices, Context.DEVICE_STATE_SERVICE, IDeviceStateManager.class);
      addBinderService(
          binderServices,
          ShadowProfilingManager.SERVICE_NAME,
          IProfilingService.class,
          BinderType.DELEGATING_PROXY,
          new ProfilingServiceDelegate());
    }
    if (RuntimeEnvironment.getApiLevel() >= BAKLAVA) {
      addBinderService(
          binderServices, Context.ADVANCED_PROTECTION_SERVICE, IAdvancedProtectionService.class);
      addBinderService(
          binderServices, Context.INTRUSION_DETECTION_SERVICE, IIntrusionDetectionService.class);
      addBinderService(binderServices, Context.SUPERVISION_SERVICE, ISupervisionManager.class);
      addBinderService(
          binderServices,
          Context.AUTHENTICATION_POLICY_SERVICE,
          IAuthenticationPolicyService.class);
      addBinderService(
          binderServices,
          Context.RANGING_SERVICE,
          IRangingAdapter.class,
          BinderType.CONCRETE,
          new FakeRangingAdapter());
      addBinderService(
          binderServices,
          Context.APP_SEARCH_SERVICE,
          IAppSearchManager.class,
          BinderType.CONCRETE,
          new FakeAppSearchManager());
      addBinderService(binderServices, Context.APP_FUNCTION_SERVICE, IAppFunctionManager.class);
    }
    if (RuntimeEnvironment.getApiLevel() >= CINNAMON_BUN) {
      addBinderService(binderServices, "npu", "android.npumanager.INpuManagerService");
      addBinderService(
          binderServices,
          "personal_context",
          "android.service.personalcontext.IPersonalContextManager");
    }
    return binderServices;
  }

  protected static void addBinderService(
      Map<String, BinderService> binderServices, String name, Class<? extends IInterface> clazz) {
    addBinderService(
        binderServices, name, clazz, clazz.getCanonicalName(), BinderType.NULL_PROXY, null);
  }

  private static void addBinderService(
      Map<String, BinderService> binderServices,
      String name,
      Class<? extends IInterface> clazz,
      BinderType proxyType) {
    addBinderService(binderServices, name, clazz, clazz.getCanonicalName(), proxyType, null);
  }

  private static void addBinderService(
      Map<String, BinderService> binderServices, String name, String className) {
    Class<? extends IInterface> clazz;
    try {
      clazz = Class.forName(className).asSubclass(IInterface.class);
    } catch (ClassNotFoundException e) {
      throw new RuntimeException(e);
    }
    addBinderService(binderServices, name, clazz, className, BinderType.NULL_PROXY, null);
  }

  private static void addBinderService(
      Map<String, BinderService> binderServices,
      String name,
      Class<? extends IInterface> clazz,
      BinderType proxyType,
      @Nullable Object delegate) {
    addBinderService(binderServices, name, clazz, clazz.getCanonicalName(), proxyType, delegate);
  }

  private static void addBinderService(
      Map<String, BinderService> binderServices,
      String name,
      Class<? extends IInterface> clazz,
      String className,
      BinderType proxyType,
      @Nullable Object delegate) {
    binderServices.put(name, new BinderService(clazz, className, proxyType, delegate));
  }

  public static void addBinderService(
      String name, Class<? extends IInterface> clazz, IInterface service) {
    binderServices.put(
        name, new BinderService(clazz, clazz.getCanonicalName(), BinderType.CONCRETE, service));
  }

  private static void addBinderServiceIfClassExists(
      Map<String, BinderService> binderServices, String name, String className) {
    Class<? extends IInterface> clazz;
    try {
      clazz = Class.forName(className).asSubclass(IInterface.class);
      addBinderService(binderServices, name, clazz, className, BinderType.NULL_PROXY, null);
    } catch (ClassNotFoundException e) {
      return;
    }
  }

  /**
   * Returns the {@link IBinder} associated with the given system service. If the given service is
   * set to unavailable in {@link #setServiceAvailability}, {@code null} will be returned.
   */
  @Implementation
  protected static IBinder getService(String name) {
    synchronized (ShadowServiceManager.class) {
      if (unavailableServices.contains(name)) {
        return null;
      }
      return getBinderForService(name);
    }
  }

  @Implementation
  protected static void addService(String name, IBinder service) {}

  /**
   * Same as {@link #getService}.
   *
   * <p>The real implementation of {@link #checkService} differs from {@link #getService} in that it
   * is not a blocking call; so it is more likely to return {@code null} in cases where the service
   * isn't available (whereas {@link #getService} will block until it becomes available, until a
   * timeout or error happens).
   */
  @Implementation
  protected static IBinder checkService(String name) {
    synchronized (ShadowServiceManager.class) {
      if (unavailableServices.contains(name)) {
        return null;
      }
      return getBinderForService(name);
    }
  }

  /**
   * Returns the {@link IBinder} associated with the given system service. If the given service is
   * set to unavailable in {@link #setServiceAvailability}, the method will block until the service
   * becomes available or the thread is interrupted.
   */
  @Implementation(minSdk = R)
  protected static synchronized IBinder waitForService(String name) throws InterruptedException {
    while (unavailableServices.contains(name)) {
      // setServiceAvailability notifies on the class, whose monitor this method holds.
      ShadowServiceManager.class.wait();
    }
    return getBinderForService(name);
  }

  /**
   * Returns the {@link IBinder} associated with the given declared system service. If the given
   * service is set to unavailable in {@link #setServiceAvailability}, the method will block until
   * the service becomes available or the thread is interrupted.
   *
   * <p>If the given service is not declared, {@code null} will be returned immediately.
   */
  @Implementation(minSdk = R)
  @Nullable
  protected static synchronized IBinder waitForDeclaredService(String name)
      throws InterruptedException {
    return isDeclared(name) ? waitForService(name) : null;
  }

  /**
   * Returns whether the specified service is declared. Can use {@link #setServiceDeclaredOrNot} to
   * set the declared status of a service.
   */
  @Implementation(minSdk = R)
  protected static synchronized boolean isDeclared(String name) {
    return declaredServices.contains(name);
  }

  @Implementation
  protected static String[] listServices() throws RemoteException {
    return null;
  }

  @Implementation
  protected static void initServiceCache(Map<String, IBinder> cache) {}

  /**
   * Sets the availability of the given system service. If the service is set as unavailable,
   * subsequent calls to {@link Context#getSystemService} for that service will return {@code null}.
   * When a service is set as available, any threads waiting for the service caused by {@link
   * #waitForService(String)} will be notified and woken up.
   *
   * <p>A service is considered available by default.
   */
  public static synchronized void setServiceAvailability(String service, boolean available) {
    if (available) {
      unavailableServices.remove(service);
      ShadowServiceManager.class.notifyAll();
    } else {
      unavailableServices.add(service);
    }
  }

  /**
   * Sets the declared status of the given system service. If the service is set as not declared,
   * subsequent calls to {@link #isDeclared} for that service will return {@code false}.
   *
   * <p>A service is considered not declared by default.
   */
  public static synchronized void setServiceDeclaredOrNot(String name, boolean declared) {
    if (declared) {
      declaredServices.add(name);
    } else {
      declaredServices.remove(name);
    }
  }

  @GuardedBy("ShadowServiceManager.class")
  @Nullable
  private static IBinder getBinderForService(String name) {
    BinderService binderService = binderServices.get(name);
    if (binderService == null) {
      return null;
    }
    return binderService.getBinder();
  }

  @Resetter
  public static synchronized void reset() {
    unavailableServices.clear();
    declaredServices.clear();
    for (BinderService service : binderServices.values()) {
      service.reset();
    }
  }

  /** Fake services that store stateshould implement this to reset their state between tests. */
  interface ResettableService {
    void reset();
  }
}
