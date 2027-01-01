package org.robolectric.shadows;

import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static android.os.Build.VERSION_CODES.TIRAMISU;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.common.collect.ImmutableSet.toImmutableSet;
import static java.util.stream.Collectors.toCollection;
import static org.robolectric.RuntimeEnvironment.getApiLevel;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.Manifest.permission;
import android.app.ActivityThread;
import android.companion.AssociationInfo;
import android.companion.AssociationRequest;
import android.companion.CompanionDeviceManager;
import android.companion.DeviceNotAssociatedException;
import android.companion.ObservingDevicePresenceRequest;
import android.content.ComponentName;
import android.net.MacAddress;
import android.os.Build.VERSION_CODES;
import android.os.Handler;
import com.google.auto.value.AutoValue;
import com.google.common.base.Ascii;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.common.primitives.Ints;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.reflector.ForType;

/** Shadow for CompanionDeviceManager. */
@Implements(value = CompanionDeviceManager.class, minSdk = VERSION_CODES.O)
public class ShadowCompanionDeviceManager {

  private final Set<RoboAssociationInfo> associations = new LinkedHashSet<>();
  private final Set<Integer> observingAssociationsIds = new HashSet<>();
  private final Set<String> observingDeviceAddresses = new HashSet<>();
  private final Set<ComponentName> hasNotificationAccess = new HashSet<>();
  private final Set<Integer> specifiedRemovableIds = new HashSet<>();
  private final Map<Integer, InputStream> attachedInputStreams = new ConcurrentHashMap<>();
  private final Map<Integer, OutputStream> attachedOutputStreams = new ConcurrentHashMap<>();
  private final Map<Integer, RuntimeException> attachSystemDataTransportExceptions =
      new ConcurrentHashMap<>();
  private final Map<Integer, RuntimeException> detachSystemDataTransportExceptions =
      new ConcurrentHashMap<>();
  private final List<MessageListenerRecord> messageListenerRecords = new ArrayList<>();
  private final Map<String, ListenerHolder> listeners = new HashMap<>();
  private final Set<RequestedAction> requestedActions = new HashSet<>();
  private final List<NotifiedActionResult> notifiedActionResults = new CopyOnWriteArrayList<>();

  /**
   * The association info assigned to the current device. This should be accessed indirectly via
   * {@link #getCurrentAssociation()}, which provides a fallback lazily.
   */
  @Nullable private AssociationInfo selfAssociationInfo;

  private final Map<Integer, Integer> systemDataSyncFlags = new ConcurrentHashMap<>();
  private int lastRemoveBondAssociationId = -1;
  private ComponentName lastRequestedNotificationAccess;
  private AssociationRequest lastAssociationRequest;
  private MacAddress lastSystemApiAssociationMacAddress;
  private CompanionDeviceManager.Callback lastAssociationCallback;
  private String lastObservingDevicePresenceDeviceAddress;
  private String lastStoppedObservingDevicePresenceDeviceAddress;
  private int lastObservingDevicePresenceRequestAssociationId = -1;

  private static final int DEFAULT_SYSTEMDATASYNCFLAGS = -1;

  @Implementation
  protected List<String> getAssociations() {
    return associations.stream()
        .map(RoboAssociationInfo::deviceMacAddress)
        .filter(Objects::nonNull)
        .collect(toImmutableList());
  }

  public void addAssociation(String deviceMacAddress) {
    associations.add(RoboAssociationInfo.builder().setDeviceMacAddress(deviceMacAddress).build());
  }

  public void addAssociation(AssociationInfo info) {
    associations.add(createShadowAssociationInfo(info));
  }

  /** Clears all associations. */
  public void clearAssociations() {
    associations.clear();
    observingDeviceAddresses.clear();
    observingAssociationsIds.clear();
    notifiedActionResults.clear();
  }

  /** Sets the trusted status of an association. */
  public void setAssociationTrusted(int id, boolean isTrusted) {
    Set<RoboAssociationInfo> updated = new LinkedHashSet<>();
    for (RoboAssociationInfo info : associations) {
      if (info.id() == id) {
        updated.add(info.toBuilder().setIsTrusted(isTrusted).build());
      } else {
        updated.add(info);
      }
    }
    associations.clear();
    associations.addAll(updated);
  }

