package org.robolectric.shadows;

import static android.content.pm.PackageManager.MATCH_DEFAULT_ONLY;
import static android.content.pm.PackageManager.PERMISSION_DENIED;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.os.Build.VERSION_CODES.N_MR1;
import static android.os.Build.VERSION_CODES.O;
import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.util.concurrent.Futures.immediateFuture;
import static com.google.common.util.concurrent.MoreExecutors.directExecutor;
import static java.util.Objects.requireNonNull;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.app.Activity;
import android.app.ActivityThread;
import android.app.IUiAutomationConnection;
import android.app.Instrumentation;
import android.app.Instrumentation.ActivityResult;
import android.app.UiAutomation;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.Intent.FilterComparison;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.pm.PackageManager.NameNotFoundException;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.UserHandle;
import android.text.TextUtils;
import android.util.Log;
import com.google.auto.value.AutoValue;
import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowActivity.IntentForResult;
import org.robolectric.shadows.ShadowApplication.Wrapper;
import org.robolectric.util.Logger;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.Constructor;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.WithType;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

@Implements(Instrumentation.class)
public class ShadowInstrumentation {

  private static final String TAG = "ShadowInstrumentation";
  private static final int ACCESS_URI_MODE_FLAGS =
      Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
  private static final int ALLOWED_URI_MODE_FLAGS =
      ACCESS_URI_MODE_FLAGS
          | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
          | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION;

  @RealObject protected Instrumentation realObject;

  private final List<Intent> startedActivities = Collections.synchronizedList(new ArrayList<>());

  @GuardedBy("startedActivities")
  private final List<UserHandle> startedActivityUsers = new ArrayList<>();

  private final List<IntentForResult> startedActivitiesForResults =
      Collections.synchronizedList(new ArrayList<>());
  private final Map<FilterComparison, TargetAndRequestCode> intentRequestCodeMap =
      Collections.synchronizedMap(new HashMap<>());
  private final List<Intent.FilterComparison> startedServices =
      Collections.synchronizedList(new ArrayList<>());
  private final List<Intent.FilterComparison> stoppedServices =
      Collections.synchronizedList(new ArrayList<>());
  private final List<Intent> broadcastIntents = Collections.synchronizedList(new ArrayList<>());
  private final Map<Intent, Bundle> broadcastOptions = Collections.synchronizedMap(new HashMap<>());
  private final Map<UserHandle, List<Intent>> broadcastIntentsForUser =
      Collections.synchronizedMap(new HashMap<>());
  private final List<ServiceConnection> boundServiceConnections =
      Collections.synchronizedList(new ArrayList<>());
  private final List<ServiceConnection> unboundServiceConnections =
      Collections.synchronizedList(new ArrayList<>());

  @GuardedBy("itself")
  private final List<Wrapper> registeredReceivers = new ArrayList<>();

  // map of PermissionKey to granted permissions
  private final Map<PermissionKey, Set<String>> grantedPermissionsMap =
      Collections.synchronizedMap(new HashMap<>());

  private final List<UriGrant> grantedUriPermissions = new CopyOnWriteArrayList<>();
  private boolean unbindServiceShouldThrowIllegalArgument = false;
  private SecurityException exceptionForBindService = null;
  private boolean bindServiceCallsOnServiceConnectedInline;
  private final Map<Intent.FilterComparison, ServiceConnectionDataWrapper>
      serviceConnectionDataForIntent = Collections.synchronizedMap(new HashMap<>());
  // default values for bindService
  protected ServiceConnectionDataWrapper defaultServiceConnectionData =
      new ServiceConnectionDataWrapper(null, null);
  private final List<String> unbindableActions = Collections.synchronizedList(new ArrayList<>());
  private final List<ComponentName> unbindableComponents =
      Collections.synchronizedList(new ArrayList<>());
  private final Map<String, Intent> stickyIntents =
      Collections.synchronizedMap(new LinkedHashMap<>());
  private Handler mainHandler;
  private final Map<ServiceConnection, ServiceConnectionDataWrapper>
      serviceConnectionDataForServiceConnection = Collections.synchronizedMap(new HashMap<>());

  private boolean checkActivities;
  // This will default to False in the future to correctly mirror real Android behavior.
  private boolean unbindServiceCallsOnServiceDisconnected = true;
  @Nullable private UiAutomation uiAutomation;
  private final RealBoundServices realBoundServices = new RealBoundServices();

  @Implementation
  protected void execStartActivities(
      Context who,
      IBinder contextThread,
      IBinder token,
      Activity target,
      Intent[] intents,
      Bundle options) {
    for (Intent intent : intents) {
      execStartActivity(who, contextThread, token, target, intent, -1, options);
    }
  }

  @Implementation
  protected ActivityResult execStartActivity(
      @Nullable Context who,
      IBinder contextThread,
      IBinder token,
      Activity target,
      Intent intent,
      int requestCode,
      Bundle options) {
    return execStartActivityInternal(
        who, contextThread, token, target, intent, requestCode, options, /* user= */ null);
  }

  @Implementation
  protected ActivityResult execStartActivity(
      @Nullable Context who,
      IBinder contextThread,
      IBinder token,
      String target,
      Intent intent,
      int requestCode,
      Bundle options) {
    return execStartActivityInternal(
        who, contextThread, token, target, intent, requestCode, options, /* user= */ null);
  }

  /**
   * Behaves as {@link #execStartActivity(Context, IBinder, IBinder, Activity, Intent, int, Bundle)}
   * and records the target {@link UserHandle}.
   */
  @Implementation(maxSdk = N_MR1)
  protected ActivityResult execStartActivity(
      @Nullable Context who,
      IBinder contextThread,
      IBinder token,
      Activity resultWho,
      Intent intent,
      int requestCode,
      Bundle options,
      UserHandle user) {
    return execStartActivityInternal(
        who, contextThread, token, resultWho, intent, requestCode, options, user);
  }

  /**
   * Behaves as {@link #execStartActivity(Context, IBinder, IBinder, String, Intent, int, Bundle)}
   * and records the target {@link UserHandle}.
   */
  @Implementation(minSdk = O)
  protected ActivityResult execStartActivity(
      @Nullable Context who,
      IBinder contextThread,
      IBinder token,
      String resultWho,
      Intent intent,
      int requestCode,
      Bundle options,
      UserHandle user) {
    return execStartActivityInternal(
        who, contextThread, token, resultWho, intent, requestCode, options, user);
  }

