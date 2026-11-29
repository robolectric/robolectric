package org.robolectric.shadows;

import static android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_GONE;
import static android.os.Build.VERSION_CODES.O;
import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.R;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static java.util.stream.Collectors.toCollection;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.annotation.RequiresApi;
import android.annotation.RequiresPermission;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.app.ApplicationStartInfo;
import android.app.IActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ConfigurationInfo;
import android.content.pm.IPackageDataObserver;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.hardware.display.DisplayManagerGlobal;
import android.os.Build.VERSION_CODES;
import android.os.Handler;
import android.os.LocaleList;
import android.os.Process;
import android.os.UserHandle;
import android.util.ArrayMap;
import android.util.SparseIntArray;
import android.view.Display;
import android.view.DisplayInfo;
import com.google.common.base.Preconditions;
import com.google.common.primitives.Ints;
import com.google.errorprone.annotations.CanIgnoreReturnValue;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.HiddenApi;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.annotation.Resetter;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import org.robolectric.util.reflector.Constructor;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.WithType;

/** Shadow for {@link android.app.ActivityManager} */
@Implements(ActivityManager.class)
public class ShadowActivityManager {
  private int memoryClass = 16;
  private static String backgroundPackage;
  private static ActivityManager.MemoryInfo memoryInfo;
  private static final List<ActivityManager.AppTask> appTasks = new CopyOnWriteArrayList<>();
  private static final List<ActivityManager.RecentTaskInfo> recentTasks =
      new CopyOnWriteArrayList<>();
  private static final List<ActivityManager.RunningTaskInfo> tasks = new CopyOnWriteArrayList<>();
  private static final List<ActivityManager.RunningServiceInfo> services =
      new CopyOnWriteArrayList<>();
  private static final List<ActivityManager.RunningAppProcessInfo> processes =
      new CopyOnWriteArrayList<>();
  private static final Map<Integer, Set<String>> forceStoppedPackages = new ConcurrentHashMap<>();
  private static final List<ImportanceListener> importanceListeners = new CopyOnWriteArrayList<>();
  private static final SparseIntArray uidImportances = new SparseIntArray();
  @RealObject private ActivityManager realObject;
  private static Boolean isLowRamDeviceOverride = null;
  private int lockTaskModeState = ActivityManager.LOCK_TASK_MODE_NONE;
  private boolean isBackgroundRestricted;
  private static final Deque<Object> appExitInfoList = new ArrayDeque<>();
  private static final List<Object> historicalProcessStartReasons = new CopyOnWriteArrayList<>();
  private ConfigurationInfo configurationInfo;
  private Context context;
  private static final ArrayList<Locale> supportedLocales = new ArrayList<>();
  private LocaleList deviceLocales;
  private String anrReason;

  @Implementation
  protected void __constructor__(Context context, Handler handler) {
    Shadow.invokeConstructor(
        ActivityManager.class,
        realObject,
        ClassParameter.from(Context.class, context),
        ClassParameter.from(Handler.class, handler));
    this.context = context;
    addProcessOnce(context.getPackageName());
  }

  /**
   * Lists the app's process once. There is an {@code ActivityManager} for every context, and each
   * used to add the process again, so the list grew with every activity or service context.
   */
  private static void addProcessOnce(String processName) {
    synchronized (processes) {
      for (ActivityManager.RunningAppProcessInfo info : processes) {
        if (processName.equals(info.processName)) {
          return;
        }
      }
      ActivityManager.RunningAppProcessInfo processInfo =
          new ActivityManager.RunningAppProcessInfo();
      fillInProcessInfo(processInfo);
      processInfo.processName = processName;
      processInfo.pkgList = new String[] {processName};
      processes.add(processInfo);
    }
  }

  @Implementation
  protected int getMemoryClass() {
    return memoryClass;
  }

  @Implementation
  protected static boolean isUserAMonkey() {
    return false;
  }

  @Implementation
  @HiddenApi
  @RequiresPermission(
      anyOf = {
        "android.permission.INTERACT_ACROSS_USERS",
        "android.permission.INTERACT_ACROSS_USERS_FULL"
      })
  protected static int getCurrentUser() {
    return UserHandle.myUserId();
  }