  @Implementation
  protected void disassociate(String deviceMacAddress) {
    RoboAssociationInfo associationInfo =
        associations.stream()
            .filter(association ->
                Ascii.equalsIgnoreCase(deviceMacAddress, association.deviceMacAddress()))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Association does not exist"));
    associations.remove(associationInfo);
    observingDeviceAddresses.removeIf(address -> Ascii.equalsIgnoreCase(address, deviceMacAddress));
    observingAssociationsIds.remove(associationInfo.id());
  }

  @Implementation(minSdk = VERSION_CODES.TIRAMISU)
  protected void disassociate(int associationId) {
    RoboAssociationInfo associationInfo =
        associations.stream()
            .filter(association -> associationId == association.id())
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Association does not exist"));
    associations.remove(associationInfo);
    observingAssociationsIds.remove(associationId);
    if (associationInfo.deviceMacAddress() != null) {
      observingDeviceAddresses.removeIf(
          address -> Ascii.equalsIgnoreCase(address, associationInfo.deviceMacAddress()));
    }
  }

  @Implementation
  protected boolean hasNotificationAccess(ComponentName component) {
    checkHasAssociation();
    return hasNotificationAccess.contains(component);
  }

  public void setNotificationAccess(ComponentName component, boolean hasAccess) {
    if (hasAccess) {
      hasNotificationAccess.add(component);
    } else {
      hasNotificationAccess.remove(component);
    }
  }

  @Implementation
  protected void requestNotificationAccess(ComponentName component) {
    checkHasAssociation();
    lastRequestedNotificationAccess = component;
  }

  @Implementation
  protected void associate(
      AssociationRequest request, CompanionDeviceManager.Callback callback, Handler handler) {
    lastAssociationRequest = request;
    lastAssociationCallback = callback;
  }

