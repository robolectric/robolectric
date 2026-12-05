package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkNotNull;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.os.IBinder;
import android.os.IProfilingResultCallback;
import android.os.ParcelFileDescriptor;
import android.os.ProfilingManager;
import android.os.ProfilingResult;
import android.os.RemoteException;
import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Resetter;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.Static;

/**
 * Provides global simulated service state and test helpers to complete {@link ProfilingManager}
 * requests and dispatch triggered profiling results or errors.
 *
 * <p>Registered triggers, pending profiling requests, and result callbacks represent global state
 * shared across all {@link ProfilingManager} instances. All simulated state is cleared between
 * tests by {@link #reset()}.
 */
@Implements(value = ProfilingManager.class, minSdk = VANILLA_ICE_CREAM, isInAndroidSdk = false)
public class ShadowProfilingManager {

  static final String SERVICE_NAME = "profiling_service";

  // API 35 passes an absolute app files directory to requestProfiling and passes the result path
  // directly to new ProfilingResult(...) without prepending getFilesDir().
  // API 36+ prepends getFilesDir().getPath() inside ProfilingManager's IProfilingResultCallback.
  private static final String RELATIVE_PROFILING_DIR = "/profiling/";
  private static final int TRIGGER_TYPE_NONE = 0;
  private static final byte[] defaultTraceData = "fake-profiling-trace".getBytes(UTF_8);

  private static final Object LOCK = new Object();

  @GuardedBy("LOCK")
  private static final List<CallbackRegistration> resultCallbacks = new ArrayList<>();

  @GuardedBy("LOCK")
  private static final Map<String, PackageTriggers> triggersByPackage = new HashMap<>();

  @GuardedBy("LOCK")
  private static final Deque<PendingRequest> pendingRequests = new ArrayDeque<>();

  @GuardedBy("LOCK")
  private static final Map<UUID, ParcelFileDescriptor> pendingFileDescriptors = new HashMap<>();

  private static final AtomicInteger nextFileIndex = new AtomicInteger(1);

  /** Clears all simulated profiling triggers, pending requests, callbacks, and file descriptors. */
  @Resetter
  public static void reset() {
    List<ParcelFileDescriptor> leftoverFds;
    synchronized (LOCK) {
      resultCallbacks.clear();
      triggersByPackage.clear();
      pendingRequests.clear();
      leftoverFds = new ArrayList<>(pendingFileDescriptors.values());
      pendingFileDescriptors.clear();
    }
    nextFileIndex.set(1);
    for (ParcelFileDescriptor fd : leftoverFds) {
      closeQuietly(fd);
    }
  }

  /**
   * Simulates a triggered profiling result for {@code packageName} and {@code triggerType}, writing
   * {@code traceData} to a generated app profiling file and delivering {@link
   * ProfilingResult#ERROR_NONE} to registered callbacks.
   *
   * <p>Affects all {@link ProfilingManager} instances globally and is automatically reset between
   * tests by {@link #reset()}.
   *
   * @return {@code true} if {@code triggerType} is registered for {@code packageName} and at least
   *     one result callback is registered; {@code false} otherwise.
   */
  public static boolean triggerProfilingResult(
      String packageName, int triggerType, @Nullable String tag, byte[] traceData) {
    checkNotNull(packageName, "packageName cannot be null");
    validateTraceData(traceData);
    List<IProfilingResultCallback> callbacksSnapshot;
    synchronized (LOCK) {
      if (!isTriggerRegisteredLocked(packageName, triggerType) || !hasGeneralCallbackLocked()) {
        return false;
      }
      callbacksSnapshot = snapshotCallbacksLocked();
    }
    deliverTraceToCallbacks(
        callbacksSnapshot,
        UUID.randomUUID(),
        tag,
        triggerType,
        /* requestFilePath= */ null,
        traceData);
    return true;
  }

