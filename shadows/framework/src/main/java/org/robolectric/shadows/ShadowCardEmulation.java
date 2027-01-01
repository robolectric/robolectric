package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.nfc.INfcCardEmulation;
import android.nfc.cardemulation.AidGroup;
import android.nfc.cardemulation.CardEmulation;
import android.nfc.cardemulation.CardEmulation.NfcEventCallback;
import android.nfc.cardemulation.PollingFrame;
import android.provider.Settings;
import com.google.common.collect.HashBasedTable;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Table;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.annotation.Resetter;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.Static;

/** Shadow implementation of {@link CardEmulation}. */
@Implements(CardEmulation.class)
public class ShadowCardEmulation {

  private static final Set<ComponentName> defaultObserveModeEnabledServices = new HashSet<>();
  private static final Map<String, ComponentName> defaultServiceForCategoryMap = new HashMap<>();
  private static ComponentName preferredService = null;
  private static final Map<ComponentName, Map<String, Boolean>>
      pollingLoopPatternFiltersForService = new HashMap<>();
  private static String pollingLoopFilterAllowedCharactersRegex = "[a-fA-F0-9\\?\\.\\*]+";
  private static final Table<ComponentName, String, AidGroup> dynamicAidGroups =
      HashBasedTable.create();

  @RealObject CardEmulation cardEmulation;

  @Implementation
  public boolean isDefaultServiceForCategory(ComponentName service, String category) {
    return service.equals(defaultServiceForCategoryMap.get(category));
  }

  @Implementation
  public boolean setPreferredService(Activity activity, ComponentName service) {
    preferredService = service;
    return true;
  }

  @Implementation
  public boolean unsetPreferredService(Activity activity) {
    preferredService = null;
    return true;
  }

  @Implementation(minSdk = VANILLA_ICE_CREAM)
  protected boolean setShouldDefaultToObserveModeForService(
      ComponentName service, boolean shouldDefaultToObserveMode) {
    if (shouldDefaultToObserveMode) {
      defaultObserveModeEnabledServices.add(service);
    } else {
      defaultObserveModeEnabledServices.remove(service);
    }
    return true;
  }

  /** Registers a polling loop filter for a service and stores if auto transact is enabled. */
  @Implementation(minSdk = VANILLA_ICE_CREAM)
  protected boolean registerPollingLoopPatternFilterForService(
      ComponentName service, String pollingLoopFilter, boolean autoTransact) {
    if (pollingLoopFilter.isEmpty()
        || !pollingLoopFilter.matches(pollingLoopFilterAllowedCharactersRegex)) {
      return false;
    }

    if (pollingLoopPatternFiltersForService.containsKey(service)) {
      pollingLoopPatternFiltersForService.get(service).put(pollingLoopFilter, autoTransact);
    } else {
      Map<String, Boolean> pollingLoopFilters = new HashMap<>();
      pollingLoopFilters.put(pollingLoopFilter, autoTransact);
      pollingLoopPatternFiltersForService.put(service, pollingLoopFilters);
    }
    return true;
  }

  /** Registers a polling loop filter for a service and stores if auto transact is enabled. */
  @Implementation(minSdk = VANILLA_ICE_CREAM)
  protected boolean removePollingLoopPatternFilterForService(
      ComponentName service, String pollingLoopFilter) {
    if (pollingLoopFilter.isEmpty()
        || !pollingLoopFilter.matches(pollingLoopFilterAllowedCharactersRegex)) {
      return false;
    }

    if (pollingLoopPatternFiltersForService.containsKey(service)) {
      pollingLoopPatternFiltersForService.get(service).remove(pollingLoopFilter);
    }
    return true;
  }

  /**
   * Registers the AIDs of a service for a category, replacing the AIDs registered for them before.
   *
   * <p>The AIDs are validated like on a device. Unlike on a device, the service doesn't have to be
   * an installed card emulation service.
   */
  @Implementation
  protected boolean registerAidsForService(
      ComponentName service, String category, List<String> aids) {
    AidGroup aidGroup = new AidGroup(aids, category);
    dynamicAidGroups.put(service, aidGroup.getCategory(), aidGroup);
    return true;
  }

  /**
   * Returns the AIDs registered with {@link #registerAidsForService(ComponentName, String, List)},
   * or {@code null} if there are none.
   */
  @Implementation
  @Nullable
  protected List<String> getAidsForService(ComponentName service, String category) {
    AidGroup aidGroup = dynamicAidGroups.get(service, category);
    return aidGroup == null ? null : ImmutableList.copyOf(aidGroup.getAids());
  }

  /**
   * Removes the AIDs registered with {@link #registerAidsForService(ComponentName, String, List)},
   * and returns whether there were any.
   */
  @Implementation
  protected boolean removeAidsForService(ComponentName service, String category) {
    return dynamicAidGroups.remove(service, category) != null;
  }

  /**
   * Modifies the behavior of {@link #isDefaultServiceForCategory(ComponentName, String)} to return
   * {@code true} for the given inputs.
   */
  public static void setDefaultServiceForCategory(ComponentName service, String category) {
    defaultServiceForCategoryMap.put(category, service);
  }

  /**
   * Utility function that returns the latest {@code ComponentName} captured when calling {@link
   * #setPreferredService(Activity, ComponentName)}.
   */
  @Nullable
  public static ComponentName getPreferredService() {
    return preferredService;
  }