  @Implementation
  protected List<ActivityManager.RunningTaskInfo> getRunningTasks(int maxNum) {
    return tasks;
  }

  /**
   * For tests, returns the list of {@link android.app.ActivityManager.AppTask} set using {@link
   * #setAppTasks(List)}. Returns empty list if nothing is set.
   *
   * @see #setAppTasks(List)
   * @return List of current AppTask.
   */
  @Implementation
  protected List<ActivityManager.AppTask> getAppTasks() {
    return appTasks;
  }

  /**
   * For tests, returns the list of {@link android.app.ActivityManager.RecentTaskInfo} set using
   * {@link #setAppTasks(List)} with at most {@code maxNum} tasks. Returns empty list if nothing is
   * set {@code flags} is ignored.
   *
   * @see #setAppTasks(List)
   * @return List of current AppTask.
   */
  @Implementation
  protected List<ActivityManager.RecentTaskInfo> getRecentTasks(int maxNum, int flags) {
    return recentTasks.size() > maxNum ? recentTasks.subList(0, maxNum) : recentTasks;
  }

  /**
   * Sets the current locales of the device. If the input is {@code null}, sets the {@link
   * Locale#ENGLISH} as default locale.
   */
  @Implementation(minSdk = VERSION_CODES.Q)
  protected void setDeviceLocales(LocaleList locales) {
    deviceLocales =
        locales == null ? LocaleList.forLanguageTags(Locale.ENGLISH.toLanguageTag()) : locales;
  }

  /**
   * Gets the values set by {@link #setDeviceLocales(LocaleList)}.
   *
   * @return an {@link LocaleList} object contains the current locales.
   */
  public LocaleList getDeviceLocales() {
    return deviceLocales;
  }

  @Implementation
  protected List<ActivityManager.RunningServiceInfo> getRunningServices(int maxNum) {
    return services;
  }

  @Implementation
  protected List<ActivityManager.RunningAppProcessInfo> getRunningAppProcesses() {
    // This method is explicitly documented not to return an empty list
    if (processes.isEmpty()) {
      return null;
    }
    return processes;
  }

  /** Returns information seeded by {@link #setProcesses}. */
  @Implementation
  protected static void getMyMemoryState(ActivityManager.RunningAppProcessInfo inState) {
    fillInProcessInfo(inState);
    for (ActivityManager.RunningAppProcessInfo info : processes) {
      if (info.pid == Process.myPid()) {
        inState.importance = info.importance;
        inState.lru = info.lru;
        inState.importanceReasonCode = info.importanceReasonCode;
        inState.importanceReasonPid = info.importanceReasonPid;
        inState.lastTrimLevel = info.lastTrimLevel;
        inState.pkgList = info.pkgList;
        inState.processName = info.processName;
      }
    }
  }

  private static void fillInProcessInfo(ActivityManager.RunningAppProcessInfo processInfo) {
    processInfo.pid = Process.myPid();
    processInfo.uid = Process.myUid();
  }

  @HiddenApi
  @Implementation
  protected boolean switchUser(int userid) {
    ShadowUserManager shadowUserManager =
        Shadow.extract(context.getSystemService(Context.USER_SERVICE));
    shadowUserManager.switchUser(userid);
    return true;
  }

  @Implementation(minSdk = VERSION_CODES.Q)
  protected boolean switchUser(UserHandle userHandle) {
    return switchUser(userHandle.getIdentifier());
  }

  @Implementation
  protected void killBackgroundProcesses(String packageName) {
    backgroundPackage = packageName;
  }

  @Implementation
  protected void forceStopPackage(String packageName) {
    forceStopPackageAsUser(packageName, UserHandle.myUserId());
  }

  /**
   * Returns {@code true} if package has been force stopped for the calling user.
   *
   * @param packageName The name of the package to check
   */
  public boolean isPackageForceStopped(String packageName) {
    return isPackageForceStoppedAsUser(packageName, UserHandle.myUserId());
  }