  private ActivityResult execStartActivityInternal(
      @Nullable Context who,
      IBinder contextThread,
      IBinder token,
      Activity target,
      Intent intent,
      int requestCode,
      Bundle options,
      @Nullable UserHandle user) {
    verifyActivityInManifest(intent);
    logStartedActivity(intent, null, requestCode, options, resolveUserHandle(who, user));

    if (who == null) {
      return null;
    }
    return reflector(InstrumentationReflector.class, realObject)
        .execStartActivity(who, contextThread, token, target, intent, requestCode, options);
  }

  private ActivityResult execStartActivityInternal(
      @Nullable Context who,
      IBinder contextThread,
      IBinder token,
      String target,
      Intent intent,
      int requestCode,
      Bundle options,
      @Nullable UserHandle user) {
    verifyActivityInManifest(intent);
    logStartedActivity(intent, target, requestCode, options, resolveUserHandle(who, user));

    if (who == null) {
      return null;
    }
    return reflector(InstrumentationReflector.class, realObject)
        .execStartActivity(who, contextThread, token, target, intent, requestCode, options);
  }

  @Nullable
  private static UserHandle resolveUserHandle(@Nullable Context who, @Nullable UserHandle user) {
    if (user != null) {
      return user;
    }
    return who != null ? UserHandle.of(who.getUserId()) : null;
  }

  @Implementation
  protected void setInTouchMode(boolean inTouchMode) {
    ShadowWindowManagerGlobal.setInTouchMode(inTouchMode);
  }

  @Implementation
  protected UiAutomation getUiAutomation(int flags) {
    if (uiAutomation == null) {
      // Create a new automation using reflection, the real code just connects through the
      // automation connection and to the accessibility service, neither of which exist in
      // Robolectric.
      uiAutomation =
          reflector(UiAutomationReflector.class)
              .newInstance(
                  Looper.getMainLooper(),
                  ReflectionHelpers.createNullProxy(IUiAutomationConnection.class));
    }
    return uiAutomation;
  }

  private void logStartedActivity(
      Intent intent,
      String target,
      int requestCode,
      Bundle options,
      @Nullable UserHandle userHandle) {
    synchronized (startedActivities) {
      startedActivities.add(intent);
      startedActivityUsers.add(userHandle);
    }
    intentRequestCodeMap.put(
        new FilterComparison(intent), new TargetAndRequestCode(target, requestCode));
    startedActivitiesForResults.add(new IntentForResult(intent, requestCode, options));
  }

  private void verifyActivityInManifest(Intent intent) {
    if (checkActivities
        && RuntimeEnvironment.getApplication()
                .getPackageManager()
                .resolveActivity(intent, MATCH_DEFAULT_ONLY)
            == null) {
      throw new ActivityNotFoundException(intent.getAction());
    }
  }

  void sendOrderedBroadcastAsUser(
      Intent intent,
      UserHandle userHandle,
      String receiverPermission,
      BroadcastReceiver resultReceiver,
      Handler scheduler,
      int initialCode,
      String initialData,
      Bundle initialExtras,
      Context context) {
    List<Wrapper> receivers =
        getAppropriateWrappers(
            context, userHandle, intent, receiverPermission, /* broadcastOptions= */ null);
    sortByPriority(receivers);
    if (resultReceiver != null) {
      receivers.add(new Wrapper(resultReceiver, null, context, null, scheduler, 0));
    }
    postOrderedToWrappers(receivers, intent, initialCode, initialData, initialExtras, context);
  }

  void assertNoBroadcastListenersOfActionRegistered(ContextWrapper context, String action) {
    synchronized (registeredReceivers) {
      for (Wrapper registeredReceiver : registeredReceivers) {
        if (registeredReceiver.context == context.getBaseContext()) {
          Iterator<String> actions = registeredReceiver.intentFilter.actionsIterator();
          while (actions.hasNext()) {
            if (actions.next().equals(action)) {
              RuntimeException e =
                  new IllegalStateException(
                      "Unexpected BroadcastReceiver on "
                          + context
                          + " with action "
                          + action
                          + " "
                          + registeredReceiver.broadcastReceiver
                          + " that was originally registered here:");
              e.setStackTrace(registeredReceiver.exception.getStackTrace());
              throw e;
            }
          }
        }
      }
    }
  }

  /** Returns the BroadcastReceivers wrappers, matching intent's action and permissions. */
  private List<Wrapper> getAppropriateWrappers(
      Context context,
      @Nullable UserHandle userHandle,
      Intent intent,
      String receiverPermission,
      @Nullable Bundle broadcastOptions) {
    broadcastIntents.add(intent);
    this.broadcastOptions.put(intent, broadcastOptions);

    if (userHandle != null) {
      List<Intent> intentsForUser = broadcastIntentsForUser.get(userHandle);
      if (intentsForUser == null) {
        intentsForUser = new ArrayList<>();
        broadcastIntentsForUser.put(userHandle, intentsForUser);
      }
      intentsForUser.add(intent);
    }

    List<Wrapper> result = new ArrayList<>();

    List<Wrapper> copy = new ArrayList<>();
    synchronized (registeredReceivers) {
      copy.addAll(registeredReceivers);
    }

    for (Wrapper wrapper : copy) {
      if (broadcastReceiverMatchesIntent(context, wrapper, intent, receiverPermission)) {
        result.add(wrapper);
      }
    }
    System.err.format("Intent = %s; Matching wrappers: %s\n", intent, result);
    return result;
  }

  private static boolean broadcastReceiverMatchesIntent(
      Context broadcastContext, Wrapper wrapper, Intent intent, String receiverPermission) {
    String intentClass =
        intent.getComponent() != null ? intent.getComponent().getClassName() : null;
    boolean matchesIntentClass =
        intentClass != null && intentClass.equals(wrapper.broadcastReceiver.getClass().getName());

    // The receiver must hold the permission specified by sendBroadcast, and the broadcaster must
    // hold the permission specified by registerReceiver.
    boolean hasPermissionFromManifest =
        hasRequiredPermission(wrapper.context, receiverPermission)
            && hasRequiredPermission(broadcastContext, wrapper.broadcastPermission);
    // Many existing tests don't declare manifest permissions, relying on the old equality check.
    boolean hasPermissionForBackwardsCompatibility =
        TextUtils.equals(receiverPermission, wrapper.broadcastPermission);
    boolean hasPermission = hasPermissionFromManifest || hasPermissionForBackwardsCompatibility;

    boolean matchesAction = wrapper.intentFilter.matchAction(intent.getAction());

    final int match =
        wrapper.intentFilter.matchData(intent.getType(), intent.getScheme(), intent.getData());
    boolean matchesDataAndType =
        match != IntentFilter.NO_MATCH_DATA && match != IntentFilter.NO_MATCH_TYPE;

    return matchesIntentClass || (hasPermission && matchesAction && matchesDataAndType);
  }