  /**
   * Simulates a triggered profiling result for {@code packageName} and {@code triggerType} with
   * default non-empty trace bytes.
   *
   * <p>Affects all {@link ProfilingManager} instances globally and is automatically reset between
   * tests by {@link #reset()}.
   *
   * @return {@code true} if {@code triggerType} is registered for {@code packageName} and at least
   *     one result callback is registered; {@code false} otherwise.
   */
  public static boolean triggerProfilingResult(
      String packageName, int triggerType, @Nullable String tag) {
    return triggerProfilingResult(packageName, triggerType, tag, defaultTraceData);
  }

  /**
   * Simulates a failed triggered profiling attempt for {@code packageName} and {@code triggerType},
   * delivering {@code errorCode} and {@code errorMessage} to registered callbacks.
   *
   * <p>Affects all {@link ProfilingManager} instances globally and is automatically reset between
   * tests by {@link #reset()}.
   *
   * @return {@code true} if {@code triggerType} is registered for {@code packageName} and at least
   *     one result callback is registered; {@code false} otherwise.
   */
  public static boolean triggerProfilingError(
      String packageName,
      int triggerType,
      int errorCode,
      @Nullable String tag,
      @Nullable String errorMessage) {
    checkNotNull(packageName, "packageName cannot be null");
    validateErrorCode(errorCode);
    List<IProfilingResultCallback> callbacksSnapshot;
    synchronized (LOCK) {
      if (!isTriggerRegisteredLocked(packageName, triggerType) || !hasGeneralCallbackLocked()) {
        return false;
      }
      callbacksSnapshot = snapshotCallbacksLocked();
    }
    deliverErrorToCallbacks(
        callbacksSnapshot, UUID.randomUUID(), errorCode, tag, errorMessage, triggerType);
    return true;
  }

  /**
   * Completes the oldest pending non-cancelled {@link ProfilingManager#requestProfiling} call,
   * writing {@code traceData} to a generated app profiling file and delivering {@link
   * ProfilingResult#ERROR_NONE}.
   *
   * <p>Affects all {@link ProfilingManager} instances globally and is automatically reset between
   * tests by {@link #reset()}.
   *
   * @return {@code true} if a pending non-cancelled request existed and at least one result
   *     callback was registered; {@code false} otherwise.
   */
  public static boolean completeNextRequest(byte[] traceData) {
    validateTraceData(traceData);
    PendingRequest request;
    List<IProfilingResultCallback> callbacksSnapshot;
    synchronized (LOCK) {
      if (pendingRequests.isEmpty() || resultCallbacks.isEmpty()) {
        return false;
      }
      request = pendingRequests.pollFirst();
      callbacksSnapshot = snapshotCallbacksLocked();
    }
    deliverTraceToCallbacks(
        callbacksSnapshot,
        request.key,
        request.tag,
        TRIGGER_TYPE_NONE,
        request.filePath,
        traceData);
    return true;
  }

  /**
   * Completes the oldest pending non-cancelled {@link ProfilingManager#requestProfiling} call with
   * default non-empty trace bytes.
   *
   * <p>Affects all {@link ProfilingManager} instances globally and is automatically reset between
   * tests by {@link #reset()}.
   *
   * @return {@code true} if a pending non-cancelled request existed and at least one result
   *     callback was registered; {@code false} otherwise.
   */
  public static boolean completeNextRequest() {
    return completeNextRequest(defaultTraceData);
  }

  /**
   * Fails the oldest pending non-cancelled {@link ProfilingManager#requestProfiling} call with
   * {@code errorCode} and {@code errorMessage}.
   *
   * <p>Affects all {@link ProfilingManager} instances globally and is automatically reset between
   * tests by {@link #reset()}.
   *
   * @return {@code true} if a pending non-cancelled request existed and at least one result
   *     callback was registered; {@code false} otherwise.
   */
  public static boolean completeNextRequestWithError(int errorCode, @Nullable String errorMessage) {
    validateErrorCode(errorCode);
    PendingRequest request;
    List<IProfilingResultCallback> callbacksSnapshot;
    synchronized (LOCK) {
      if (pendingRequests.isEmpty() || resultCallbacks.isEmpty()) {
        return false;
      }
      request = pendingRequests.pollFirst();
      callbacksSnapshot = snapshotCallbacksLocked();
    }
    deliverErrorToCallbacks(
        callbacksSnapshot, request.key, errorCode, request.tag, errorMessage, TRIGGER_TYPE_NONE);
    return true;
  }