  @Implementation(minSdk = VERSION_CODES.R)
  protected void appNotResponding(String reason) {
    this.anrReason = reason;
  }

  /** Gets the reason passed to {@link ActivityManager#appNotResponding(String)}. */
  public String getAppNotRespondingReason() {
    return anrReason;
  }

  /**
   * Force stop package for a given user.
   *
   * @param packageName The name of the package to stop
   * @param userId The user to stop the package for
   */
  @HiddenApi
  @Implementation
  protected void forceStopPackageAsUser(String packageName, int userId) {
    forceStoppedPackages
        .computeIfAbsent(userId, k -> ConcurrentHashMap.newKeySet())
        .add(packageName);
  }

  /**
   * Returns {@code true} if package has been force stopped for the given user.
   *
   * @param packageName The name of the package to check
   * @param userId The user to check for
   */
  public boolean isPackageForceStoppedAsUser(String packageName, int userId) {
    Set<String> packages = forceStoppedPackages.get(userId);
    return packages != null && packages.contains(packageName);
  }

  @Implementation(maxSdk = VERSION_CODES.TIRAMISU)
  protected void getMemoryInfo(ActivityManager.MemoryInfo outInfo) {
    if (memoryInfo != null) {
      outInfo.availMem = memoryInfo.availMem;
      outInfo.lowMemory = memoryInfo.lowMemory;
      outInfo.threshold = memoryInfo.threshold;
      outInfo.totalMem = memoryInfo.totalMem;
    }
  }

  @Implementation(minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE, methodName = "getMemoryInfo")
  protected void getMemoryInfoU(ActivityManager.MemoryInfo outInfo) {
    if (memoryInfo != null) {
      outInfo.availMem = memoryInfo.availMem;
      outInfo.lowMemory = memoryInfo.lowMemory;
      outInfo.threshold = memoryInfo.threshold;
      outInfo.totalMem = memoryInfo.totalMem;
      outInfo.advertisedMem = memoryInfo.advertisedMem;
    }
  }

  @Implementation
  protected android.content.pm.ConfigurationInfo getDeviceConfigurationInfo() {
    return configurationInfo == null ? new ConfigurationInfo() : configurationInfo;
  }

  /**
   * Sets the {@link android.content.pm.ConfigurationInfo} returned by {@link
   * ActivityManager#getDeviceConfigurationInfo()}, but has no effect otherwise.
   */
  public void setDeviceConfigurationInfo(ConfigurationInfo configurationInfo) {
    this.configurationInfo = configurationInfo;
  }

  /**
   * @param tasks List of running tasks.
   */
  public void setTasks(List<ActivityManager.RunningTaskInfo> tasks) {
    ShadowActivityManager.tasks.clear();
    ShadowActivityManager.tasks.addAll(tasks);
  }

  /**
   * Sets the values to be returned by {@link #getAppTasks()}.
   *
   * @see #getAppTasks()
   * @param appTasks List of app tasks.
   */
  public void setAppTasks(List<ActivityManager.AppTask> appTasks) {
    ShadowActivityManager.appTasks.clear();
    ShadowActivityManager.appTasks.addAll(appTasks);
  }

  /**
   * Sets the values to be returned by {@link #getRecentTasks(int, int)}.
   *
   * @see #getRecentTasks(int, int)
   * @param recentTasks List of recent tasks.
   */
  public void setRecentTasks(List<ActivityManager.RecentTaskInfo> recentTasks) {
    ShadowActivityManager.recentTasks.clear();
    ShadowActivityManager.recentTasks.addAll(recentTasks);
  }

  /**
   * @param services List of running services.
   */
  public void setServices(List<ActivityManager.RunningServiceInfo> services) {
    ShadowActivityManager.services.clear();
    ShadowActivityManager.services.addAll(services);
  }

  /**
   * @param processes List of running processes.
   */
  public void setProcesses(List<ActivityManager.RunningAppProcessInfo> processes) {
    ShadowActivityManager.processes.clear();
    ShadowActivityManager.processes.addAll(processes);
  }

  /**
   * @return Get the package name of the last background processes killed.
   */
  public String getBackgroundPackage() {
    return backgroundPackage;
  }