  /** A null {@code requiredPermission} indicates that no permission is required. */
  static boolean hasRequiredPermission(Context context, @Nullable String requiredPermission) {
    if (requiredPermission == null) {
      return true;
    }
    // Check manifest-based permissions from PackageManager.
    Context applicationContext = RuntimeEnvironment.getApplication();
    if (applicationContext
            .getPackageManager()
            .checkPermission(requiredPermission, context.getPackageName())
        == PERMISSION_GRANTED) {
      return true;
    }
    // Check dynamically-granted permissions from here in ShadowInstrumentation.
    if (Objects.equals(context.getPackageName(), applicationContext.getPackageName())
        && applicationContext.checkPermission(requiredPermission, Process.myPid(), Process.myUid())
            == PERMISSION_GRANTED) {
      return true;
    }
    return false;
  }

  private void postIntent(
      Intent intent, Wrapper wrapper, final AtomicBoolean abort, Context context, int resultCode) {
    final Handler scheduler =
        (wrapper.scheduler != null) ? wrapper.scheduler : getMainHandler(context);
    final BroadcastReceiver receiver = wrapper.broadcastReceiver;
    final ShadowBroadcastReceiver shReceiver = Shadow.extract(receiver);
    final Intent broadcastIntent = intent;
    scheduler.post(() -> {
      receiver.setPendingResult(ShadowBroadcastPendingResult.create(resultCode, null, null, false));
      shReceiver.onReceive(context, broadcastIntent, abort);
    });
  }

  private void postToWrappers(
      List<Wrapper> wrappers, Intent intent, Context context, int resultCode) {
    AtomicBoolean abort =
        new AtomicBoolean(false); // abort state is shared among all broadcast receivers
    for (Wrapper wrapper : wrappers) {
      postIntent(intent, wrapper, abort, context, resultCode);
    }
  }

  private void postOrderedToWrappers(
      List<Wrapper> wrappers,
      final Intent intent,
      int initialCode,
      String data,
      Bundle extras,
      final Context context) {
    final AtomicBoolean abort =
        new AtomicBoolean(false); // abort state is shared among all broadcast receivers
    ListenableFuture<BroadcastResultHolder> future =
        immediateFuture(new BroadcastResultHolder(initialCode, data, extras));
    for (final Wrapper wrapper : wrappers) {
      future = postIntent(wrapper, intent, future, abort, context);
    }
    final ListenableFuture<?> finalFuture = future;
    future.addListener(
        () ->
            getMainHandler(context)
                .post(() -> {
                  try {
                    finalFuture.get();
                  } catch (InterruptedException | ExecutionException e) {
                    throw new RuntimeException(e);
                  }
                }),
        directExecutor());
  }

  /**
   * Enforces that BroadcastReceivers invoked during an ordered broadcast run serially, passing
   * along their results.
   */
  private ListenableFuture<BroadcastResultHolder> postIntent(
      final Wrapper wrapper,
      final Intent intent,
      ListenableFuture<BroadcastResultHolder> oldResult,
      final AtomicBoolean abort,
      final Context context) {
    final Handler scheduler =
        (wrapper.scheduler != null) ? wrapper.scheduler : getMainHandler(context);
    return Futures.transformAsync(
        oldResult,
        broadcastResultHolder -> {
          final BroadcastReceiver.PendingResult result =
              ShadowBroadcastPendingResult.create(
                  broadcastResultHolder.resultCode,
                  broadcastResultHolder.resultData,
                  broadcastResultHolder.resultExtras,
                  true /*ordered */);
          scheduler.post(() -> {
            // Set on delivery, because the receiver may have an earlier broadcast still queued.
            wrapper.broadcastReceiver.setPendingResult(result);
            ShadowBroadcastReceiver shadowBroadcastReceiver =
                Shadow.extract(wrapper.broadcastReceiver);
            shadowBroadcastReceiver.onReceive(context, intent, abort);
          });
          return BroadcastResultHolder.transform(result);
        },
        directExecutor());
  }

  /**
   * Broadcasts the {@code Intent} by iterating through the registered receivers, invoking their
   * filters including permissions, and calling {@code onReceive(Application, Intent)} as
   * appropriate. Does not enqueue the {@code Intent} for later inspection.
   *
   * @param context the context used to deliver the broadcast
   * @param intent the {@code Intent} to broadcast todo: enqueue the Intent for later inspection
   */
  void sendBroadcastWithPermission(
      Intent intent, UserHandle userHandle, String receiverPermission, Context context) {
    sendBroadcastWithPermission(
        intent,
        userHandle,
        receiverPermission,
        context,
        /* broadcastOptions= */ null,
        /* resultCode= */ 0);
  }

  void sendBroadcastWithPermission(
      Intent intent, String receiverPermission, Context context, int resultCode) {
    sendBroadcastWithPermission(
        intent, /* userHandle= */ null, receiverPermission, context, null, resultCode);
  }

  void sendBroadcastWithPermission(
      Intent intent,
      String receiverPermission,
      Context context,
      @Nullable Bundle broadcastOptions,
      int resultCode) {
    sendBroadcastWithPermission(
        intent, /* userHandle= */ null, receiverPermission, context, broadcastOptions, resultCode);
  }

  void sendBroadcastWithPermission(
      Intent intent,
      UserHandle userHandle,
      String receiverPermission,
      Context context,
      @Nullable Bundle broadcastOptions,
      int resultCode) {
    List<Wrapper> wrappers =
        getAppropriateWrappers(context, userHandle, intent, receiverPermission, broadcastOptions);
    postToWrappers(wrappers, intent, context, resultCode);
  }

  void sendOrderedBroadcastWithPermission(
      Intent intent, String receiverPermission, Context context) {
    List<Wrapper> wrappers =
        getAppropriateWrappers(
            context,
            /* userHandle= */ null,
            intent,
            receiverPermission,
            /* broadcastOptions= */ null);
    // sort by the decrease of priorities
    sortByPriority(wrappers);

    postOrderedToWrappers(wrappers, intent, 0, null, null, context);
  }

  private void sortByPriority(List<Wrapper> wrappers) {
    wrappers.sort(
        Comparator.<Wrapper>comparingInt(w -> w.getIntentFilter().getPriority()).reversed());
  }

  List<Intent> getBroadcastIntents() {
    return broadcastIntents;
  }

  @Nullable
  Bundle getBroadcastOptions(Intent intent) {
    synchronized (broadcastOptions) {
      for (Intent broadcastIntent : broadcastOptions.keySet()) {
        if (broadcastIntent.filterEquals(intent)) {
          return broadcastOptions.get(broadcastIntent);
        }
      }
      return null;
    }
  }