  static void enqueueRequest(
      long keyMostSigBits, long keyLeastSigBits, @Nullable String tag, @Nullable String filePath) {
    UUID key = new UUID(keyMostSigBits, keyLeastSigBits);
    synchronized (LOCK) {
      pendingRequests.addLast(new PendingRequest(key, tag, filePath));
    }
  }

  static void registerResultsCallback(
      boolean isGeneralCallback, @Nullable IProfilingResultCallback callback) {
    if (callback == null) {
      return;
    }
    IBinder binder = callback.asBinder();
    synchronized (LOCK) {
      for (CallbackRegistration existing : resultCallbacks) {
        if (existing.callback.asBinder().equals(binder)) {
          if (isGeneralCallback) {
            existing.hasGeneralListener = true;
          }
          return;
        }
      }
      resultCallbacks.add(new CallbackRegistration(callback, isGeneralCallback));
    }
  }

  static void generalListenerAdded() {
    synchronized (LOCK) {
      for (CallbackRegistration registration : resultCallbacks) {
        registration.hasGeneralListener = true;
      }
    }
  }

  static void requestCancel(long keyMostSigBits, long keyLeastSigBits) {
    UUID key = new UUID(keyMostSigBits, keyLeastSigBits);
    ParcelFileDescriptor fdToClose;
    synchronized (LOCK) {
      pendingRequests.removeIf(request -> request.key.equals(key));
      fdToClose = pendingFileDescriptors.remove(key);
    }
    closeQuietly(fdToClose);
  }

  static void receiveFileDescriptor(
      @Nullable ParcelFileDescriptor fileDescriptor, long keyMostSigBits, long keyLeastSigBits) {
    UUID key = new UUID(keyMostSigBits, keyLeastSigBits);
    ParcelFileDescriptor replaced;
    synchronized (LOCK) {
      replaced = pendingFileDescriptors.put(key, fileDescriptor);
    }
    closeQuietly(replaced);
  }

  static void addProfilingTriggers(@Nullable List<?> triggers, @Nullable String packageName) {
    if (packageName == null || triggers == null) {
      return;
    }
    synchronized (LOCK) {
      triggersByPackage
          .computeIfAbsent(packageName, unused -> new PackageTriggers())
          .addTriggers(triggers);
    }
  }

  static void removeProfilingTriggers(@Nullable int[] triggers, @Nullable String packageName) {
    if (packageName == null || triggers == null) {
      return;
    }
    synchronized (LOCK) {
      PackageTriggers packageTriggers = triggersByPackage.get(packageName);
      if (packageTriggers != null) {
        packageTriggers.removeTriggers(triggers);
      }
    }
  }

  static void addAllProfilingTriggers(@Nullable String packageName) {
    if (packageName == null) {
      return;
    }
    synchronized (LOCK) {
      triggersByPackage
          .computeIfAbsent(packageName, unused -> new PackageTriggers())
          .addAllTriggers();
    }
  }

  static void clearProfilingTriggers(@Nullable String packageName) {
    if (packageName == null) {
      return;
    }
    synchronized (LOCK) {
      PackageTriggers packageTriggers = triggersByPackage.get(packageName);
      if (packageTriggers != null) {
        packageTriggers.clear();
      }
    }
  }

  static boolean isTriggerRegistered(@Nullable String packageName, int triggerType) {
    if (packageName == null) {
      return false;
    }
    synchronized (LOCK) {
      return isTriggerRegisteredLocked(packageName, triggerType);
    }
  }