  /**
   * @param memoryClass Set the application's memory class.
   */
  public void setMemoryClass(int memoryClass) {
    this.memoryClass = memoryClass;
  }

  /**
   * @param memoryInfo Set the application's memory info.
   */
  public void setMemoryInfo(ActivityManager.MemoryInfo memoryInfo) {
    ShadowActivityManager.memoryInfo = memoryInfo;
  }

  @Implementation(minSdk = O)
  protected static IActivityManager getService() {
    return ReflectionHelpers.createNullProxy(IActivityManager.class);
  }

  @Implementation
  protected boolean isLowRamDevice() {
    if (isLowRamDeviceOverride != null) {
      return isLowRamDeviceOverride;
    }
    return reflector(ActivityManagerReflector.class, realObject).isLowRamDevice();
  }

  /** Override the return value of isLowRamDevice(). */
  public void setIsLowRamDevice(boolean isLowRamDevice) {
    isLowRamDeviceOverride = isLowRamDevice;
  }

  /**
   * Returns whether an activity can be launched on the display: it can on any display that exists,
   * except a private display, such as a virtual display that isn't public, that another app owns.
   */
  @Implementation(minSdk = Q)
  protected boolean isActivityStartAllowedOnDisplay(Context context, int displayId, Intent intent) {
    DisplayInfo displayInfo = DisplayManagerGlobal.getInstance().getDisplayInfo(displayId);
    if (displayInfo == null) {
      return false;
    }
    return (displayInfo.flags & Display.FLAG_PRIVATE) == 0
        || context.getPackageName().equals(displayInfo.ownerPackageName);
  }

  @Implementation(minSdk = O)
  protected void addOnUidImportanceListener(
      @ClassName("android.app.ActivityManager$OnUidImportanceListener") Object listener,
      int importanceCutpoint) {
    importanceListeners.add(new ImportanceListener(listener, importanceCutpoint));
  }

  @Implementation(minSdk = VERSION_CODES.BAKLAVA)
  protected void addOnUidImportanceListener(
      @ClassName("android.app.ActivityManager$OnUidImportanceListener") Object listener,
      int importanceCutpoint,
      int[] uids) {
    importanceListeners.add(new ImportanceListener(listener, importanceCutpoint, uids));
  }

  @Implementation(minSdk = O)
  protected void removeOnUidImportanceListener(
      @ClassName("android.app.ActivityManager$OnUidImportanceListener") Object listener) {
    importanceListeners.remove(new ImportanceListener(listener));
  }

  @Implementation
  protected int getPackageImportance(String packageName) {
    try {
      return uidImportances.get(
          context.getPackageManager().getPackageUid(packageName, 0), IMPORTANCE_GONE);
    } catch (NameNotFoundException e) {
      return IMPORTANCE_GONE;
    }
  }

  @Implementation(minSdk = O)
  protected int getUidImportance(int uid) {
    return uidImportances.get(uid, IMPORTANCE_GONE);
  }

  public void setUidImportance(int uid, int importance) {
    uidImportances.put(uid, importance);
    for (ImportanceListener listener : importanceListeners) {
      listener.onUidImportanceChanged(uid, importance);
    }
  }

  @Implementation
  protected int getLockTaskModeState() {
    return lockTaskModeState;
  }

  @Implementation
  protected boolean isInLockTaskMode() {
    return getLockTaskModeState() != ActivityManager.LOCK_TASK_MODE_NONE;
  }

  /**
   * Sets lock task mode state to be reported by {@link ActivityManager#getLockTaskModeState}, but
   * has no effect otherwise.
   */
  public void setLockTaskModeState(int lockTaskModeState) {
    this.lockTaskModeState = lockTaskModeState;
  }

  @Resetter
  public static void reset() {
    backgroundPackage = null;
    memoryInfo = null;
    appTasks.clear();
    recentTasks.clear();
    tasks.clear();
    services.clear();
    processes.clear();
    forceStoppedPackages.clear();
    importanceListeners.clear();
    uidImportances.clear();
    appExitInfoList.clear();
    historicalProcessStartReasons.clear();
    isLowRamDeviceOverride = null;
    supportedLocales.clear();
  }