  List<Intent> getBroadcastIntentsForUser(UserHandle userHandle) {
    List<Intent> intentsForUser = broadcastIntentsForUser.get(userHandle);
    if (intentsForUser == null) {
      intentsForUser = new ArrayList<>();
      broadcastIntentsForUser.put(userHandle, intentsForUser);
    }
    return intentsForUser;
  }

  void clearBroadcastIntents() {
    broadcastIntents.clear();
    broadcastOptions.clear();
    broadcastIntentsForUser.clear();
  }

  Intent getNextStartedActivity() {
    synchronized (startedActivities) {
      if (startedActivities.isEmpty()) {
        return null;
      }
      int lastIndex = startedActivities.size() - 1;
      startedActivityUsers.remove(lastIndex);
      return startedActivities.remove(lastIndex);
    }
  }

  Intent peekNextStartedActivity() {
    synchronized (startedActivities) {
      if (startedActivities.isEmpty()) {
        return null;
      }
      return startedActivities.get(startedActivities.size() - 1);
    }
  }

  @Nullable
  Intent getNextStartedActivityForUser(UserHandle userHandle) {
    synchronized (startedActivities) {
      for (int i = startedActivities.size() - 1; i >= 0; i--) {
        if (Objects.equals(startedActivityUsers.get(i), userHandle)) {
          startedActivityUsers.remove(i);
          return startedActivities.remove(i);
        }
      }
      return null;
    }
  }

  @Nullable
  Intent peekNextStartedActivityForUser(UserHandle userHandle) {
    synchronized (startedActivities) {
      for (int i = startedActivities.size() - 1; i >= 0; i--) {
        if (Objects.equals(startedActivityUsers.get(i), userHandle)) {
          return startedActivities.get(i);
        }
      }
      return null;
    }
  }

  /**
   * Clears all {@code Intent}s started by {@link #execStartActivity(Context, IBinder, IBinder,
   * Activity, Intent, int, Bundle)}, {@code execStartActivity(Context, IBinder, IBinder, Fragment,
   * Intent, int, Bundle)}, and {@link #execStartActivity(Context, IBinder, IBinder, String, Intent,
   * int, Bundle)}.
   */
  void clearNextStartedActivities() {
    synchronized (startedActivities) {
      startedActivities.clear();
      startedActivityUsers.clear();
    }
    startedActivitiesForResults.clear();
  }

  IntentForResult getNextStartedActivityForResult() {
    if (startedActivitiesForResults.isEmpty()) {
      return null;
    } else {
      return startedActivitiesForResults.remove(startedActivitiesForResults.size() - 1);
    }
  }

  IntentForResult peekNextStartedActivityForResult() {
    if (startedActivitiesForResults.isEmpty()) {
      return null;
    } else {
      return startedActivitiesForResults.get(startedActivitiesForResults.size() - 1);
    }
  }

  void checkActivities(boolean checkActivities) {
    this.checkActivities = checkActivities;
  }

  TargetAndRequestCode getTargetAndRequestCodeForIntent(Intent requestIntent) {
    return requireNonNull(
        intentRequestCodeMap.get(new Intent.FilterComparison(requestIntent)),
        String.format(
            "No intent matches %s among %s", requestIntent, intentRequestCodeMap.keySet()));
  }

  protected ComponentName startService(Intent intent) {
    startedServices.add(new Intent.FilterComparison(intent));
    if (intent.getComponent() != null) {
      return intent.getComponent();
    }
    return new ComponentName("some.service.package", "SomeServiceName-FIXME");
  }

  boolean stopService(Intent name) {
    stoppedServices.add(new Intent.FilterComparison(name));
    return startedServices.contains(new Intent.FilterComparison(name));
  }

  /**
   * Set the default IBinder implementation that will be returned when the service is bound using
   * the specified Intent. The IBinder can implement the methods to simulate a bound Service. Useful
   * for testing the ServiceConnection implementation.
   *
   * @param name The ComponentName of the Service
   * @param service The IBinder implementation to return when the service is bound.
   */
  void setComponentNameAndServiceForBindService(ComponentName name, IBinder service) {
    defaultServiceConnectionData = new ServiceConnectionDataWrapper(name, service);
  }

  /**
   * Set the IBinder implementation that will be returned when the service is bound using the
   * specified Intent. The IBinder can implement the methods to simulate a bound Service. Useful for
   * testing the ServiceConnection implementation.
   *
   * @param intent The exact Intent used in Context#bindService(...)
   * @param name The ComponentName of the Service
   * @param service The IBinder implementation to return when the service is bound.
   */
  void setComponentNameAndServiceForBindServiceForIntent(
      Intent intent, ComponentName name, IBinder service) {
    serviceConnectionDataForIntent.put(
        new Intent.FilterComparison(intent), new ServiceConnectionDataWrapper(name, service));
  }

  protected boolean bindService(
      Intent intent, int flags, Executor executor, ServiceConnection serviceConnection) {
    return bindService(
        intent, flags, serviceConnection, new ExecutorServiceCallbackScheduler(executor));
  }

  protected boolean bindService(
      final Intent intent, final ServiceConnection serviceConnection, int flags) {
    return bindService(intent, flags, serviceConnection, new HandlerCallbackScheduler());
  }

  private boolean bindService(
      final Intent intent,
      int flags,
      final ServiceConnection serviceConnection,
      ServiceCallbackScheduler serviceCallbackScheduler) {
    boundServiceConnections.add(serviceConnection);
    unboundServiceConnections.remove(serviceConnection);
    if (exceptionForBindService != null) {
      throw exceptionForBindService;
    }
    final Intent.FilterComparison filterComparison = new Intent.FilterComparison(intent);
    final ServiceConnectionDataWrapper serviceConnectionDataWrapper =
        getServiceConnectionDataWrapper(intent);
    if (unbindableActions.contains(intent.getAction())
        || unbindableComponents.contains(intent.getComponent())
        || unbindableComponents.contains(
            serviceConnectionDataWrapper.componentNameForBindService)) {
      return false;
    }
    startedServices.add(filterComparison);
    if (RealBoundServices.isEnabled()
        && !serviceConnectionDataForIntent.containsKey(filterComparison)
        && defaultServiceConnectionData.componentNameForBindService == null
        && defaultServiceConnectionData.binderForBindService == null
        && realBoundServices.tryBind(
            intent, flags, serviceConnection, serviceCallbackScheduler::schedule)) {
      return true;
    }
    Runnable onServiceConnectedRunnable =
        () -> {
          serviceConnectionDataForServiceConnection.put(
              serviceConnection, serviceConnectionDataWrapper);
          serviceConnection.onServiceConnected(
              serviceConnectionDataWrapper.componentNameForBindService,
              serviceConnectionDataWrapper.binderForBindService);
        };

    if (bindServiceCallsOnServiceConnectedInline) {
      onServiceConnectedRunnable.run();
    } else {
      serviceCallbackScheduler.schedule(onServiceConnectedRunnable);
    }
    return true;
  }

