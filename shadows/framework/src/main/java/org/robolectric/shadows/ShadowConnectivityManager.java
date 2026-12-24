package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.O;
import static android.os.Build.VERSION_CODES.S;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.app.PendingIntent;
import android.net.ConnectivityManager;
import android.net.ConnectivityManager.OnNetworkActiveListener;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.NetworkRequest;
import android.net.ProxyInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.robolectric.annotation.HiddenApi;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Resetter;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.ForType;

@Implements(ConnectivityManager.class)
public class ShadowConnectivityManager {

  // Package-private for tests.
  static final int NET_ID_WIFI = ConnectivityManager.TYPE_WIFI;
  static final int NET_ID_MOBILE = ConnectivityManager.TYPE_MOBILE;

  private static NetworkInfo activeNetworkInfo;
  private static boolean backgroundDataSetting;
  private static boolean networkCallbacksEnabled = true;
  private static int restrictBackgroundStatus =
      ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED;
  private static int networkPreference = ConnectivityManager.DEFAULT_NETWORK_PREFERENCE;
  private static final Map<Integer, NetworkInfo> networkTypeToNetworkInfo = new HashMap<>();

  private static final Map<ConnectivityManager.NetworkCallback, CallbackRegistration>
      networkCallbacks = new ConcurrentHashMap<>();
  private static final HashSet<PendingIntent> networkCallbackPendingIntents = new HashSet<>();

  // Tracks callbacks that were registered at least once, to distinguish "never registered" from
  // "already unregistered" in strict mode.
  private static final Set<ConnectivityManager.NetworkCallback> historicallyRegisteredCallbacks =
      ConcurrentHashMap.newKeySet();
  private static final Set<PendingIntent> historicallyRegisteredPendingIntents =
      ConcurrentHashMap.newKeySet();

  private static final Map<Integer, Network> netIdToNetwork = new HashMap<>();
  private static final Map<Integer, NetworkInfo> netIdToNetworkInfo = new HashMap<>();
  private static Network processBoundNetwork;
  private static boolean defaultNetworkActive = true;
  private static final HashSet<ConnectivityManager.OnNetworkActiveListener>
      onNetworkActiveListeners = new HashSet<>();
  private static final Map<Network, Boolean> reportedNetworkConnectivity = new HashMap<>();
  private static final Map<Network, NetworkCapabilities> networkCapabilitiesMap = new HashMap<>();
  private static String captivePortalServerUrl = "http://10.0.0.2";
  private static final Map<Network, LinkProperties> linkPropertiesMap = new HashMap<>();
  private static final Map<Network, ProxyInfo> proxyInfoMap = new HashMap<>();
  private static boolean strictUnregistration = false;

  static {
    resetNetworkDefaults();
  }

  private static void resetNetworkDefaults() {
    networkTypeToNetworkInfo.clear();
    NetworkInfo wifi =
        ShadowNetworkInfo.newInstance(
            NetworkInfo.DetailedState.DISCONNECTED, ConnectivityManager.TYPE_WIFI, 0, true, false);
    networkTypeToNetworkInfo.put(ConnectivityManager.TYPE_WIFI, wifi);

    NetworkInfo mobile =
        ShadowNetworkInfo.newInstance(
            NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_MOBILE,
            ConnectivityManager.TYPE_MOBILE_MMS,
            true,
            true);
    networkTypeToNetworkInfo.put(ConnectivityManager.TYPE_MOBILE, mobile);

    activeNetworkInfo = mobile;

    netIdToNetwork.clear();
    netIdToNetwork.put(NET_ID_WIFI, ShadowNetwork.newInstance(NET_ID_WIFI));
    netIdToNetwork.put(NET_ID_MOBILE, ShadowNetwork.newInstance(NET_ID_MOBILE));
    netIdToNetworkInfo.clear();
    netIdToNetworkInfo.put(NET_ID_WIFI, wifi);
    netIdToNetworkInfo.put(NET_ID_MOBILE, mobile);

    NetworkCapabilities wifiNetworkCapabilities = ShadowNetworkCapabilities.newInstance();
    shadowOf(wifiNetworkCapabilities).addTransportType(NetworkCapabilities.TRANSPORT_WIFI);
    NetworkCapabilities mobileNetworkCapabilities = ShadowNetworkCapabilities.newInstance();
    shadowOf(mobileNetworkCapabilities).addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR);