  /** Returns the background restriction state set by {@link #setBackgroundRestricted}. */
  @Implementation(minSdk = P)
  protected boolean isBackgroundRestricted() {
    return isBackgroundRestricted;
  }

  /**
   * Sets the background restriction state reported by {@link
   * ActivityManager#isBackgroundRestricted}, but has no effect otherwise.
   */
  public void setBackgroundRestricted(boolean isBackgroundRestricted) {
    this.isBackgroundRestricted = isBackgroundRestricted;
  }

  /**
   * Returns the matched {@link ApplicationExitInfo} added by {@link #addApplicationExitInfo}.
   * {@code packageName} is ignored.
   */
  @Implementation(minSdk = R)
  protected List</*android.app.ApplicationExitInfo*/ ?> getHistoricalProcessExitReasons(
      String packageName, int pid, int maxNum) {
    return appExitInfoList.stream()
        .filter(appExitInfo -> pid == 0 || ((ApplicationExitInfo) appExitInfo).getPid() == pid)
        .limit(maxNum == 0 ? appExitInfoList.size() : maxNum)
        .collect(toCollection(ArrayList::new));
  }

  /**
   * Adds an {@link ApplicationExitInfo} with the given information
   *
   * @deprecated Prefer using overload with {@link ApplicationExitInfoBuilder}
   */
  @Deprecated
  @RequiresApi(api = R)
  public void addApplicationExitInfo(String processName, int pid, int reason, int status) {
    ApplicationExitInfo info =
        ApplicationExitInfoBuilder.newBuilder()
            .setProcessName(processName)
            .setPid(pid)
            .setReason(reason)
            .setStatus(status)
            .build();
    addApplicationExitInfo(info);
  }

  /** Adds given {@link ApplicationExitInfo}, see {@link ApplicationExitInfoBuilder} */
  @RequiresApi(api = R)
  public void addApplicationExitInfo(Object info) {
    Preconditions.checkArgument(info instanceof ApplicationExitInfo);
    appExitInfoList.addFirst(info);
  }

  @Implementation
  protected boolean clearApplicationUserData(String packageName, IPackageDataObserver observer) {
    // The real ActivityManager calls clearApplicationUserData on the ActivityManagerService that
    // calls PackageManager#clearApplicationUserData.
    context.getPackageManager().clearApplicationUserData(packageName, observer);
    return true;
  }

  @Implementation
  protected boolean clearApplicationUserData() {
    return clearApplicationUserData(context.getPackageName(), null);
  }

  /**
   * Returns true after clearing application user data was requested by calling {@link
   * ActivityManager#clearApplicationUserData()}.
   */
  public boolean isApplicationUserDataCleared() {
    PackageManager packageManager = RuntimeEnvironment.getApplication().getPackageManager();
    return Shadow.<ShadowApplicationPackageManager>extract(packageManager)
        .getClearedApplicationUserDataPackages()
        .contains(RuntimeEnvironment.getApplication().getPackageName());
  }

  /**
   * Returns the list of {@link ApplicationStartInfo} added by {@link
   * #addHistoricalProcessStartReason}.
   */
  @Implementation(minSdk = VANILLA_ICE_CREAM)
  protected List</*android.app.ApplicationStartInfo*/ ?> getHistoricalProcessStartReasons(
      int maxNum) {
    return historicalProcessStartReasons.stream()
        .limit(maxNum)
        .collect(toCollection(ArrayList::new));
  }

  /** Adds given {@link ApplicationStartInfo}, see {@link ApplicationStartInfoBuilder}. */
  @RequiresApi(api = VANILLA_ICE_CREAM)
  public void addHistoricalProcessStartReason(Object startInfo) {
    Preconditions.checkArgument(startInfo instanceof ApplicationStartInfo);
    historicalProcessStartReasons.add(startInfo);
  }