  /**
   * Modifies the behavior of {@code categoryAllowsForegroundPreference(String)} to return the given
   * {@code value} for the {@code CardEmulation.CATEGORY_PAYMENT}.
   */
  public static void setCategoryPaymentAllowsForegroundPreference(boolean value) {
    Settings.Secure.putInt(
        RuntimeEnvironment.getApplication().getContentResolver(),
        Settings.Secure.NFC_PAYMENT_FOREGROUND,
        value ? 1 : 0);
  }

  /**
   * Returns whether the given service has dynamically set observe mode to be enabled by default.
   */
  public static boolean getShouldDefaultToObserveModeForService(ComponentName service) {
    return defaultObserveModeEnabledServices.contains(service);
  }

  /**
   * Utility function that returns the list of polling loop filters and their auto transact status
   * for a given service.
   */
  @Nullable
  public static Map<String, Boolean> getRegisteredPollingLoopPatternFiltersForService(
      ComponentName service) {
    return pollingLoopPatternFiltersForService.get(service);
  }

  /** Utility function that returns the list of currently registered NfcEventCallbacks. */
  // TODO: use NfcEventCallback as key once min compile SDK is 36
  public Map<Object /* CardEmulation.NfcEventCallback */, Executor> getNfcEventCallbackListeners() {
    return reflector(CardEmulationReflector.class, cardEmulation).getNfcEventCallbacks();
  }

  /** Utility function that triggers NfcEventCallback listeners to call onRemoteFieldChanged. */
  public void triggerOnRemoteFieldChanged(boolean isDetected) {
    triggerNfcEventCallback(
        callback -> ((NfcEventCallback) callback).onRemoteFieldChanged(isDetected));
  }

  /** Utility function that triggers NfcEventCallback listeners to call onNfcStateChanged. */
  public void triggerOnNfcStateChanged(int state) {
    triggerNfcEventCallback(callback -> ((NfcEventCallback) callback).onNfcStateChanged(state));
  }

  /** Utility function that triggers NfcEventCallback listeners to call onAidConflictOccurred. */
  public void triggerOnAidConflictOccurred(String aid) {
    triggerNfcEventCallback(callback -> ((NfcEventCallback) callback).onAidConflictOccurred(aid));
  }

  /** Utility function that triggers NfcEventCallback listeners to call OnAidNotRouted. */
  public void triggerOnAidNotRouted(String aid) {
    triggerNfcEventCallback(callback -> ((NfcEventCallback) callback).onAidNotRouted(aid));
  }

  /** Utility function that triggers NfcEventCallback listeners to call onInternalErrorReported. */
  public void triggerOnInternalErrorReported(int error) {
    triggerNfcEventCallback(
        callback -> ((NfcEventCallback) callback).onInternalErrorReported(error));
  }

  /**
   * Utility function that triggers NfcEventCallback listeners to call onPreferredServiceChanged.
   */
  public void triggerOnPreferredServiceChanged(boolean isPreferred) {
    triggerNfcEventCallback(
        callback -> ((NfcEventCallback) callback).onPreferredServiceChanged(isPreferred));
  }

  /**
   * Utility function that triggers NfcEventCallback listeners to call onObserveModeStateChanged.
   */
  public void triggerOnObserveModeStateChanged(boolean isEnabled) {
    triggerNfcEventCallback(
        callback -> ((NfcEventCallback) callback).onObserveModeStateChanged(isEnabled));
  }

  /**
   * Utility function that triggers NfcEventCallback listeners to call
   * onObserveModeDisabledInFirmware.
   */
  public void triggerOnObserveModeDisabledInFirmware(
      @Nullable @ClassName("android.nfc.cardemulation.PollingFrame") Object exitFrame) {
    triggerNfcEventCallback(callback ->
        ((NfcEventCallback) callback).onObserveModeDisabledInFirmware((PollingFrame) exitFrame));
  }

  /**
   * Utility function that triggers NfcEventCallback listeners to call
   * onObserveModeDisabledInFirmware with a null {@link PollingFrame}.
   */
  public void triggerOnObserveModeDisabledInFirmware() {
    triggerOnObserveModeDisabledInFirmware(null);
  }

  /** Utility function that triggers NfcEventCallback listeners to call onOffHostAidSelected. */
  public void triggerOnOffHostAidSelected(String aid, String offHostSecureElement) {
    triggerNfcEventCallback(
        callback -> ((NfcEventCallback) callback).onOffHostAidSelected(aid, offHostSecureElement));
  }

  private void triggerNfcEventCallback(Consumer<Object> callbackConsumer) {
    getNfcEventCallbackListeners()
        .forEach((callbackObj, executor) ->
            executor.execute(() -> callbackConsumer.accept(callbackObj)));
  }

  @Resetter
  public static void reset() {
    defaultObserveModeEnabledServices.clear();
    defaultServiceForCategoryMap.clear();
    preferredService = null;
    pollingLoopPatternFiltersForService.clear();
    dynamicAidGroups.clear();
    CardEmulationReflector reflector = reflector(CardEmulationReflector.class);
    reflector.setIsInitialized(false);
    reflector.setService(null);
    Map<Context, CardEmulation> cardEmus = reflector.getCardEmus();
    if (cardEmus != null) {
      cardEmus.clear();
    }
  }

  @ForType(CardEmulation.class)
  interface CardEmulationReflector {
    @Static
    @Accessor("sIsInitialized")
    void setIsInitialized(boolean isInitialized);

    @Static
    @Accessor("sService")
    void setService(INfcCardEmulation service);

    @Static
    @Accessor("sCardEmus")
    Map<Context, CardEmulation> getCardEmus();

    @Accessor("mNfcEventCallbacks")
    Map<Object, Executor> getNfcEventCallbacks();
  }
}