    networkCapabilitiesMap.clear();
    networkCapabilitiesMap.put(netIdToNetwork.get(NET_ID_WIFI), wifiNetworkCapabilities);
    networkCapabilitiesMap.put(netIdToNetwork.get(NET_ID_MOBILE), mobileNetworkCapabilities);

    backgroundDataSetting = false;
    networkCallbacksEnabled = true;
    restrictBackgroundStatus = ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED;
    networkPreference = ConnectivityManager.DEFAULT_NETWORK_PREFERENCE;

    defaultNetworkActive = true;

    networkCallbacks.clear();
    networkCallbackPendingIntents.clear();
    historicallyRegisteredCallbacks.clear();
    historicallyRegisteredPendingIntents.clear();
    onNetworkActiveListeners.clear();
    reportedNetworkConnectivity.clear();
    linkPropertiesMap.clear();
    proxyInfoMap.clear();
    processBoundNetwork = null;
    captivePortalServerUrl = "http://10.0.0.2";
    strictUnregistration = false;
  }

  @Resetter
  public static void reset() {
    resetNetworkDefaults();
  }

  /**
   * Sets whether {@link #setDefaultNetworkActive(boolean)} and {@link
   * #setNetworkCapabilities(Network, NetworkCapabilities)} notify registered {@link
   * ConnectivityManager.NetworkCallback}s.
   */
  public void setNetworkCallbacksEnabled(boolean enabled) {
    networkCallbacksEnabled = enabled;
  }

  public void setStrictUnregistration(boolean strictUnregistration) {
    ShadowConnectivityManager.strictUnregistration = strictUnregistration;
  }

  /**
   * Returns a read-only view of the registered network callbacks. Register and unregister callbacks
   * through {@link ConnectivityManager} instead of modifying this set.
   */
  public Set<ConnectivityManager.NetworkCallback> getNetworkCallbacks() {
    return Collections.unmodifiableSet(networkCallbacks.keySet());
  }

  public Set<PendingIntent> getNetworkCallbackPendingIntents() {
    return networkCallbackPendingIntents;
  }

  /**
   * @return networks and their connectivity status which was reported with {@link
   *     #reportNetworkConnectivity}.
   */
  public Map<Network, Boolean> getReportedNetworkConnectivity() {
    return new HashMap<>(reportedNetworkConnectivity);
  }

  @Implementation
  protected void registerNetworkCallback(
      NetworkRequest request, ConnectivityManager.NetworkCallback networkCallback) {
    registerNetworkCallback(request, networkCallback, null);
  }

  @Implementation(minSdk = O)
  protected void registerNetworkCallback(
      NetworkRequest request,
      ConnectivityManager.NetworkCallback networkCallback,
      Handler handler) {
    networkCallbacks.put(networkCallback, new CallbackRegistration(request, handler));
    historicallyRegisteredCallbacks.add(networkCallback);
  }

  @Implementation
  protected void registerNetworkCallback(NetworkRequest request, PendingIntent pendingIntent) {
    networkCallbackPendingIntents.add(pendingIntent);
    historicallyRegisteredPendingIntents.add(pendingIntent);
  }

  @Implementation
  protected void requestNetwork(
      NetworkRequest request, ConnectivityManager.NetworkCallback networkCallback) {
    registerNetworkCallback(request, networkCallback);
  }

  @Implementation
  protected void requestNetwork(
      NetworkRequest request, ConnectivityManager.NetworkCallback networkCallback, int timeoutMs) {
    registerNetworkCallback(request, networkCallback);
  }

  @Implementation(minSdk = O)
  protected void requestNetwork(
      NetworkRequest request,
      ConnectivityManager.NetworkCallback networkCallback,
      Handler handler) {
    registerNetworkCallback(request, networkCallback, handler);
  }

  @Implementation(minSdk = O)
  protected void requestNetwork(
      NetworkRequest request,
      ConnectivityManager.NetworkCallback networkCallback,
      Handler handler,
      int timeoutMs) {
    registerNetworkCallback(request, networkCallback, handler);
  }

  @Implementation
  protected void registerDefaultNetworkCallback(
      ConnectivityManager.NetworkCallback networkCallback) {
    registerDefaultNetworkCallback(networkCallback, null);
  }

  @Implementation(minSdk = O)
  protected void registerDefaultNetworkCallback(
      ConnectivityManager.NetworkCallback networkCallback, Handler handler) {
    networkCallbacks.put(networkCallback, new CallbackRegistration(null, handler));
    historicallyRegisteredCallbacks.add(networkCallback);
  }

  @Implementation(minSdk = S)
  protected void registerSystemDefaultNetworkCallback(
      ConnectivityManager.NetworkCallback networkCallback, Handler handler) {
    registerDefaultNetworkCallback(networkCallback, handler);
  }

  @Implementation(minSdk = S)
  protected void registerBestMatchingNetworkCallback(
      NetworkRequest request,
      ConnectivityManager.NetworkCallback networkCallback,
      Handler handler) {
    registerNetworkCallback(request, networkCallback, handler);
  }

  @Implementation
  protected void unregisterNetworkCallback(ConnectivityManager.NetworkCallback networkCallback) {
    if (networkCallback == null) {
      throw new IllegalArgumentException("Invalid NetworkCallback");
    }
    if (networkCallbacks.containsKey(networkCallback)) {
      networkCallbacks.remove(networkCallback);
    } else if (strictUnregistration) {
      if (historicallyRegisteredCallbacks.contains(networkCallback)) {
        Log.d("ShadowConnectivityManager", "NetworkCallback was already unregistered");
      } else {
        throw new IllegalArgumentException("NetworkCallback was not registered");
      }
    }
  }

  @Implementation
  protected void unregisterNetworkCallback(PendingIntent pendingIntent) {
    if (pendingIntent == null) {
      throw new IllegalArgumentException("Invalid NetworkCallback");
    }
    if (networkCallbackPendingIntents.contains(pendingIntent)) {
      networkCallbackPendingIntents.remove(pendingIntent);
    } else if (strictUnregistration) {
      if (historicallyRegisteredPendingIntents.contains(pendingIntent)) {
        Log.d("ShadowConnectivityManager", "NetworkCallback was already unregistered");
      } else {
        throw new IllegalArgumentException("NetworkCallback was not registered");
      }
    }
  }

  @Implementation
  protected NetworkInfo getActiveNetworkInfo() {
    return activeNetworkInfo;
  }

  /**
   * @see #setActiveNetworkInfo(NetworkInfo)
   * @see #setNetworkInfo(int, NetworkInfo)
   */
  @Implementation
  protected Network getActiveNetwork() {
    if (defaultNetworkActive && activeNetworkInfo != null) {
      return netIdToNetwork.get(activeNetworkInfo.getType());
    }
    return null;
  }

  /**
   * @see #setActiveNetworkInfo(NetworkInfo)
   * @see #setNetworkInfo(int, NetworkInfo)
   */
  @Implementation
  protected NetworkInfo[] getAllNetworkInfo() {
    // todo(xian): is `defaultNetworkActive` really relevant here?
    if (defaultNetworkActive) {
      return networkTypeToNetworkInfo.values().toArray(new NetworkInfo[0]);
    }
    return null;
  }

  @Implementation
  protected NetworkInfo getNetworkInfo(int networkType) {
    return networkTypeToNetworkInfo.get(networkType);
  }

  @Implementation
  protected NetworkInfo getNetworkInfo(Network network) {
    if (network == null) {
      return null;
    }
    ShadowNetwork shadowNetwork = Shadow.extract(network);
    return netIdToNetworkInfo.get(shadowNetwork.getNetId());
  }

  @Implementation
  protected Network[] getAllNetworks() {
    return netIdToNetwork.values().toArray(new Network[0]);
  }

  @Implementation
  protected boolean getBackgroundDataSetting() {
    return backgroundDataSetting;
  }

  @Implementation
  protected void setNetworkPreference(int preference) {
    networkPreference = preference;
  }

  @Implementation
  protected int getNetworkPreference() {
    return networkPreference;
  }

  /**
   * Counts {@link ConnectivityManager#TYPE_MOBILE} networks as metered. Other types will be
   * considered unmetered.
   *
   * @return true if the active network is metered, otherwise false.
   * @see #setActiveNetworkInfo(NetworkInfo)
   * @see #setDefaultNetworkActive(boolean)
   */
  @Implementation
  protected boolean isActiveNetworkMetered() {
    if (defaultNetworkActive && activeNetworkInfo != null) {
      return activeNetworkInfo.getType() == ConnectivityManager.TYPE_MOBILE;
    } else {
      return false;
    }
  }

  @Implementation
  protected boolean bindProcessToNetwork(Network network) {
    processBoundNetwork = network;
    return true;
  }

  @Implementation
  protected Network getBoundNetworkForProcess() {
    return processBoundNetwork;
  }

  public void setNetworkInfo(int networkType, NetworkInfo networkInfo) {
    networkTypeToNetworkInfo.put(networkType, networkInfo);
  }

  /** Returns the captive portal URL previously set with {@link #setCaptivePortalServerUrl}. */
  @Implementation
  protected String getCaptivePortalServerUrl() {
    return captivePortalServerUrl;
  }

  /**
   * Sets the captive portal URL, which will be returned in {@link #getCaptivePortalServerUrl}.
   *
   * @param captivePortalServerUrl the url of captive portal.
   */
  public void setCaptivePortalServerUrl(String captivePortalServerUrl) {
    ShadowConnectivityManager.captivePortalServerUrl = captivePortalServerUrl;
  }

  @HiddenApi
  @Implementation
  public void setBackgroundDataSetting(boolean b) {
    backgroundDataSetting = b;
  }

  public void setActiveNetworkInfo(NetworkInfo info) {
    activeNetworkInfo = info;
    if (info != null) {
      networkTypeToNetworkInfo.put(info.getType(), info);
      netIdToNetwork.put(info.getType(), ShadowNetwork.newInstance(info.getType()));
      netIdToNetworkInfo.put(info.getType(), info);
    } else {
      networkTypeToNetworkInfo.clear();
      netIdToNetwork.clear();
    }
  }

  /**
   * Adds new {@code network} to the list of all {@link android.net.Network}s.
   *
   * @param network The network.
   * @param networkInfo The network info paired with the {@link android.net.Network}.
   */
  public void addNetwork(Network network, NetworkInfo networkInfo) {
    ShadowNetwork shadowNetwork = Shadow.extract(network);
    int netId = shadowNetwork.getNetId();
    netIdToNetwork.put(netId, network);
    netIdToNetworkInfo.put(netId, networkInfo);
  }

  /**
   * Removes the {@code network} from the list of all {@link android.net.Network}s.
   *
   * @param network The network.
   */
  public void removeNetwork(Network network) {
    ShadowNetwork shadowNetwork = Shadow.extract(network);
    int netId = shadowNetwork.getNetId();
    netIdToNetwork.remove(netId);
    netIdToNetworkInfo.remove(netId);
  }

  /** Clears the list of all {@link android.net.Network}s. */
  public void clearAllNetworks() {
    netIdToNetwork.clear();
    netIdToNetworkInfo.clear();
  }

  /**
   * Sets the active state of the default network.
   *
   * <p>By default this is true and affects the result of {@link
   * ConnectivityManager#isActiveNetworkMetered()}, {@link
   * ConnectivityManager#isDefaultNetworkActive()}, {@link ConnectivityManager#getActiveNetwork()}
   * and {@link ConnectivityManager#getAllNetworkInfo()}.
   *
   * <p>Calling this method with {@code true} after any listeners have been registered with {@link
   * ConnectivityManager#addDefaultNetworkActiveListener(OnNetworkActiveListener)} will result in
   * those listeners being fired.
   *
   * <p>Calling this method after any {@link ConnectivityManager.NetworkCallback} have been
   * registered will result in those callbacks being called unless {@link
   * #setNetworkCallbacksEnabled(boolean)} has been called with a false value.
   *
   * @param isActive The active state of the default network.
   */
  public void setDefaultNetworkActive(boolean isActive) {
    defaultNetworkActive = isActive;
    if (defaultNetworkActive) {
      for (ConnectivityManager.OnNetworkActiveListener l : onNetworkActiveListeners) {
        if (l != null) {
          l.onNetworkActive();
        }
      }
    }

    if (!networkCallbacksEnabled) {
      return;
    }

    NetworkInfo activeNetworkInfo = getActiveNetworkInfo();

    if (activeNetworkInfo == null) {
      return;
    }

    Network defaultNetwork = netIdToNetwork.get(activeNetworkInfo.getType());

    if (defaultNetwork == null) {
      return;
    }

    HashSet<ConnectivityManager.NetworkCallback> stableNetworkCallbacks =
        new HashSet<>(networkCallbacks.keySet());
    for (ConnectivityManager.NetworkCallback c : stableNetworkCallbacks) {
      CallbackRegistration registration = networkCallbacks.get(c);
      if (registration != null) {
        if (defaultNetworkActive) {
          registration.availableNetworks.add(defaultNetwork);
          c.onAvailable(defaultNetwork);
        } else {
          registration.availableNetworks.remove(defaultNetwork);
          c.onLost(defaultNetwork);
        }
      }
    }
  }

  /**
   * @return true by default, or the value specified via {@link #setDefaultNetworkActive(boolean)}
   * @see #setDefaultNetworkActive(boolean)
   */
  @Implementation
  protected boolean isDefaultNetworkActive() {
    return defaultNetworkActive;
  }

  @Implementation
  protected void addDefaultNetworkActiveListener(
      final ConnectivityManager.OnNetworkActiveListener l) {
    onNetworkActiveListeners.add(l);
  }

  @Implementation
  protected void removeDefaultNetworkActiveListener(ConnectivityManager.OnNetworkActiveListener l) {
    if (l == null) {
      throw new IllegalArgumentException("Invalid OnNetworkActiveListener");
    }
    onNetworkActiveListeners.remove(l);
  }

  @Implementation
  protected void reportNetworkConnectivity(Network network, boolean hasConnectivity) {
    reportedNetworkConnectivity.put(network, hasConnectivity);
  }

  /**
   * Gets the network capabilities of a given {@link Network}.
   *
   * @param network The {@link Network} object identifying the network in question.
   * @return The {@link android.net.NetworkCapabilities} for the network.
   * @see #setNetworkCapabilities(Network, NetworkCapabilities)
   */
  @Implementation
  protected NetworkCapabilities getNetworkCapabilities(Network network) {
    return networkCapabilitiesMap.get(network);
  }

  /**
   * Sets network capability and affects the result of {@link
   * ConnectivityManager#getNetworkCapabilities(Network)}
   *
   * <p>Posts changes for matching callbacks to their registered Handler, or the main looper if none
   * was specified. Delivers {@code onAvailable} before the first capability notification. Set
   * {@code robolectric.notifyCapabilityChanges=false} or use {@link
   * #setNetworkCallbacksEnabled(boolean)} to disable these notifications.
   *
   * @param network The {@link Network} object identifying the network in question.
   * @param networkCapabilities The {@link android.net.NetworkCapabilities} for the network.
   */
  public void setNetworkCapabilities(Network network, NetworkCapabilities networkCapabilities) {
    networkCapabilitiesMap.put(network, networkCapabilities);
    if (!networkCallbacksEnabled
        || !Boolean.parseBoolean(System.getProperty("robolectric.notifyCapabilityChanges", "true"))
        || network == null
        || networkCapabilities == null) {
      return;
    }
    NetworkCapabilities capabilities = new NetworkCapabilities(networkCapabilities);
    for (Map.Entry<ConnectivityManager.NetworkCallback, CallbackRegistration> entry :
        new HashMap<>(networkCallbacks).entrySet()) {
      ConnectivityManager.NetworkCallback callback = entry.getKey();
      CallbackRegistration registration = entry.getValue();
      boolean matches = registration.matches(network, capabilities, getActiveNetwork());
      registration.handler.post(() -> {
        if (networkCallbacks.get(callback) != registration) {
          return;
        }
        if (!matches) {
          if (registration.availableNetworks.remove(network)) {
            callback.onLost(network);
          }
          return;
        }
        if (registration.availableNetworks.add(network)) {
          callback.onAvailable(network);
        }
        if (networkCallbacks.get(callback) == registration) {
          callback.onCapabilitiesChanged(network, capabilities);
        }
      });
    }
  }

  private static final class CallbackRegistration {
    final NetworkRequest request;
    final Handler handler;
    final Set<Network> availableNetworks = ConcurrentHashMap.newKeySet();

    CallbackRegistration(NetworkRequest request, Handler handler) {
      this.request = request;
      this.handler = handler != null ? handler : new Handler(Looper.getMainLooper());
    }

    boolean matches(Network network, NetworkCapabilities capabilities, Network activeNetwork) {
      if (request == null) {
        return network.equals(activeNetwork);
      }
      NetworkCapabilities required =
          reflector(NetworkRequestReflector.class, request).getNetworkCapabilities();
      return reflector(NetworkCapabilitiesReflector.class, required)
          .satisfiedByNetworkCapabilities(capabilities);
    }
  }

  @ForType(NetworkRequest.class)
  private interface NetworkRequestReflector {
    @Accessor("networkCapabilities")
    NetworkCapabilities getNetworkCapabilities();
  }

  @ForType(NetworkCapabilities.class)
  private interface NetworkCapabilitiesReflector {
    boolean satisfiedByNetworkCapabilities(NetworkCapabilities capabilities);
  }

  /**
   * Sets the value for enabling/disabling airplane mode
   *
   * @param enable new status for airplane mode
   */
  @Implementation
  protected void setAirplaneMode(boolean enable) {
    ShadowSettings.setAirplaneMode(enable);
  }

  /**
   * @see #setLinkProperties(Network, LinkProperties)
   */
  @Implementation
  protected LinkProperties getLinkProperties(Network network) {
    return linkPropertiesMap.get(network);
  }

  /**
   * Sets the LinkProperties for the given Network.
   *
   * <p>A LinkProperties can be constructed by {@code
   * org.robolectric.util.ReflectionHelpers.callConstructor} in tests.
   */
  public void setLinkProperties(Network network, LinkProperties linkProperties) {
    linkPropertiesMap.put(network, linkProperties);
  }

  /**
   * Gets the RESTRICT_BACKGROUND_STATUS value. Default value is 1
   * (RESTRICT_BACKGROUND_STATUS_DISABLED).
   */
  @Implementation
  protected int getRestrictBackgroundStatus() {
    return restrictBackgroundStatus;
  }

  /** Sets the next return value for {@link ConnectivityManager#getRestrictBackgroundStatus()}. */
  public void setRestrictBackgroundStatus(int status) {
    if (status <= 0 || status >= 4) {
      throw new IllegalArgumentException("Invalid RESTRICT_BACKGROUND_STATUS value.");
    }
    restrictBackgroundStatus = status;
  }

  /**
   * Sets a proxy for a given {@link Network}.
   *
   * @param network The network.
   * @param proxyInfo The proxy info.
   */
  public void setProxyForNetwork(Network network, ProxyInfo proxyInfo) {
    proxyInfoMap.put(network, proxyInfo);
  }

  /**
   * Returns a proxy for a given {@link Network}.
   *
   * <p>In order {@link ConnectivityManager#getDefaultProxy()} to work the default network should be
   * set using {@link ConnectivityManager#bindProcessToNetwork(Network)}.
   */
  @Implementation
  protected ProxyInfo getProxyForNetwork(Network network) {
    return proxyInfoMap.get(network);
  }
}