  @GuardedBy("LOCK")
  private static boolean hasGeneralCallbackLocked() {
    for (CallbackRegistration registration : resultCallbacks) {
      if (registration.hasGeneralListener) {
        return true;
      }
    }
    return false;
  }

  @GuardedBy("LOCK")
  private static List<IProfilingResultCallback> snapshotCallbacksLocked() {
    List<IProfilingResultCallback> snapshot = new ArrayList<>(resultCallbacks.size());
    for (CallbackRegistration registration : resultCallbacks) {
      snapshot.add(registration.callback);
    }
    return snapshot;
  }

  @GuardedBy("LOCK")
  private static boolean isTriggerRegisteredLocked(String packageName, int triggerType) {
    PackageTriggers triggers = triggersByPackage.get(packageName);
    return triggers != null && triggers.isRegistered(triggerType);
  }

  private static void validateTraceData(byte[] traceData) {
    checkNotNull(traceData, "traceData cannot be null");
    checkArgument(traceData.length > 0, "traceData must not be empty");
  }

  private static void validateErrorCode(int errorCode) {
    checkArgument(errorCode != ProfilingResult.ERROR_NONE, "errorCode must not be ERROR_NONE");
  }

  private static void deliverTraceToCallbacks(
      List<IProfilingResultCallback> callbacksSnapshot,
      UUID key,
      @Nullable String tag,
      int triggerType,
      @Nullable String requestFilePath,
      byte[] traceData) {
    String fileName = "profiling_" + nextFileIndex.getAndIncrement() + ".perfetto-trace";
    boolean isSdk35 = RuntimeEnvironment.getApiLevel() <= VANILLA_ICE_CREAM;
    String generateFileDir;
    String resultFileArg;
    if (isSdk35) {
      String baseDir =
          requestFilePath != null
              ? requestFilePath
              : RuntimeEnvironment.getApplication().getFilesDir().getPath();
      while (baseDir.endsWith("/") && baseDir.length() > 1) {
        baseDir = baseDir.substring(0, baseDir.length() - 1);
      }
      generateFileDir = baseDir + RELATIVE_PROFILING_DIR;
      resultFileArg = generateFileDir + fileName;
    } else {
      generateFileDir = RELATIVE_PROFILING_DIR;
      resultFileArg = RELATIVE_PROFILING_DIR + fileName;
    }
    long keyMsb = key.getMostSignificantBits();
    long keyLsb = key.getLeastSignificantBits();

    ParcelFileDescriptor pfd = null;
    try {
      for (IProfilingResultCallback callback : callbacksSnapshot) {
        callback.generateFile(generateFileDir, fileName, keyMsb, keyLsb);
        synchronized (LOCK) {
          pfd = pendingFileDescriptors.remove(key);
        }
        if (pfd != null) {
          break;
        }
      }
      if (pfd != null) {
        try (ParcelFileDescriptor fdToClose = pfd;
            FileOutputStream out = new FileOutputStream(fdToClose.getFileDescriptor())) {
          out.write(traceData);
          out.flush();
        } finally {
          pfd = null;
        }
      }
      for (IProfilingResultCallback callback : callbacksSnapshot) {
        IProfilingResultCallbackReflector callbackReflector =
            reflector(IProfilingResultCallbackReflector.class, callback);
        if (isSdk35) {
          callbackReflector.sendResult(
              resultFileArg, keyMsb, keyLsb, ProfilingResult.ERROR_NONE, tag, /* error= */ null);
        } else {
          callbackReflector.sendResult(
              resultFileArg,
              keyMsb,
              keyLsb,
              ProfilingResult.ERROR_NONE,
              tag,
              /* error= */ null,
              triggerType);
        }
      }
    } catch (RemoteException | IOException e) {
      throw new IllegalStateException("Failed to deliver simulated profiling trace", e);
    } finally {
      closeQuietly(pfd);
    }
  }