  protected ServiceConnectionDataWrapper getServiceConnectionDataWrapper(Intent intent) {
    return serviceConnectionDataForIntent.getOrDefault(
        new Intent.FilterComparison(intent), defaultServiceConnectionData);
  }

  protected void setUnbindServiceCallsOnServiceDisconnected(boolean flag) {
    unbindServiceCallsOnServiceDisconnected = flag;
  }

  protected void unbindService(final ServiceConnection serviceConnection) {
    if (unbindServiceShouldThrowIllegalArgument) {
      throw new IllegalArgumentException();
    }

    unboundServiceConnections.add(serviceConnection);
    boundServiceConnections.remove(serviceConnection);
    if (realBoundServices.unbind(serviceConnection)) {
      return;
    }
    Handler handler = new Handler(Looper.getMainLooper());
    handler.post(() -> {
      final ServiceConnectionDataWrapper serviceConnectionDataWrapper;
      if (serviceConnectionDataForServiceConnection.containsKey(serviceConnection)) {
        serviceConnectionDataWrapper =
            serviceConnectionDataForServiceConnection.get(serviceConnection);
      } else {
        serviceConnectionDataWrapper = defaultServiceConnectionData;
      }
      if (unbindServiceCallsOnServiceDisconnected) {
        Logger.warn(
            "Configured to call onServiceDisconnected when unbindService is called. This is"
                + " not accurate Android behavior. Please update your tests and call"
                + " ShadowApplication#setUnbindServiceCallsOnServiceDisconnected(false). This"
                + " will become default behavior in the future, which may break your tests if"
                + " you are expecting this inaccurate behavior.");
        serviceConnection.onServiceDisconnected(
            serviceConnectionDataWrapper.componentNameForBindService);
      }
    });
  }

  protected List<ServiceConnection> getBoundServiceConnections() {
    return boundServiceConnections;
  }

  void setUnbindServiceShouldThrowIllegalArgument(boolean flag) {
    unbindServiceShouldThrowIllegalArgument = flag;
  }

  void setThrowInBindService(SecurityException e) {
    exceptionForBindService = e;
  }

  void setBindServiceCallsOnServiceConnectedDirectly(
      boolean bindServiceCallsOnServiceConnectedInline) {
    this.bindServiceCallsOnServiceConnectedInline = bindServiceCallsOnServiceConnectedInline;
  }

  protected List<ServiceConnection> getUnboundServiceConnections() {
    return unboundServiceConnections;
  }

  void declareActionUnbindable(String action) {
    unbindableActions.add(action);
  }

  void declareComponentUnbindable(ComponentName component) {
    requireNonNull(component);
    unbindableComponents.add(component);
  }

  public List<String> getUnbindableActions() {
    return unbindableActions;
  }

  List<ComponentName> getUnbindableComponents() {
    return unbindableComponents;
  }

  /**
   * Consumes the oldest {@code Intent} started by {@link #startService(android.content.Intent)} and
   * returns it.
   *
   * @return the oldest started {@code Intent}
   */
  Intent getNextStartedService() {
    if (startedServices.isEmpty()) {
      return null;
    } else {
      return startedServices.remove(0).getIntent();
    }
  }

  /**
   * Returns the oldest {@code Intent} started by {@link #startService(android.content.Intent)}
   * without consuming it.
   *
   * @return the oldest started {@code Intent}
   */
  Intent peekNextStartedService() {
    if (startedServices.isEmpty()) {
      return null;
    } else {
      return startedServices.get(0).getIntent();
    }
  }

  /** Clears all {@code Intent} started by {@link #startService(android.content.Intent)}. */
  void clearStartedServices() {
    startedServices.clear();
  }

  /**
   * Returns all {@code Intent} started by {@link #startService(android.content.Intent)} without
   * consuming them.
   *
   * @return the list of {@code Intent}
   */
  List<Intent> getAllStartedServices() {
    ArrayList<Intent> startedServicesIntents = new ArrayList<>();
    for (Intent.FilterComparison filterComparison : startedServices) {
      startedServicesIntents.add(filterComparison.getIntent());
    }
    return startedServicesIntents;
  }

  /**
   * Consumes the {@code Intent} requested to stop a service by {@link
   * #stopService(android.content.Intent)} from the bottom of the stack of stop requests.
   */
  Intent getNextStoppedService() {
    if (stoppedServices.isEmpty()) {
      return null;
    } else {
      return stoppedServices.remove(0).getIntent();
    }
  }

  void sendStickyBroadcast(Intent intent, Context context) {
    stickyIntents.put(intent.getAction(), intent);
    sendBroadcast(intent, context);
  }

  void sendBroadcast(Intent intent, Context context) {
    sendBroadcastWithPermission(
        intent, /* userHandle= */ null, /* receiverPermission= */ null, context);
  }

  Intent registerReceiver(
      BroadcastReceiver receiver, IntentFilter filter, int flags, Context context) {
    return registerReceiver(receiver, filter, null, null, flags, context);
  }

  Intent registerReceiver(
      BroadcastReceiver receiver,
      IntentFilter filter,
      String broadcastPermission,
      Handler scheduler,
      int flags,
      Context context) {
    return registerReceiverWithContext(
        receiver, filter, broadcastPermission, scheduler, flags, context);
  }

  /** Whether every action {@code filter} has is a protected broadcast, as the system checks. */
  private static boolean isOnlyForProtectedBroadcasts(IntentFilter filter) {
    for (int i = 0; i < filter.countActions(); i++) {
      if (!protectedBroadcasts().contains(filter.getAction(i))) {
        return false;
      }
    }
    return true;
  }

  private static volatile Set<String> protectedBroadcasts;