  /** Convenience method to add a historical process start reason with just the reason code. */
  @RequiresApi(api = VANILLA_ICE_CREAM)
  public void addHistoricalProcessStartReason(int reason) {
    addHistoricalProcessStartReason(
        ApplicationStartInfoBuilder.newBuilder().setReason(reason).build());
  }

  /** Builder class for {@link ApplicationExitInfo} */
  @RequiresApi(api = R)
  public static class ApplicationExitInfoBuilder {

    private final ApplicationExitInfo instance;
    private final ShadowApplicationExitInfo shadow;

    public static ApplicationExitInfoBuilder newBuilder() {
      return new ApplicationExitInfoBuilder();
    }

    @CanIgnoreReturnValue
    public ApplicationExitInfoBuilder setDefiningUid(int uid) {
      instance.setDefiningUid(uid);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationExitInfoBuilder setDescription(String description) {
      instance.setDescription(description);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationExitInfoBuilder setImportance(int importance) {
      instance.setImportance(importance);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationExitInfoBuilder setPackageUid(int packageUid) {
      instance.setPackageUid(packageUid);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationExitInfoBuilder setPid(int pid) {
      instance.setPid(pid);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationExitInfoBuilder setProcessName(String processName) {
      instance.setProcessName(processName);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationExitInfoBuilder setProcessStateSummary(byte[] processStateSummary) {
      instance.setProcessStateSummary(processStateSummary);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationExitInfoBuilder setPss(long pss) {
      instance.setPss(pss);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationExitInfoBuilder setRealUid(int realUid) {
      instance.setRealUid(realUid);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationExitInfoBuilder setReason(int reason) {
      instance.setReason(reason);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationExitInfoBuilder setRss(long rss) {
      instance.setRss(rss);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationExitInfoBuilder setStatus(int status) {
      instance.setStatus(status);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationExitInfoBuilder setSubReason(int subReason) {
      instance.setSubReason(subReason);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationExitInfoBuilder setTimestamp(long timestamp) {
      instance.setTimestamp(timestamp);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationExitInfoBuilder setTraceInputStream(InputStream in) {
      shadow.setTraceInputStream(in);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationExitInfoBuilder setAnrInfo(Object anrInfo) {
      reflector(ApplicationExitInfoReflector.class, instance).setAnrInfo(anrInfo);
      return this;
    }

    public ApplicationExitInfo build() {
      return instance;
    }

    private ApplicationExitInfoBuilder() {
      this.instance = new ApplicationExitInfo();
      this.shadow = Shadow.extract(instance);
    }

    /** Builder class for android.app.ApplicationExitInfo.AnrInfo */
    public static class AnrInfoBuilder {
      private int anrId;
      private int anrType;
      private long timeoutMillis;
      private boolean isUserPerceptible;

      public static AnrInfoBuilder newBuilder() {
        return new AnrInfoBuilder();
      }

      @CanIgnoreReturnValue
      public AnrInfoBuilder setAnrId(int anrId) {
        this.anrId = anrId;
        return this;
      }

      @CanIgnoreReturnValue
      public AnrInfoBuilder setAnrType(int anrType) {
        this.anrType = anrType;
        return this;
      }

      @CanIgnoreReturnValue
      public AnrInfoBuilder setTimeoutMillis(long timeoutMillis) {
        this.timeoutMillis = timeoutMillis;
        return this;
      }

      @CanIgnoreReturnValue
      public AnrInfoBuilder setIsUserPerceptible(boolean isUserPerceptible) {
        this.isUserPerceptible = isUserPerceptible;
        return this;
      }

      public Object build() {
        // TODO: Remove reflection once SDK 37 is available.
        return reflector(AnrInfoReflector.class)
            .newAnrInfo(anrId, anrType, timeoutMillis, isUserPerceptible);
      }

      private AnrInfoBuilder() {}
    }
  }

  @ForType(ActivityManager.class)
  interface ActivityManagerReflector {

    @Direct
    boolean isLowRamDevice();
  }

  @ForType(ApplicationExitInfo.class)
  interface ApplicationExitInfoReflector {
    void setAnrInfo(@WithType("android.app.ApplicationExitInfo$AnrInfo") Object anrInfo);
  }

  @ForType(className = "android.app.ApplicationExitInfo$AnrInfo")
  interface AnrInfoReflector {
    @Constructor
    Object newAnrInfo(int anrId, int anrType, long timeoutMillis, boolean isUserPerceptible);
  }

  /**
   * Helper class mimicking the package-private UidObserver class inside {@link ActivityManager}.
   *
   * <p>This class is responsible for maintaining the cutpoint of the corresponding {@link
   * ActivityManager.OnUidImportanceListener} and invoking the listener only when the importance of
   * a given UID crosses the cutpoint.
   */
  private static class ImportanceListener {

    private final ActivityManager.OnUidImportanceListener listener;
    private final int importanceCutpoint;
    private final Set<Integer> uids;

    private final ArrayMap<Integer, Boolean> lastAboveCuts = new ArrayMap<>();

    ImportanceListener(Object listener) {
      this(listener, 0);
    }

    ImportanceListener(Object listener, int importanceCutpoint) {
      this.listener = (ActivityManager.OnUidImportanceListener) listener;
      this.importanceCutpoint = importanceCutpoint;
      this.uids = null;
    }

    ImportanceListener(Object listener, int importanceCutpoint, int[] uids) {
      this.listener = (ActivityManager.OnUidImportanceListener) listener;
      this.importanceCutpoint = importanceCutpoint;
      this.uids = new HashSet<>(Ints.asList(uids));
    }

    void onUidImportanceChanged(int uid, int importance) {
      if (uids != null && !uids.contains(uid)) {
        return;
      }
      Boolean isAboveCut = importance > importanceCutpoint;
      if (!isAboveCut.equals(lastAboveCuts.get(uid))) {
        lastAboveCuts.put(uid, isAboveCut);
        listener.onUidImportance(uid, importance);
      }
    }

    @Override
    public boolean equals(Object o) {
      if (this == o) {
        return true;
      }
      if (!(o instanceof ImportanceListener)) {
        return false;
      }

      ImportanceListener that = (ImportanceListener) o;
      return listener.equals(that.listener);
    }

    @Override
    public int hashCode() {
      return listener.hashCode();
    }
  }

  /**
   * Reflector interface to instantiate {@link ApplicationStartInfo} which has no public 0-arg
   * constructor.
   */
  @ForType(className = "android.app.ApplicationStartInfo")
  interface ApplicationStartInfoReflector {
    @Constructor
    Object newApplicationStartInfo();
  }

  /** Builder class for {@link ApplicationStartInfo} */
  @RequiresApi(api = VANILLA_ICE_CREAM)
  public static class ApplicationStartInfoBuilder {

    private final ApplicationStartInfo instance;

    public static ApplicationStartInfoBuilder newBuilder() {
      return new ApplicationStartInfoBuilder();
    }

    @CanIgnoreReturnValue
    public ApplicationStartInfoBuilder setDefiningUid(int uid) {
      instance.setDefiningUid(uid);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationStartInfoBuilder setIntent(Intent intent) {
      instance.setIntent(intent);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationStartInfoBuilder setLaunchMode(int launchMode) {
      instance.setLaunchMode(launchMode);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationStartInfoBuilder setPackageUid(int packageUid) {
      instance.setPackageUid(packageUid);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationStartInfoBuilder setPid(int pid) {
      instance.setPid(pid);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationStartInfoBuilder setProcessName(String processName) {
      instance.setProcessName(processName);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationStartInfoBuilder setReason(int reason) {
      instance.setReason(reason);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationStartInfoBuilder setStartType(int startType) {
      instance.setStartType(startType);
      return this;
    }

    @CanIgnoreReturnValue
    public ApplicationStartInfoBuilder setStartupState(int startupState) {
      instance.setStartupState(startupState);
      return this;
    }

    public ApplicationStartInfo build() {
      return instance;
    }

    private ApplicationStartInfoBuilder() {
      this.instance =
          (ApplicationStartInfo)
              reflector(ApplicationStartInfoReflector.class).newApplicationStartInfo();
    }
  }
}
