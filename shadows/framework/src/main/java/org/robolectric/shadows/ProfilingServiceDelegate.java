package org.robolectric.shadows;

import android.os.Bundle;
import android.os.IBinder;
import android.os.IProfilingResultCallback;
import android.os.ParcelFileDescriptor;
import android.os.ServiceManager;
import java.util.List;
import javax.annotation.Nullable;

/**
 * Delegate for {@link android.os.IProfilingService} registered as a {@code DELEGATING_PROXY} in
 * {@link ShadowServiceManager}.
 *
 * <p>Signature-incompatible post-API-35 methods that reference newer AIDL callback interfaces are
 * intentionally omitted so delegating proxy reflection does not trigger premature class loading on
 * API 35; default no-op values are returned by the proxy for those calls.
 */
@SuppressWarnings("unused") // Called through ReflectionHelpers.createDelegatingProxy.
class ProfilingServiceDelegate implements ShadowServiceManager.ResettableService {

  @Override
  public void reset() {
    ShadowProfilingManager.reset();
  }

  public IBinder asBinder() {
    return ServiceManager.getService(ShadowProfilingManager.SERVICE_NAME);
  }

  // API 35 signature.
  public void requestProfiling(
      int profilingType,
      @Nullable Bundle params,
      @Nullable String filePath,
      @Nullable String tag,
      long keyMostSigBits,
      long keyLeastSigBits,
      String packageName) {
    ShadowProfilingManager.enqueueRequest(keyMostSigBits, keyLeastSigBits, tag, filePath);
  }

  // API 36+ signature.
  public void requestProfiling(
      int profilingType,
      @Nullable Bundle params,
      @Nullable String tag,
      long keyMostSigBits,
      long keyLeastSigBits,
      String packageName) {
    ShadowProfilingManager.enqueueRequest(
        keyMostSigBits, keyLeastSigBits, tag, /* filePath= */ null);
  }

  public void registerResultsCallback(
      boolean isGeneralCallback, @Nullable IProfilingResultCallback callback) {
    ShadowProfilingManager.registerResultsCallback(isGeneralCallback, callback);
  }

  public void generalListenerAdded() {
    ShadowProfilingManager.generalListenerAdded();
  }

  public void requestCancel(long keyMostSigBits, long keyLeastSigBits) {
    ShadowProfilingManager.requestCancel(keyMostSigBits, keyLeastSigBits);
  }

  public void receiveFileDescriptor(
      @Nullable ParcelFileDescriptor fileDescriptor, long keyMostSigBits, long keyLeastSigBits) {
    ShadowProfilingManager.receiveFileDescriptor(fileDescriptor, keyMostSigBits, keyLeastSigBits);
  }

  public void addProfilingTriggers(@Nullable List<?> triggers, @Nullable String packageName) {
    ShadowProfilingManager.addProfilingTriggers(triggers, packageName);
  }

  public void removeProfilingTriggers(@Nullable int[] triggers, @Nullable String packageName) {
    ShadowProfilingManager.removeProfilingTriggers(triggers, packageName);
  }

  public void addAllProfilingTriggers(@Nullable String packageName) {
    ShadowProfilingManager.addAllProfilingTriggers(packageName);
  }

  public void clearProfilingTriggers(@Nullable String packageName) {
    ShadowProfilingManager.clearProfilingTriggers(packageName);
  }

  public boolean isTriggerRegistered(int uid, @Nullable String packageName, int triggerType) {
    return ShadowProfilingManager.isTriggerRegistered(packageName, triggerType);
  }
}