  /**
   * The broadcasts the framework's manifest declares with {@code <protected-broadcast>}, which only
   * the system may send; empty if the manifest cannot be read.
   */
  private static Set<String> protectedBroadcasts() {
    Set<String> broadcasts = protectedBroadcasts;
    if (broadcasts == null) {
      broadcasts = new HashSet<>();
      try (XmlResourceParser parser =
          Resources.getSystem().getAssets().openXmlResourceParser("AndroidManifest.xml")) {
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT) {
          if (type == XmlPullParser.START_TAG && parser.getName().equals("protected-broadcast")) {
            String name = parser.getAttributeValue(ANDROID_NAMESPACE, "name");
            if (name != null) {
              broadcasts.add(name);
            }
          }
        }
      } catch (IOException | XmlPullParserException | RuntimeException e) {
        Log.w(TAG, "Could not read the framework's protected broadcasts", e);
      }
      protectedBroadcasts = broadcasts = Collections.unmodifiableSet(broadcasts);
    }
    return broadcasts;
  }

  private static final String ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android";

  private static boolean validateReceiverExportFlags() {
    return Boolean.getBoolean("robolectric.validateReceiverExportFlags");
  }

  Intent registerReceiverWithContext(
      BroadcastReceiver receiver,
      IntentFilter filter,
      String broadcastPermission,
      Handler scheduler,
      int flags,
      Context context) {
    // See ActivityManagerService#registerReceiverWithFeature.
    if (validateReceiverExportFlags()
        && RuntimeEnvironment.getApiLevel() >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      final boolean explicitExportStateDefined =
          (flags & (Context.RECEIVER_EXPORTED | Context.RECEIVER_NOT_EXPORTED)) != 0;
      if (((flags & Context.RECEIVER_EXPORTED) != 0)
          && ((flags & Context.RECEIVER_NOT_EXPORTED) != 0)) {
        throw new IllegalArgumentException(
            "Receiver can't specify both RECEIVER_EXPORTED and RECEIVER_NOT_EXPORTED flag");
      }
      // DYNAMIC_RECEIVER_EXPLICIT_EXPORT_REQUIRED is enabled if targetSdk from UPSIDE_DOWN_CAKE.
      // See android.server.am.BroadcastController.
      boolean requireExplicitFlagForDynamicReceivers =
          context.getApplicationInfo().targetSdkVersion >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
      // A receiver only for protected system broadcasts, which only the system sends, needs no
      // export state.
      if (receiver != null
          && requireExplicitFlagForDynamicReceivers
          && !explicitExportStateDefined
          && !isOnlyForProtectedBroadcasts(filter)) {
        throw new SecurityException(
            context.getPackageName()
                + ": One of RECEIVER_EXPORTED or "
                + "RECEIVER_NOT_EXPORTED should be specified when a receiver "
                + "isn't being registered exclusively for system broadcasts");
      }
    }
    if (receiver != null) {
      synchronized (registeredReceivers) {
        registeredReceivers.add(
            new Wrapper(receiver, filter, context, broadcastPermission, scheduler, flags));
      }
    }
    return processStickyIntents(filter, receiver, context);
  }

  private Intent processStickyIntents(
      IntentFilter filter, BroadcastReceiver receiver, Context context) {
    Intent result = null;
    for (Intent stickyIntent : stickyIntents.values()) {
      if (filter.matchAction(stickyIntent.getAction())) {
        if (result == null) {
          result = stickyIntent;
        }
        if (receiver != null) {
          receiver.setPendingResult(ShadowBroadcastPendingResult.createSticky(stickyIntent));
          receiver.onReceive(context, stickyIntent);
          receiver.setPendingResult(null);
        } else if (result != null) {
          break;
        }
      }
    }
    return result;
  }

  void unregisterReceiver(BroadcastReceiver broadcastReceiver) {
    boolean found = false;

    synchronized (registeredReceivers) {
      Iterator<Wrapper> iterator = registeredReceivers.iterator();
      while (iterator.hasNext()) {
        Wrapper wrapper = iterator.next();
        if (wrapper.broadcastReceiver == broadcastReceiver) {
          iterator.remove();
          found = true;
        }
      }
    }

    if (!found) {
      throw new IllegalArgumentException("Receiver not registered: " + broadcastReceiver);
    }
  }

  void clearRegisteredReceivers() {
    synchronized (registeredReceivers) {
      registeredReceivers.clear();
    }
  }

  /**
   * @deprecated use PackageManager.queryBroadcastReceivers instead
   */
  @Deprecated
  boolean hasReceiverForIntent(Intent intent) {
    synchronized (registeredReceivers) {
      for (Wrapper wrapper : registeredReceivers) {
        if (wrapper.intentFilter.matchAction(intent.getAction())) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * @deprecated use PackageManager.queryBroadcastReceivers instead
   */
  @Deprecated
  List<BroadcastReceiver> getReceiversForIntent(Intent intent) {
    ArrayList<BroadcastReceiver> broadcastReceivers = new ArrayList<>();

    synchronized (registeredReceivers) {
      for (Wrapper wrapper : registeredReceivers) {
        if (wrapper.intentFilter.matchAction(intent.getAction())) {
          broadcastReceivers.add(wrapper.getBroadcastReceiver());
        }
      }
    }
    return broadcastReceivers;
  }

  /**
   * @return copy of the list of {@link Wrapper}s for registered receivers
   */
  ImmutableList<Wrapper> getRegisteredReceivers() {
    ImmutableList<Wrapper> copy;
    synchronized (registeredReceivers) {
      copy = ImmutableList.copyOf(registeredReceivers);
    }

    return copy;
  }

  int checkPermission(String permission, int pid, int uid) {
    return checkPermission(permission, pid, uid, Context.DEVICE_ID_DEFAULT);
  }

  int checkPermission(String permission, int pid, int uid, int deviceId) {
    if (pid == -1) {
      for (Map.Entry<PermissionKey, Set<String>> entry : grantedPermissionsMap.entrySet()) {
        if (entry.getKey().deviceId() == deviceId
            && entry.getKey().uid() == uid
            && entry.getValue().contains(permission)) {
          return PERMISSION_GRANTED;
        }
      }
      return PERMISSION_DENIED;
    } else {
      Set<String> grantedPermissions =
          grantedPermissionsMap.get(PermissionKey.create(deviceId, pid, uid));
      return grantedPermissions != null && grantedPermissions.contains(permission)
          ? PERMISSION_GRANTED
          : PERMISSION_DENIED;
    }
  }

  void grantPermissions(String... permissionNames) {
    grantPermissions(Context.DEVICE_ID_DEFAULT, Process.myPid(), Process.myUid(), permissionNames);
  }

  void grantPermissions(int pid, int uid, String... permissions) {
    grantPermissions(Context.DEVICE_ID_DEFAULT, pid, uid, permissions);
  }

  void grantPermissions(int deviceId, int pid, int uid, String... permissions) {
    PermissionKey key = PermissionKey.create(deviceId, pid, uid);
    Set<String> grantedPermissions =
        grantedPermissionsMap.computeIfAbsent(key, k -> new HashSet<>());
    Collections.addAll(grantedPermissions, permissions);
  }

  void denyPermissions(String... permissionNames) {
    denyPermissions(Context.DEVICE_ID_DEFAULT, Process.myPid(), Process.myUid(), permissionNames);
  }

  void denyPermissions(int pid, int uid, String... permissions) {
    denyPermissions(Context.DEVICE_ID_DEFAULT, pid, uid, permissions);
  }

  void denyPermissions(int deviceId, int pid, int uid, String... permissions) {
    PermissionKey key = PermissionKey.create(deviceId, pid, uid);
    Set<String> grantedPermissions = grantedPermissionsMap.get(key);
    if (grantedPermissions != null) {
      for (String permissionName : permissions) {
        grantedPermissions.remove(permissionName);
      }
    }
  }

  void grantUriPermission(Context context, String toPackage, Uri uri, int modeFlags) {
    checkArgument(toPackage != null, "null target");
    checkArgument(
        (modeFlags & ~ALLOWED_URI_MODE_FLAGS) == 0,
        "Requested flags 0x%s, but only 0x%s are allowed",
        Integer.toHexString(modeFlags),
        Integer.toHexString(ALLOWED_URI_MODE_FLAGS));
    // Matches UriGrantsManagerService.checkGrantUriPermissionFromIntentUnlocked, which silently
    // ignores null URIs, non-content:// URIs, and modeFlags without read/write access bits.
    if (uri == null) {
      Log.w(TAG, "grantUriPermission: null uri");
      return;
    }
    int accessFlags = modeFlags & ACCESS_URI_MODE_FLAGS;
    if (accessFlags == 0) {
      Log.w(TAG, "grantUriPermission: invalid modeFlags " + modeFlags);
      return;
    }
    if (!Objects.equals(uri.getScheme(), ContentResolver.SCHEME_CONTENT)) {
      Log.w(TAG, "grantUriPermission: non-content URI " + uri);
      return;
    }
    int targetUid;
    try {
      targetUid = context.getPackageManager().getPackageUid(toPackage, 0);
    } catch (NameNotFoundException e) {
      Log.w(TAG, "grantUriPermission: unknown target package " + toPackage, e);
      return;
    }
    int sourceUserId = ContentProvider.getUserIdFromUri(uri, context.getUserId());
    Uri normalizedUri = ContentProvider.getUriWithoutUserId(uri);
    int persistableAccessFlags =
        (modeFlags & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0 ? accessFlags : 0;
    boolean isPrefix = (modeFlags & Intent.FLAG_GRANT_PREFIX_URI_PERMISSION) != 0;
    synchronized (grantedUriPermissions) {
      List<UriGrant> matches =
          findMatchingUriGrants(grant ->
              grant.matchesGrant(targetUid, toPackage, sourceUserId, normalizedUri, isPrefix));
      if (matches.isEmpty()) {
        grantedUriPermissions.add(
            new UriGrant(
                targetUid,
                toPackage,
                sourceUserId,
                normalizedUri,
                isPrefix,
                accessFlags,
                persistableAccessFlags));
      } else {
        matches.get(0).addFlags(accessFlags, persistableAccessFlags);
      }
    }
  }

  void revokeUriPermission(Context context, @Nullable String toPackage, Uri uri, int modeFlags) {
    int accessFlags = modeFlags & ACCESS_URI_MODE_FLAGS;
    if (uri == null || accessFlags == 0) {
      Log.w(
          TAG,
          "revokeUriPermission: ignoring revoke for pkg="
              + toPackage
              + ", uri="
              + uri
              + ", modeFlags=0x"
              + Integer.toHexString(modeFlags));
      return;
    }
    int sourceUserId = ContentProvider.getUserIdFromUri(uri, context.getUserId());
    Uri normalizedUri = ContentProvider.getUriWithoutUserId(uri);
    synchronized (grantedUriPermissions) {
      for (UriGrant grant :
          findMatchingUriGrants(
              grant -> grant.matchesRevoke(toPackage, sourceUserId, normalizedUri))) {
        grant.removeFlags(accessFlags);
      }
    }
  }

  int checkUriPermission(Context context, Uri uri, int pid, int uid, int modeFlags) {
    if (uid == Process.ROOT_UID) {
      return PERMISSION_GRANTED;
    }
    int requiredFlags = modeFlags & ACCESS_URI_MODE_FLAGS;
    if (uri == null || requiredFlags == 0) {
      Log.w(
          TAG,
          "checkUriPermission: returning PERMISSION_DENIED for uri="
              + uri
              + ", modeFlags=0x"
              + Integer.toHexString(modeFlags));
      return PERMISSION_DENIED;
    }
    boolean requirePersistable = (modeFlags & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0;
    int sourceUserId = ContentProvider.getUserIdFromUri(uri, context.getUserId());
    Uri normalizedUri = ContentProvider.getUriWithoutUserId(uri);
    for (UriGrant grant : grantedUriPermissions) {
      if (grant.matchesCheck(uid, sourceUserId, normalizedUri)
          && grant.hasFlags(requiredFlags, requirePersistable)) {
        return PERMISSION_GRANTED;
      }
    }
    return PERMISSION_DENIED;
  }

  int[] checkUriPermissions(Context context, List<Uri> uris, int pid, int uid, int modeFlags) {
    requireNonNull(uris, "uris must not be null");
    int[] results = new int[uris.size()];
    for (int i = 0; i < uris.size(); i++) {
      results[i] = checkUriPermission(context, uris.get(i), pid, uid, modeFlags);
    }
    return results;
  }

  private List<UriGrant> findMatchingUriGrants(Predicate<UriGrant> predicate) {
    List<UriGrant> matches = new ArrayList<>();
    for (UriGrant grant : grantedUriPermissions) {
      if (predicate.test(grant)) {
        matches.add(grant);
      }
    }
    return matches;
  }

  private Handler getMainHandler(Context context) {
    if (mainHandler == null) {
      mainHandler = new Handler(context.getMainLooper());
    }
    return mainHandler;
  }

  /** Reflector interface for {@link Instrumentation}'s internals. */
  @ForType(Instrumentation.class)
  public interface InstrumentationReflector {
    void init(
        ActivityThread thread,
        Context instrContext,
        Context appContext,
        ComponentName component,
        @WithType("android.app.IInstrumentationWatcher") Object watcher,
        @WithType("android.app.IUiAutomationConnection") Object uiAutomationConnection);

    @Accessor("mComponent")
    void setComponent(ComponentName component);

    @Direct
    ActivityResult execStartActivity(
        Context who,
        IBinder contextThread,
        IBinder token,
        Activity target,
        Intent intent,
        int requestCode,
        Bundle options);

    @Direct
    ActivityResult execStartActivity(
        Context who,
        IBinder contextThread,
        IBinder token,
        String target,
        Intent intent,
        int requestCode,
        Bundle options);

    ActivityResult execStartActivity(
        Context who,
        IBinder contextThread,
        IBinder token,
        Activity target,
        Intent intent,
        int requestCode,
        Bundle options,
        UserHandle user);

    ActivityResult execStartActivity(
        Context who,
        IBinder contextThread,
        IBinder token,
        String target,
        Intent intent,
        int requestCode,
        Bundle options,
        UserHandle user);
  }

  private static final class BroadcastResultHolder {
    private final int resultCode;
    private final String resultData;
    private final Bundle resultExtras;

    private BroadcastResultHolder(int resultCode, String resultData, Bundle resultExtras) {
      this.resultCode = resultCode;
      this.resultData = resultData;
      this.resultExtras = resultExtras;
    }

    private static ListenableFuture<BroadcastResultHolder> transform(
        BroadcastReceiver.PendingResult result) {
      ShadowBroadcastPendingResult shadowBroadcastPendingResult = Shadow.extract(result);
      return Futures.transform(
          shadowBroadcastPendingResult.getFuture(),
          pendingResult ->
              new BroadcastResultHolder(
                  pendingResult.getResultCode(),
                  pendingResult.getResultData(),
                  pendingResult.getResultExtras(false)),
          directExecutor());
    }
  }

  /** Contains the necessary information for imitating proper Android service binding. */
  protected static class ServiceConnectionDataWrapper {
    public final ComponentName componentNameForBindService;
    public final IBinder binderForBindService;

    public ServiceConnectionDataWrapper(
        ComponentName componentNameForBindService, IBinder binderForBindService) {
      this.componentNameForBindService = componentNameForBindService;
      this.binderForBindService = binderForBindService;
    }
  }

  /** Handles thread on which service lifecycle callbacks are run. */
  private interface ServiceCallbackScheduler {
    void schedule(Runnable runnable);
  }

  private static final class ExecutorServiceCallbackScheduler implements ServiceCallbackScheduler {
    private final Executor executor;

    ExecutorServiceCallbackScheduler(Executor executor) {
      this.executor = executor;
    }

    @Override
    public void schedule(Runnable runnable) {
      executor.execute(runnable);
    }
  }

  private static final class HandlerCallbackScheduler implements ServiceCallbackScheduler {
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    public void schedule(Runnable runnable) {
      mainHandler.post(runnable);
    }
  }

  static final class TargetAndRequestCode {
    final String target;
    final int requestCode;

    private TargetAndRequestCode(String target, int requestCode) {
      this.target = target;
      this.requestCode = requestCode;
    }
  }

  public static Instrumentation getInstrumentation() {
    ActivityThread activityThread = (ActivityThread) RuntimeEnvironment.getActivityThread();
    if (activityThread != null) {
      return activityThread.getInstrumentation();
    }
    return null;
  }

  /**
   * Executes a runnable depending on the LooperMode.
   *
   * <p>For INSTRUMENTATION_TEST mode, will post the runnable to the instrumentation thread and
   * block the caller's thread until that runnable is executed.
   *
   * <p>For other modes, simply executes the runnable.
   *
   * @param runnable a runnable to be executed
   */
  public static void runOnMainSyncNoIdle(Runnable runnable) {
    if (ShadowLooper.hasTestThread() && Looper.myLooper() != Looper.getMainLooper()) {
      requireNonNull(getInstrumentation()).runOnMainSync(runnable);
    } else {
      runnable.run();
    }
  }

  @ForType(UiAutomation.class)
  interface UiAutomationReflector {
    @Constructor
    UiAutomation newInstance(
        Looper looper, @WithType("android.app.IUiAutomationConnection") Object connection);
  }

  @AutoValue
  abstract static class PermissionKey {
    abstract int deviceId();

    abstract int pid();

    abstract int uid();

    static PermissionKey create(int deviceId, int pid, int uid) {
      return new AutoValue_ShadowInstrumentation_PermissionKey(deviceId, pid, uid);
    }
  }

  private static final class UriGrant {
    final int targetUid;
    final String targetPkg;
    final int sourceUserId;
    final Uri uri;

    /**
     * Whether this grant was created with {@link Intent#FLAG_GRANT_PREFIX_URI_PERMISSION}, allowing
     * access to any URI whose path has {@link #uri} as a segment prefix.
     */
    final boolean isPrefix;

    @GuardedBy("this")
    private int modeFlags;

    @GuardedBy("this")
    private int persistableFlags;

    UriGrant(
        int targetUid,
        String targetPkg,
        int sourceUserId,
        Uri uri,
        boolean isPrefix,
        int modeFlags,
        int persistableFlags) {
      this.targetUid = targetUid;
      this.targetPkg = targetPkg;
      this.sourceUserId = sourceUserId;
      this.uri = uri;
      this.isPrefix = isPrefix;
      this.modeFlags = modeFlags;
      this.persistableFlags = persistableFlags;
    }

    synchronized void addFlags(int flags, int persistableAccessFlags) {
      modeFlags |= flags;
      if (persistableAccessFlags != 0) {
        persistableFlags |= persistableAccessFlags;
      }
    }

    synchronized void removeFlags(int flags) {
      modeFlags &= ~flags;
      persistableFlags &= ~flags;
    }

    synchronized boolean hasFlags(int flags, boolean requirePersistable) {
      return (modeFlags & flags) == flags
          && (!requirePersistable || (persistableFlags & flags) == flags);
    }

    boolean matchesGrant(int uid, String pkg, int sourceUserId, Uri candidateUri, boolean prefix) {
      return targetUid == uid
          && targetPkg.equals(pkg)
          && this.sourceUserId == sourceUserId
          && isPrefix == prefix
          && matchesUri(uri, candidateUri, /* allowPrefix= */ false);
    }

    boolean matchesRevoke(@Nullable String pkg, int sourceUserId, Uri revokedUri) {
      return (pkg == null || targetPkg.equals(pkg))
          && this.sourceUserId == sourceUserId
          && matchesUri(uri, revokedUri, /* allowPrefix= */ true);
    }

    boolean matchesCheck(int uid, int sourceUserId, Uri checkedUri) {
      return targetUid == uid
          && this.sourceUserId == sourceUserId
          && matchesUri(checkedUri, uri, /* allowPrefix= */ isPrefix);
    }

    private static boolean matchesUri(Uri targetUri, Uri baseUri, boolean allowPrefix) {
      return allowPrefix ? targetUri.isPathPrefixMatch(baseUri) : targetUri.equals(baseUri);
    }
  }
}