  @Implementation(minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  protected void attachSystemDataTransport(
      int associationId, InputStream inputStream, OutputStream outputStream) {
    RuntimeException exception = attachSystemDataTransportExceptions.get(associationId);
    if (exception != null) {
      throw exception;
    }
    attachedInputStreams.put(associationId, inputStream);
    attachedOutputStreams.put(associationId, outputStream);
  }

  /** Sets an exception to be thrown when attachSystemDataTransport is called for associationId. */
  public void setAttachSystemDataTransportException(
      int associationId, @Nullable RuntimeException exception) {
    if (exception == null) {
      attachSystemDataTransportExceptions.remove(associationId);
    } else {
      attachSystemDataTransportExceptions.put(associationId, exception);
    }
  }

  @Implementation(minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  protected void detachSystemDataTransport(int associationId) {
    RuntimeException exception = detachSystemDataTransportExceptions.get(associationId);
    if (exception != null) {
      throw exception;
    }
    attachedInputStreams.remove(associationId);
    attachedOutputStreams.remove(associationId);
  }

  /** Sets an exception to be thrown when detachSystemDataTransport is called for associationId. */
  public void setDetachSystemDataTransportException(
      int associationId, @Nullable RuntimeException exception) {
    if (exception == null) {
      detachSystemDataTransportExceptions.remove(associationId);
    } else {
      detachSystemDataTransportExceptions.put(associationId, exception);
    }
  }

  @Implementation(minSdk = VERSION_CODES.TIRAMISU)
  protected void associate(
      AssociationRequest request, Executor executor, CompanionDeviceManager.Callback callback) {
    associate(request, callback, /* handler= */ null);
  }

  @Implementation(minSdk = VERSION_CODES.TIRAMISU)
  protected void associate(String packageName, MacAddress macAddress, byte[] certificate) {
    lastSystemApiAssociationMacAddress = macAddress;
    if (!checkPermission(permission.ASSOCIATE_COMPANION_DEVICES)) {
      throw new SecurityException("Permission ASSOCIATE_COMPANION_DEVICES not granted");
    }
    if (!RuntimeEnvironment.getApplication().getPackageName().equals(packageName)) {
      throw new SecurityException("Calling application package does not equal packageName");
    }
    if (certificate == null) {
      // Check the null case for now as {@link PackageManager#hasSigningCertificate} is not yet
      // supported.
      throw new SecurityException("Certificate is null");
    }
    associations.add(
        RoboAssociationInfo.builder().setDeviceMacAddress(macAddress.toString()).build());
  }

  @Implementation(minSdk = VERSION_CODES.S)
  protected void startObservingDevicePresence(String deviceAddress) {
    lastObservingDevicePresenceDeviceAddress = deviceAddress;
    for (RoboAssociationInfo association : associations) {
      if (association.deviceMacAddress() != null
          && Ascii.equalsIgnoreCase(deviceAddress, association.deviceMacAddress())) {
        observingDeviceAddresses.add(deviceAddress);
        return;
      }
    }
    throw new DeviceNotAssociatedException("Association does not exist");
  }

  @Implementation(minSdk = VERSION_CODES.BAKLAVA)
  protected void startObservingDevicePresence(ObservingDevicePresenceRequest request) {
    Objects.requireNonNull(request, "ObservingDevicePresenceRequest cannot be null");
    int associationId = request.getAssociationId();
    lastObservingDevicePresenceRequestAssociationId = associationId;
    for (RoboAssociationInfo association : associations) {
      if (associationId == association.id()) {
        observingAssociationsIds.add(associationId);
        return;
      }
    }
  }

  @Implementation(minSdk = VERSION_CODES.S)
  protected void stopObservingDevicePresence(String deviceAddress) {
    lastStoppedObservingDevicePresenceDeviceAddress = deviceAddress;
    for (RoboAssociationInfo association : associations) {
      if (association.deviceMacAddress() != null
          && Ascii.equalsIgnoreCase(deviceAddress, association.deviceMacAddress())) {
        observingDeviceAddresses.removeIf(
            observingAddress -> Ascii.equalsIgnoreCase(observingAddress, deviceAddress));
        return;
      }
    }
    throw new DeviceNotAssociatedException("Association does not exist");
  }

  @Implementation(minSdk = VERSION_CODES.BAKLAVA)
  protected void stopObservingDevicePresence(ObservingDevicePresenceRequest request) {
    Objects.requireNonNull(request, "ObservingDevicePresenceRequest cannot be null");
    int associationId = request.getAssociationId();
    observingAssociationsIds.remove(associationId);
  }

  /**
   * Returns the associationId from the request passed to {@code
   * CompanionDeviceManager#startObservingDevicePresence(ObservingDevicePresenceRequest)}.
   */
  public int getLastObservingDevicePresenceRequestAssociationId() {
    return lastObservingDevicePresenceRequestAssociationId;
  }

  @Implementation(minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  protected void enableSystemDataSyncForTypes(int associationId, int flags) {
    checkAssociationOwnership(getAssociationOrThrow(associationId));
    systemDataSyncFlags.put(
        associationId, systemDataSyncFlags.getOrDefault(associationId, 0) | flags);
  }

  @Implementation(minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  protected void disableSystemDataSyncForTypes(int associationId, int flags) {
    checkAssociationOwnership(getAssociationOrThrow(associationId));
    systemDataSyncFlags.put(
        associationId, systemDataSyncFlags.getOrDefault(associationId, 0) & ~flags);
  }

  /**
   * This method will return the last {@link AssociationRequest} passed to {@code
   * CompanionDeviceManager#associate(AssociationRequest, CompanionDeviceManager.Callback, Handler)}
   * or {@code CompanionDeviceManager#associate(AssociationRequest, Executor,
   * CompanionDeviceManager.Callback, Handler)}.
   *
   * <p>Note that the value returned is only changed when calling {@code associate} and will be set
   * if that method throws an exception. Moreover, this value will unchanged if disassociate is
   * called.
   */
  public AssociationRequest getLastAssociationRequest() {
    return lastAssociationRequest;
  }

  /**
   * This method will return the last input stream passed to {@code
   * CompanionDeviceManager#attachSystemDataTransport(int, InputStream, OutputStream)}. for the
   * given association, or null if no such association exists.
   */
  public InputStream getAttachedInputStream(int associationId) {
    return attachedInputStreams.get(associationId);
  }

  /**
   * This method will return the last output stream passed to {@code
   * CompanionDeviceManager#attachSystemDataTransport(int, InputStream, OutputStream)}. for the
   * given association, or null if no such association exists.
   */
  public OutputStream getAttachedOutputStream(int associationId) {
    return attachedOutputStreams.get(associationId);
  }

  /**
   * This method will return the last {@link CompanionDeviceManager.Callback} passed to {@code
   * CompanionDeviceManager#associate(AssociationRequest, CompanionDeviceManager.Callback, Handler)}
   * or {@code CompanionDeviceManager#associate(AssociationRequest, Executor,
   * CompanionDeviceManager.Callback, Handler)}.
   *
   * <p>Note that the value returned is only changed when calling {@code associate} and will be set
   * if that method throws an exception. Moreover, this value will unchanged if disassociate is
   * called.
   */
  public CompanionDeviceManager.Callback getLastAssociationCallback() {
    return lastAssociationCallback;
  }

  /**
   * If an association is set, this method will return the last {@link ComponentName} passed to
   * {@code CompanionDeviceManager#requestNotificationAccess(ComponentName)}.
   */
  public ComponentName getLastRequestedNotificationAccess() {
    return lastRequestedNotificationAccess;
  }

  /**
   * Returns the last {@link MacAddress} passed to systemApi {@code associate}.
   *
   * <p>Note that the value returned is only changed when calling {@code associate} and will be set
   * if that method throws an exception. Moreover, this value will unchanged if disassociate is
   * called.
   */
  public MacAddress getLastSystemApiAssociationMacAddress() {
    return lastSystemApiAssociationMacAddress;
  }

  /**
   * Returns the last device address passed to {@link
   * CompanionDeviceManager#startObservingDevicePresence(String)}.
   *
   * <p>Note that the value returned is only changed when calling {@link
   * CompanionDeviceManager#startObservingDevicePresence(String)} and will still be set in the event
   * that this method throws an exception. Moreover, this value will unchanged if disassociate is
   * called.
   */
  public String getLastObservingDevicePresenceDeviceAddress() {
    return lastObservingDevicePresenceDeviceAddress;
  }

  /**
   * Returns the last device address passed to {@link
   * CompanionDeviceManager#stopObservingDevicePresence(String)}.
   *
   * <p>Note that the value returned is only changed when calling {@link
   * CompanionDeviceManager#stopObservingDevicePresence(String)} and will still be set in the event
   * that this method throws an exception. Moreover, this value will unchanged if disassociate is
   * called.
   */
  public String getLastStoppedObservingDevicePresenceDeviceAddress() {
    return lastStoppedObservingDevicePresenceDeviceAddress;
  }

  /**
   * Returns the system data sync flags configured via {@code
   * CompanionDeviceManager#enableSystemDataSyncForTypes(int, int)} and {@code
   * CompanionDeviceManager#disableSystemDataSyncForTypes(int, int)} for the given association, or 0
   * if none are set.
   */
  public int getSystemDataSyncFlags(int associationId) {
    return systemDataSyncFlags.getOrDefault(associationId, 0);
  }

  private void checkHasAssociation() {
    if (associations.isEmpty()) {
      throw new IllegalStateException("App must have an association before calling this API");
    }
  }

  @Implementation(minSdk = VERSION_CODES.TIRAMISU)
  protected List<AssociationInfo> getMyAssociations() {
    return getAssociationInfos();
  }

  @Implementation(minSdk = VERSION_CODES.TIRAMISU)
  protected List<AssociationInfo> getAllAssociations() {
    return getAssociationInfos();
  }

  protected List<AssociationInfo> getAssociationInfos() {
    return this.associations.stream()
        .map(ShadowCompanionDeviceManager::createAssociationInfo)
        .collect(toCollection(ArrayList::new));
  }

  /**
   * Returns true if the given associationId is being observed for device presence.
   *
   * @param associationId the associationId to check
   * @return true if the given associationId is being observed for device presence, false otherwise
   */
  public boolean isObservingDevicePresence(int associationId) {
    return observingAssociationsIds.contains(associationId);
  }

  /**
   * Returns true if the given device address is being observed for device presence.
   *
   * @param address the device MAC address to check
   * @return true if the given device address is being observed for device presence, false otherwise
   */
  public boolean isObservingDevicePresence(String address) {
    return observingDeviceAddresses.stream()
        .anyMatch(observingAddress -> Ascii.equalsIgnoreCase(observingAddress, address));
  }

  /** Returns an immutable set of device addresses currently being observed for device presence. */
  public ImmutableSet<String> getObservedDeviceAddresses() {
    return ImmutableSet.copyOf(observingDeviceAddresses);
  }

  /** Returns an immutable set of association IDs currently being observed for device presence. */
  public ImmutableSet<Integer> getObservedAssociationIds() {
    return ImmutableSet.copyOf(observingAssociationsIds);
  }

  /**
   * Specify that a given association should return True (i.e. removeBond successful) when
   * removeBond is called for it.
   */
  public void markAssociationBondRemovable(int associationId) {
    specifiedRemovableIds.add(associationId);
  }

  /**
   * Specify that a given association should return False (i.e. removeBond failed) when removeBond
   * is called for it.
   */
  public void markAssociationBondNotRemovable(int associationId) {
    specifiedRemovableIds.remove(associationId);
  }

  /** Get the last associationId removeBond was called with, regardless of success. */
  public int getLastRemoveBondAssociationId() {
    return lastRemoveBondAssociationId;
  }

  /**
   * Handle any attempt to removeBond through CDM. Does not actually remove the underlying BT bond,
   * but records the method call and association ID it was called with, and returns true if the user
   * specified that this ID was removable, or false if not or there is no association for the
   * device.
   *
   * @param associationId - id of association to attempt removal for.
   * @return true if value was set previously by user, false otherwise.
   */
  @Implementation(minSdk = BAKLAVA)
  protected boolean removeBond(int associationId) {
    lastRemoveBondAssociationId = associationId;
    Optional<RoboAssociationInfo> association =
        this.associations.stream().filter(info -> info.id() == associationId).findFirst();
    if (association.isEmpty()) {
      return false;
    }
    return specifiedRemovableIds.contains(associationId);
  }

  /**
   * Sets the current association info for the current device.
   *
   * <p>Any listener registered with {@link #addOnMessageReceivedListener(Executor, int,
   * BiConsumer)} after this call is eligible for invocation via {@link #sendMessage(int, byte[],
   * int[])} calls referencing the same association ID in {@link #selfAssociationInfo}.
   */
  public final void setSelfAssociationInfo(AssociationInfo selfAssociationInfo) {
    this.selfAssociationInfo = selfAssociationInfo;
  }

  /**
   * Loads the association info for the current device lazily, since building AssociationInfo is
   * unsupported in older API levels.
   */
  private AssociationInfo getCurrentAssociation() {
    return selfAssociationInfo != null
        ? selfAssociationInfo
        : createAssociationInfo(RoboAssociationInfo.builder().setDisplayName("self").build());
  }

  /**
   * This method will return the registered listeners passed to {@code
   * CompanionDeviceManager#addOnMessageReceivedListener(Executor, int, BiConsumer)} for the given
   * {@code messageType}.
   */
  public ImmutableSet<BiConsumer<Integer, byte[]>> getMessageReceivedListeners(int messageType) {
    return messageListenerRecords.stream()
        .filter(record -> record.messageType == messageType)
        .map(record -> record.listener)
        .collect(toImmutableSet());
  }

  @Implementation(minSdk = VERSION_CODES.VANILLA_ICE_CREAM)
  protected void addOnMessageReceivedListener(
      Executor executor, int messageType, BiConsumer<Integer, byte[]> listener) {
    int receiverAssociationId = getCurrentAssociation().getId();
    messageListenerRecords.add(
        new MessageListenerRecord(receiverAssociationId, messageType, listener, executor));
  }

  @Implementation(minSdk = VERSION_CODES.VANILLA_ICE_CREAM)
  protected void removeOnMessageReceivedListener(
      int messageType, BiConsumer<Integer, byte[]> listener) {
    // This performs a linear search for the sake of implementation simplicity, since performance is
    // usually not critical in Robolectric tests.
    messageListenerRecords.removeIf(
        record -> record.messageType == messageType && record.listener.equals(listener));
  }

  @Implementation(minSdk = VERSION_CODES.VANILLA_ICE_CREAM)
  protected void sendMessage(int messageType, byte[] data, int[] associationIds) {
    int senderId = getCurrentAssociation().getId();

    // This performs a linear search for the sake of implementation simplicity, since performance is
    // usually not critical in Robolectric tests.
    messageListenerRecords.stream()
        .filter(record ->
            record.messageType == messageType
                && Ints.contains(associationIds, record.receiverAssociationId))
        .forEach(record -> record.executor.execute(() -> record.listener.accept(senderId, data)));
  }

  /** Convert {@link RoboAssociationInfo} to actual {@link AssociationInfo}. */
  private static AssociationInfo createAssociationInfo(RoboAssociationInfo info) {
    AssociationInfoBuilder aiBuilder =
        AssociationInfoBuilder.newBuilder()
            .setId(info.id())
            .setUserId(info.userId())
            .setPackageName(info.packageName())
            .setDeviceMacAddress(info.deviceMacAddress())
            .setDisplayName(info.displayName())
            .setDeviceProfile(info.deviceProfile())
            .setAssociatedDevice(info.associatedDevice())
            .setSelfManaged(info.selfManaged())
            .setNotifyOnDeviceNearby(info.notifyOnDeviceNearby())
            .setApprovedMs(info.timeApprovedMs())
            .setLastTimeConnectedMs(info.lastTimeConnectedMs());

    if (getApiLevel() == VANILLA_ICE_CREAM) {
      aiBuilder.setTag(info.tag());
    }
    aiBuilder.setAssociatedDevice(info.associatedDevice());
    aiBuilder.setSystemDataSyncFlags(info.systemDataSyncFlags());
    aiBuilder.setRevoked(info.revoked());
    aiBuilder.setIsTrusted(info.isTrusted());
    return aiBuilder.build();
  }

  private static RoboAssociationInfo createShadowAssociationInfo(AssociationInfo info) {
    Object associatedDevice = null;
    int systemDataSyncFlags = DEFAULT_SYSTEMDATASYNCFLAGS;
    boolean revoked = false;
    String tag = "";
    boolean isTrusted = false;
    if (getApiLevel() > TIRAMISU) {
      associatedDevice = reflector(AssociationInfoReflector.class, info).getAssociatedDevice();
      systemDataSyncFlags =
          reflector(AssociationInfoReflector.class, info).getSystemDataSyncFlags();
      revoked = reflector(AssociationInfoReflector.class, info).isRevoked();
    }
    if (getApiLevel() == VANILLA_ICE_CREAM) {
      tag = reflector(AssociationInfoReflector.class, info).getTag();
    }
    if (getApiLevel() > CINNAMON_BUN) {
      if (ReflectionHelpers.hasMethod(AssociationInfo.class, "isTrusted")) {
        isTrusted = reflector(AssociationInfoReflector.class, info).isTrusted();
      }
    }
    return RoboAssociationInfo.create(
        info.getId(),
        info.getUserId(),
        info.getPackageName(),
        tag,
        info.getDeviceMacAddress() == null ? null : info.getDeviceMacAddress().toString(),
        info.getDisplayName(),
        info.getDeviceProfile(),
        associatedDevice,
        info.isSelfManaged(),
        info.isNotifyOnDeviceNearby(),
        revoked,
        info.getTimeApprovedMs(),
        // return value of getLastTimeConnectedMs changed from a long to a Long
        ReflectionHelpers.callInstanceMethod(info, "getLastTimeConnectedMs"),
        systemDataSyncFlags,
        isTrusted);
  }

  private static boolean checkPermission(String permission) {
    ActivityThread activityThread = (ActivityThread) RuntimeEnvironment.getActivityThread();
    ShadowInstrumentation shadowInstrumentation =
        Shadow.extract(activityThread.getInstrumentation());
    return shadowInstrumentation.checkPermission(
            permission, android.os.Process.myPid(), android.os.Process.myUid())
        == PERMISSION_GRANTED;
  }

  private RoboAssociationInfo getAssociationOrThrow(int associationId) {
    return associations.stream()
        .filter(info -> associationId == info.id())
        .findFirst()
        .orElseThrow(() ->
            new IllegalArgumentException(
                "Association with id " + associationId + " does not exist."));
  }

  private static void checkAssociationOwnership(RoboAssociationInfo association) {
    String callingPackage = RuntimeEnvironment.getApplication().getPackageName();
    if (association.packageName() != null && !association.packageName().equals(callingPackage)) {
      throw new SecurityException(
          "Association with id "
              + association.id()
              + " does not belong to package "
              + callingPackage);
    }
  }

  @Implementation(minSdk = CINNAMON_BUN)
  protected List<AssociationInfo> getTrustedAssociations() {
    return getAssociationInfos();
  }

  @Implementation(minSdk = CINNAMON_BUN)
  protected boolean isSystemDataTransportAttached(int associationId) {
    RoboAssociationInfo association = getAssociationOrThrow(associationId);
    if (!(association.isTrusted()
        && checkPermission("android.permission.ACCESS_COMPANION_MESSAGE_PCC"))) {
      checkAssociationOwnership(association);
    }
    return getAttachedInputStream(associationId) != null
        && getAttachedOutputStream(associationId) != null;
  }

  @Implementation(minSdk = CINNAMON_BUN)
  protected void requestAction(
      @ClassName("android.companion.ActionRequest") Object request,
      String serviceName,
      int[] associationIds) {
    int action = reflector(ActionRequestReflector.class, request).getAction();
    for (int associationId : associationIds) {
      requestedActions.add(RequestedAction.create(serviceName, associationId, action));
    }
  }

  @Implementation(minSdk = CINNAMON_BUN)
  protected void setOnActionResultListener(
      int[] associationIds,
      String serviceName,
      Executor executor,
      BiConsumer<Integer, Object> listener) {
    listeners.put(
        serviceName,
        ListenerHolder.create(
            Arrays.stream(associationIds).boxed().collect(toImmutableSet()), executor, listener));
  }

  @Implementation(minSdk = CINNAMON_BUN)
  protected void clearOnActionResultListener(String serviceName) {
    listeners.remove(serviceName);
  }

  @Implementation(minSdk = CINNAMON_BUN)
  protected void notifyActionResult(
      int associationId, @ClassName("android.companion.ActionResult") Object result) {
    checkAssociationOwnership(getAssociationOrThrow(associationId));
    notifiedActionResults.add(NotifiedActionResult.create(associationId, result));
    requestedActions.stream()
        .filter(request -> request.isInterested(associationId, result))
        .map(RequestedAction::serviceName)
        .distinct()
        .map(serviceName -> listeners.get(serviceName))
        .filter(listener -> listener != null && listener.isInterested(associationId))
        .forEach(listener -> listener.notifyActionResult(associationId, result));
  }

  /** Returns all action results notified via {@link CompanionDeviceManager#notifyActionResult}. */
  public ImmutableList<Object> getNotifiedActionResults() {
    return notifiedActionResults.stream()
        .map(NotifiedActionResult::result)
        .collect(toImmutableList());
  }

  /**
   * Returns all action results notified via {@link CompanionDeviceManager#notifyActionResult} for
   * the given association ID.
   */
  public ImmutableList<Object> getNotifiedActionResults(int associationId) {
    return notifiedActionResults.stream()
        .filter(record -> record.associationId() == associationId)
        .map(NotifiedActionResult::result)
        .collect(toImmutableList());
  }

  /** Clears all recorded notified action results. */
  public void clearNotifiedActionResults() {
    notifiedActionResults.clear();
  }

  private static final class MessageListenerRecord {
    private final int receiverAssociationId;
    private final int messageType;
    private final BiConsumer<Integer, byte[]> listener;
    private final Executor executor;

    MessageListenerRecord(
        int receiverAssociationId,
        int messageType,
        BiConsumer<Integer, byte[]> listener,
        Executor executor) {
      this.receiverAssociationId = receiverAssociationId;
      this.messageType = messageType;
      this.listener = listener;
      this.executor = executor;
    }
  }

  /** A listener holder than emulates the behavior of the real implementation. */
  @AutoValue
  abstract static class ListenerHolder {
    abstract ImmutableSet<Integer> associationIds();

    abstract Executor executor();

    abstract BiConsumer<Integer, Object> listener();

    static ListenerHolder create(
        ImmutableSet<Integer> associationIds,
        Executor executor,
        BiConsumer<Integer, Object> listener) {
      return new AutoValue_ShadowCompanionDeviceManager_ListenerHolder(
          associationIds, executor, listener);
    }

    boolean isInterested(int associationId) {
      return associationIds().contains(associationId);
    }

    void notifyActionResult(int associationId, Object result) {
      executor().execute(() -> listener().accept(associationId, result));
    }
  }

  /** A requested action that emulates the behavior of the real implementation. */
  @AutoValue
  abstract static class RequestedAction {
    abstract String serviceName();

    abstract int requestedAssociationId();

    abstract int action();

    static RequestedAction create(String serviceName, int requestedAssociationId, int action) {
      return new AutoValue_ShadowCompanionDeviceManager_RequestedAction(
          serviceName, requestedAssociationId, action);
    }

    boolean isInterested(int associationId, /* ActionResult */ Object result) {
      int resultAction = reflector(ActionResultReflector.class, result).getAction();
      return requestedAssociationId() == associationId && action() == resultAction;
    }
  }

  /** A notified action result recorded by the shadow. */
  @AutoValue
  abstract static class NotifiedActionResult {
    abstract int associationId();

    abstract Object result();

    static NotifiedActionResult create(int associationId, Object result) {
      return new AutoValue_ShadowCompanionDeviceManager_NotifiedActionResult(associationId, result);
    }
  }

  /**
   * This is a copy of frameworks/base/core/java/android/companion/AssociationInfo.java to store
   * full AssociationInfo data without breaking existing Android test dependencies.
   */
  @AutoValue
  abstract static class RoboAssociationInfo {
    public abstract int id();

    public abstract int userId();

    @Nullable
    public abstract String packageName();

    @Nullable
    public abstract String tag();

    @Nullable
    public abstract String deviceMacAddress();

    @Nullable
    public abstract CharSequence displayName();

    @Nullable
    public abstract String deviceProfile();

    @Nullable
    public abstract Object associatedDevice();

    public abstract boolean selfManaged();

    public abstract boolean notifyOnDeviceNearby();

    public abstract boolean revoked();

    public abstract long timeApprovedMs();

    public abstract long lastTimeConnectedMs();

    public abstract int systemDataSyncFlags();

    public abstract boolean isTrusted();

    public abstract Builder toBuilder();

    public static Builder builder() {
      return new AutoValue_ShadowCompanionDeviceManager_RoboAssociationInfo.Builder()
          .setId(1)
          .setUserId(1)
          .setSelfManaged(false)
          .setNotifyOnDeviceNearby(false)
          .setRevoked(false)
          .setAssociatedDevice(null)
          .setTimeApprovedMs(0)
          .setLastTimeConnectedMs(0L)
          .setSystemDataSyncFlags(DEFAULT_SYSTEMDATASYNCFLAGS)
          .setIsTrusted(false);
    }

    public static RoboAssociationInfo create(
        int id,
        int userId,
        String packageName,
        String tag,
        String deviceMacAddress,
        CharSequence displayName,
        String deviceProfile,
        Object associatedDevice,
        boolean selfManaged,
        boolean notifyOnDeviceNearby,
        boolean revoked,
        long timeApprovedMs,
        long lastTimeConnectedMs,
        int systemDataSyncFlags,
        boolean isTrusted) {
      return RoboAssociationInfo.builder()
          .setId(id)
          .setUserId(userId)
          .setPackageName(packageName)
          .setTag(tag)
          .setDeviceMacAddress(deviceMacAddress)
          .setDisplayName(displayName)
          .setDeviceProfile(deviceProfile)
          .setAssociatedDevice(associatedDevice)
          .setSelfManaged(selfManaged)
          .setNotifyOnDeviceNearby(notifyOnDeviceNearby)
          .setTimeApprovedMs(timeApprovedMs)
          .setRevoked(revoked)
          .setLastTimeConnectedMs(lastTimeConnectedMs)
          .setSystemDataSyncFlags(systemDataSyncFlags)
          .setIsTrusted(isTrusted)
          .build();
    }

    /** Builder for {@link AssociationInfo}. */
    @AutoValue.Builder
    public abstract static class Builder {
      public abstract Builder setId(int id);

      public abstract Builder setUserId(int userId);

      public abstract Builder setPackageName(String packageName);

      public abstract Builder setTag(String tag);

      public abstract Builder setDeviceMacAddress(String deviceMacAddress);

      public abstract Builder setDisplayName(CharSequence displayName);

      public abstract Builder setDeviceProfile(String deviceProfile);

      public abstract Builder setSelfManaged(boolean selfManaged);

      public abstract Builder setAssociatedDevice(Object device);

      public abstract Builder setNotifyOnDeviceNearby(boolean notifyOnDeviceNearby);

      public abstract Builder setRevoked(boolean revoked);

      public abstract Builder setTimeApprovedMs(long timeApprovedMs);

      public abstract Builder setLastTimeConnectedMs(long lastTimeConnectedMs);

      public abstract Builder setSystemDataSyncFlags(int flags);

      public abstract Builder setIsTrusted(boolean isTrusted);

      public abstract RoboAssociationInfo build();
    }
  }

  @ForType(AssociationInfo.class)
  private interface AssociationInfoReflector {
    Object getAssociatedDevice();

    int getSystemDataSyncFlags();

    boolean isRevoked();

    String getTag();

    boolean isTrusted();
  }

  @ForType(className = "android.companion.ActionRequest")
  interface ActionRequestReflector {
    int getAction();
  }

  @ForType(className = "android.companion.ActionResult")
  interface ActionResultReflector {
    int getAction();
  }
}