  private static void deliverErrorToCallbacks(
      List<IProfilingResultCallback> callbacksSnapshot,
      UUID key,
      int errorCode,
      @Nullable String tag,
      @Nullable String errorMessage,
      int triggerType) {
    boolean isSdk35 = RuntimeEnvironment.getApiLevel() <= VANILLA_ICE_CREAM;
    long keyMsb = key.getMostSignificantBits();
    long keyLsb = key.getLeastSignificantBits();
    try {
      for (IProfilingResultCallback callback : callbacksSnapshot) {
        IProfilingResultCallbackReflector callbackReflector =
            reflector(IProfilingResultCallbackReflector.class, callback);
        if (isSdk35) {
          callbackReflector.sendResult(
              /* resultFile= */ null, keyMsb, keyLsb, errorCode, tag, errorMessage);
        } else {
          callbackReflector.sendResult(
              /* resultFile= */ null, keyMsb, keyLsb, errorCode, tag, errorMessage, triggerType);
        }
      }
    } catch (RemoteException e) {
      throw new IllegalStateException("Failed to deliver simulated profiling error", e);
    }
  }

  private static void closeQuietly(@Nullable ParcelFileDescriptor fd) {
    if (fd != null) {
      try {
        fd.close();
      } catch (IOException ignored) {
        // Best-effort cleanup on reset/failure.
      }
    }
  }

  private static final class CallbackRegistration {
    final IProfilingResultCallback callback;
    boolean hasGeneralListener;

    CallbackRegistration(IProfilingResultCallback callback, boolean hasGeneralListener) {
      this.callback = callback;
      this.hasGeneralListener = hasGeneralListener;
    }
  }

  private static final class PendingRequest {
    final UUID key;
    @Nullable final String tag;
    @Nullable final String filePath;

    PendingRequest(UUID key, @Nullable String tag, @Nullable String filePath) {
      this.key = key;
      this.tag = tag;
      this.filePath = filePath;
    }
  }

  private static final class PackageTriggers {
    boolean allTriggersEnabled;
    final Set<Integer> includedTriggers = new HashSet<>();

    void addTriggers(List<?> triggers) {
      for (Object trigger : triggers) {
        if (trigger != null) {
          includedTriggers.add(
              reflector(ProfilingTriggerValueParcelReflector.class, trigger).getTriggerType());
        }
      }
    }

    void addAllTriggers() {
      allTriggersEnabled = true;
    }

    void removeTriggers(int[] triggerTypes) {
      for (int triggerType : triggerTypes) {
        includedTriggers.remove(triggerType);
      }
    }

    void clear() {
      allTriggersEnabled = false;
      includedTriggers.clear();
    }

    boolean isRegistered(int triggerType) {
      if (allTriggersEnabled) {
        return RuntimeEnvironment.getApiLevel() >= BAKLAVA
            && reflector(ProfilingTriggerReflector.class).isValidRequestTriggerType(triggerType);
      }
      return includedTriggers.contains(triggerType);
    }
  }

  @ForType(IProfilingResultCallback.class)
  interface IProfilingResultCallbackReflector {
    void sendResult(
        @Nullable String resultFile,
        long keyMostSigBits,
        long keyLeastSigBits,
        int status,
        @Nullable String tag,
        @Nullable String error)
        throws RemoteException;

    void sendResult(
        @Nullable String resultFile,
        long keyMostSigBits,
        long keyLeastSigBits,
        int status,
        @Nullable String tag,
        @Nullable String error,
        int triggerType)
        throws RemoteException;
  }

  @ForType(className = "android.os.ProfilingTrigger")
  interface ProfilingTriggerReflector {
    @Static
    boolean isValidRequestTriggerType(int triggerType);
  }

  @ForType(className = "android.os.ProfilingTriggerValueParcel")
  interface ProfilingTriggerValueParcelReflector {
    @Accessor("triggerType")
    int getTriggerType();
  }
}
