package org.robolectric.shadows;

import static android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND;
import static android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE;
import static android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_GONE;
import static android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE;
import static android.os.Build.VERSION_CODES.O;
import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.R;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static com.google.common.truth.Truth.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityManager.AppTask;
import android.app.ActivityManager.RecentTaskInfo;
import android.app.Application;
import android.app.ApplicationExitInfo;
import android.app.ApplicationStartInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ConfigurationInfo;
import android.content.res.Configuration;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Build.VERSION_CODES;
import android.os.LocaleList;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.system.OsConstants;
import android.util.DisplayMetrics;
import android.view.Display;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.google.android.collect.Lists;
import com.google.common.collect.ImmutableList;
import java.util.List;
import java.util.Locale;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InOrder;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.junit.rules.SetSystemPropertyRule;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.reflector.ForType;

@RunWith(AndroidJUnit4.class)
public class ShadowActivityManagerTest {
  @Rule public SetSystemPropertyRule setSystemPropertyRule = new SetSystemPropertyRule();

  private static final String PROCESS_NAME = "com.google.android.apps.app";

  private ActivityManager activityManager;
  private Application application;
  private Context context;
  private ShadowActivityManager shadowActivityManager;
  private UserManager userManager;

  @Before
  public void setUp() {
    application = ApplicationProvider.getApplicationContext();
    context = application;
    activityManager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
    shadowActivityManager = Shadow.extract(activityManager);
    userManager = (UserManager) context.getSystemService(Context.USER_SERVICE);
  }

  @Test
  public void getMemoryInfo_canGetMemoryInfoForOurProcess() {
    ActivityManager.MemoryInfo memoryInfo = new ActivityManager.MemoryInfo();
    memoryInfo.availMem = 12345;
    memoryInfo.lowMemory = true;
    memoryInfo.threshold = 10000;
    memoryInfo.totalMem = 55555;
    shadowActivityManager.setMemoryInfo(memoryInfo);
    ActivityManager.MemoryInfo fetchedMemoryInfo = new ActivityManager.MemoryInfo();
    activityManager.getMemoryInfo(fetchedMemoryInfo);
    assertThat(fetchedMemoryInfo.availMem).isEqualTo(12345);
    assertThat(fetchedMemoryInfo.lowMemory).isTrue();
    assertThat(fetchedMemoryInfo.threshold).isEqualTo(10000);
    assertThat(fetchedMemoryInfo.totalMem).isEqualTo(55555);
  }

  @Test
  @Config(minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  public void getMemoryInfo_canGetAdvertisedMem() {
    ActivityManager.MemoryInfo memoryInfo = new ActivityManager.MemoryInfo();
    memoryInfo.availMem = 12345;
    memoryInfo.lowMemory = true;
    memoryInfo.threshold = 10000;
    memoryInfo.totalMem = 55555;
    memoryInfo.advertisedMem = 66666;
    shadowActivityManager.setMemoryInfo(memoryInfo);
    ActivityManager.MemoryInfo fetchedMemoryInfo = new ActivityManager.MemoryInfo();
    activityManager.getMemoryInfo(fetchedMemoryInfo);
    assertThat(fetchedMemoryInfo.availMem).isEqualTo(12345);
    assertThat(fetchedMemoryInfo.lowMemory).isTrue();
    assertThat(fetchedMemoryInfo.threshold).isEqualTo(10000);
    assertThat(fetchedMemoryInfo.totalMem).isEqualTo(55555);
    assertThat(fetchedMemoryInfo.advertisedMem).isEqualTo(66666);
  }

  @Test
  public void getMemoryInfo_canGetMemoryInfoEvenWhenWeDidNotSetIt() {
    ActivityManager.MemoryInfo fetchedMemoryInfo = new ActivityManager.MemoryInfo();
    activityManager.getMemoryInfo(fetchedMemoryInfo);
    assertThat(fetchedMemoryInfo.lowMemory).isFalse();
  }

  @Test
  public void getRunningTasks_shouldReturnTaskList() {
    final ActivityManager.RunningTaskInfo task1 =
        buildTaskInfo(new ComponentName("org.robolectric", "Task 1"));
    final ActivityManager.RunningTaskInfo task2 =
        buildTaskInfo(new ComponentName("org.robolectric", "Task 2"));

    assertThat(activityManager.getRunningTasks(Integer.MAX_VALUE)).isEmpty();
    shadowActivityManager.setTasks(Lists.newArrayList(task1, task2));
    assertThat(activityManager.getRunningTasks(Integer.MAX_VALUE)).containsExactly(task1, task2);
  }

  @Test
  public void getAppTasks_shouldReturnAppTaskList() {
    final AppTask task1 = ShadowAppTask.newInstance();
    final AppTask task2 = ShadowAppTask.newInstance();

    assertThat(activityManager.getAppTasks()).isEmpty();
    shadowActivityManager.setAppTasks(Lists.newArrayList(task1, task2));
    assertThat(activityManager.getAppTasks()).containsExactly(task1, task2);
  }

  @Test
  public void testRecentTasks_shouldReturnTaskList() {
    RecentTaskInfo taskInfo1 = new RecentTaskInfo();
    taskInfo1.id = 123;
    RecentTaskInfo taskInfo2 = new RecentTaskInfo();
    taskInfo1.id = 234;
    RecentTaskInfo taskInfo3 = new RecentTaskInfo();
    taskInfo1.id = 345;

    assertThat(activityManager.getRecentTasks(Integer.MAX_VALUE, 0)).isEmpty();
    shadowActivityManager.setRecentTasks(Lists.newArrayList(taskInfo1, taskInfo2, taskInfo3));
    assertThat(activityManager.getRecentTasks(2, 0))
        .containsExactly(taskInfo1, taskInfo2)
        .inOrder();
    assertThat(activityManager.getRecentTasks(Integer.MAX_VALUE, 0))
        .containsExactly(taskInfo1, taskInfo2, taskInfo3)
        .inOrder();
  }

  @Test
  public void getRunningAppProcesses_withSeveralContexts_listsTheAppOnce() {
    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      ActivityManager fromActivity = controller.get().getSystemService(ActivityManager.class);
      ActivityManager fromNewContext =
          application
              .createConfigurationContext(new Configuration())
              .getSystemService(ActivityManager.class);

      assertThat(fromActivity.getRunningAppProcesses()).hasSize(1);
      assertThat(fromNewContext.getRunningAppProcesses()).hasSize(1);
      assertThat(activityManager.getRunningAppProcesses()).hasSize(1);
    }
  }

  @Test
  public void getRunningAppProcesses_shouldReturnProcessList() {
    final ActivityManager.RunningAppProcessInfo process1 =
        buildProcessInfo(new ComponentName("org.robolectric", "Process 1"));
    final ActivityManager.RunningAppProcessInfo process2 =
        buildProcessInfo(new ComponentName("org.robolectric", "Process 2"));

    assertThat(activityManager.getRunningAppProcesses()).hasSize(1);
    ActivityManager.RunningAppProcessInfo myInfo = activityManager.getRunningAppProcesses().get(0);
    assertThat(myInfo.pid).isEqualTo(android.os.Process.myPid());
    assertThat(myInfo.uid).isEqualTo(android.os.Process.myUid());
    assertThat(myInfo.processName).isEqualTo(application.getBaseContext().getPackageName());
    shadowActivityManager.setProcesses(Lists.newArrayList(process1, process2));
    assertThat(activityManager.getRunningAppProcesses()).containsExactly(process1, process2);
  }

  @Test
  public void getRunningServices_shouldReturnServiceList() {
    final ActivityManager.RunningServiceInfo service1 =
        buildServiceInfo(new ComponentName("org.robolectric", "Service 1"));
    final ActivityManager.RunningServiceInfo service2 =
        buildServiceInfo(new ComponentName("org.robolectric", "Service 2"));

    assertThat(activityManager.getRunningServices(Integer.MAX_VALUE)).isEmpty();
    shadowActivityManager.setServices(Lists.newArrayList(service1, service2));
    assertThat(activityManager.getRunningServices(Integer.MAX_VALUE))
        .containsExactly(service1, service2);
  }

  @Test
  public void getMemoryClass_shouldWork() {
    assertThat(activityManager.getMemoryClass()).isEqualTo(16);

    shadowActivityManager.setMemoryClass(42);
    assertThat(activityManager.getMemoryClass()).isEqualTo(42);
  }

  @Test
  public void killBackgroundProcesses_shouldWork() {
    assertThat(shadowActivityManager.getBackgroundPackage()).isNull();

    activityManager.killBackgroundProcesses("org.robolectric");
    assertThat(shadowActivityManager.getBackgroundPackage()).isEqualTo("org.robolectric");
  }

  @Test
  public void forceStopPackage_shouldRecordPackageAsStopped() {
    String packageName = "com.foo.bar";
    assertThat(shadowActivityManager.isPackageForceStopped(packageName)).isFalse();

    activityManager.forceStopPackage(packageName);
    assertThat(shadowActivityManager.isPackageForceStopped(packageName)).isTrue();
  }

  @Test
  public void forceStopPackage_shouldBeScopedToCurrentUser() {
    String packageName = "com.foo.bar";
    shadowOf(application).setSystemService(Context.USER_SERVICE, userManager);
    shadowOf(userManager).addUser(10, "user-10", 0);
    shadowOf(userManager).addUser(11, "user-11", 0);

    activityManager.switchUser(10);
    activityManager.forceStopPackage(packageName);

    assertThat(shadowActivityManager.isPackageForceStoppedAsUser(packageName, 10)).isTrue();
    assertThat(shadowActivityManager.isPackageForceStoppedAsUser(packageName, 11)).isFalse();
  }

  @Test
  public void getLauncherLargeIconDensity_shouldWork() {
    assertThat(activityManager.getLauncherLargeIconDensity()).isGreaterThan(0);
  }

  @Test
  public void isUserAMonkey_shouldReturnFalse() {
    assertThat(ActivityManager.isUserAMonkey()).isFalse();
  }

  @Test
  public void setIsLowRamDevice() {
    shadowActivityManager.setIsLowRamDevice(true);
    assertThat(activityManager.isLowRamDevice()).isTrue();
  }

  @Test
  @Config(minSdk = Config.OLDEST_SDK)
  public void getLockTaskModeState() {
    assertThat(activityManager.getLockTaskModeState())
        .isEqualTo(ActivityManager.LOCK_TASK_MODE_NONE);

    shadowActivityManager.setLockTaskModeState(ActivityManager.LOCK_TASK_MODE_LOCKED);
    assertThat(activityManager.getLockTaskModeState())
        .isEqualTo(ActivityManager.LOCK_TASK_MODE_LOCKED);
    assertThat(activityManager.isInLockTaskMode()).isTrue();
  }

  @Test
  public void getMyMemoryState() {
    ActivityManager.RunningAppProcessInfo inState = new ActivityManager.RunningAppProcessInfo();
    ActivityManager.getMyMemoryState(inState);
    assertThat(inState.uid).isEqualTo(Process.myUid());
    assertThat(inState.pid).isEqualTo(Process.myPid());
    assertThat(inState.importanceReasonCode).isEqualTo(0);
    ActivityManager.RunningAppProcessInfo setState = new ActivityManager.RunningAppProcessInfo();
    setState.uid = Process.myUid();
    setState.pid = Process.myPid();
    setState.importanceReasonCode = ActivityManager.RunningAppProcessInfo.REASON_PROVIDER_IN_USE;
    shadowActivityManager.setProcesses(ImmutableList.of(setState));
    inState = new ActivityManager.RunningAppProcessInfo();
    ActivityManager.getMyMemoryState(inState);
    assertThat(inState.importanceReasonCode)
        .isEqualTo(ActivityManager.RunningAppProcessInfo.REASON_PROVIDER_IN_USE);
  }

  @Test
  public void switchUser() {
    shadowOf(application).setSystemService(Context.USER_SERVICE, userManager);
    shadowOf(userManager).addUser(10, "secondary_user", 0);
    activityManager.switchUser(10);
    assertThat(UserHandle.myUserId()).isEqualTo(10);
  }

  @Test
  @Config(minSdk = VERSION_CODES.Q)
  public void switchUser_withUserHandle_shouldAbleToSwitchUser() {
    UserHandle userHandle = shadowOf(userManager).addUser(10, "secondary_user", 0);
    activityManager.switchUser(userHandle);
    assertThat(UserHandle.myUserId()).isEqualTo(10);
  }

  @Test
  public void getCurrentUser_default_returnZero() {
    assertThat(ActivityManager.getCurrentUser()).isEqualTo(0);
  }

  @Test
  public void getCurrentUser_nonDefault_returnValueSet() {
    shadowOf(application).setSystemService(Context.USER_SERVICE, userManager);
    shadowOf(userManager).addUser(10, "secondary_user", 0);
    activityManager.switchUser(10);

    assertThat(ActivityManager.getCurrentUser()).isEqualTo(10);
  }

  @Test
  @Config(minSdk = O)
  public void onUidImportanceListener() {
    ActivityManager.OnUidImportanceListener listener =
        mock(ActivityManager.OnUidImportanceListener.class);
    InOrder inOrder = inOrder(listener);

    activityManager.addOnUidImportanceListener(listener, IMPORTANCE_FOREGROUND_SERVICE);

    shadowOf(activityManager).setUidImportance(Process.myUid(), IMPORTANCE_FOREGROUND);
    inOrder.verify(listener).onUidImportance(Process.myUid(), IMPORTANCE_FOREGROUND);

    shadowOf(activityManager).setUidImportance(Process.myUid(), IMPORTANCE_VISIBLE);
    inOrder.verify(listener).onUidImportance(Process.myUid(), IMPORTANCE_VISIBLE);

    shadowOf(activityManager).setUidImportance(Process.myUid(), IMPORTANCE_FOREGROUND_SERVICE);
    inOrder.verify(listener).onUidImportance(Process.myUid(), IMPORTANCE_FOREGROUND_SERVICE);

    activityManager.removeOnUidImportanceListener(listener);

    shadowOf(activityManager).setUidImportance(Process.myUid(), IMPORTANCE_VISIBLE);
    inOrder.verifyNoMoreInteractions();
  }

  @Test
  @Config(minSdk = VERSION_CODES.BAKLAVA)
  public void onUidImportanceListener_withUids_shouldOnlyNotifySpecifiedUids() {
    int otherUid = Process.myUid() + 1000;
    ActivityManager.OnUidImportanceListener listener =
        mock(ActivityManager.OnUidImportanceListener.class);
    InOrder inOrder = inOrder(listener);

    activityManager.addOnUidImportanceListener(
        listener, IMPORTANCE_FOREGROUND_SERVICE, new int[] {Process.myUid()});

    shadowOf(activityManager).setUidImportance(Process.myUid(), IMPORTANCE_FOREGROUND);
    inOrder.verify(listener).onUidImportance(Process.myUid(), IMPORTANCE_FOREGROUND);

    shadowOf(activityManager).setUidImportance(Process.myUid(), IMPORTANCE_VISIBLE);
    inOrder.verify(listener).onUidImportance(Process.myUid(), IMPORTANCE_VISIBLE);

    shadowOf(activityManager).setUidImportance(Process.myUid(), IMPORTANCE_FOREGROUND_SERVICE);
    inOrder.verify(listener).onUidImportance(Process.myUid(), IMPORTANCE_FOREGROUND_SERVICE);

    shadowOf(activityManager).setUidImportance(otherUid, IMPORTANCE_FOREGROUND);
    inOrder.verifyNoMoreInteractions();

    activityManager.removeOnUidImportanceListener(listener);

    shadowOf(activityManager).setUidImportance(Process.myUid(), IMPORTANCE_VISIBLE);
    inOrder.verifyNoMoreInteractions();
  }

  @Test
  @Config(minSdk = O)
  public void getUidImportance() {
    assertThat(activityManager.getUidImportance(Process.myUid())).isEqualTo(IMPORTANCE_GONE);

    shadowOf(activityManager).setUidImportance(Process.myUid(), IMPORTANCE_FOREGROUND);
    assertThat(activityManager.getUidImportance(Process.myUid())).isEqualTo(IMPORTANCE_FOREGROUND);

    shadowOf(activityManager).setUidImportance(Process.myUid(), IMPORTANCE_VISIBLE);
    assertThat(activityManager.getUidImportance(Process.myUid())).isEqualTo(IMPORTANCE_VISIBLE);

    shadowOf(activityManager).setUidImportance(Process.myUid(), IMPORTANCE_FOREGROUND_SERVICE);
    assertThat(activityManager.getUidImportance(Process.myUid()))
        .isEqualTo(IMPORTANCE_FOREGROUND_SERVICE);
  }

  @Test
  @Config(minSdk = Config.OLDEST_SDK)
  public void getPackageImportance() {
    assertThat(activityManager.getPackageImportance(context.getPackageName()))
        .isEqualTo(IMPORTANCE_GONE);

    shadowOf(activityManager).setUidImportance(Process.myUid(), IMPORTANCE_FOREGROUND);
    assertThat(activityManager.getPackageImportance(context.getPackageName()))
        .isEqualTo(IMPORTANCE_FOREGROUND);

    shadowOf(activityManager).setUidImportance(Process.myUid(), IMPORTANCE_VISIBLE);
    assertThat(activityManager.getPackageImportance(context.getPackageName()))
        .isEqualTo(IMPORTANCE_VISIBLE);

    shadowOf(activityManager).setUidImportance(Process.myUid(), IMPORTANCE_FOREGROUND_SERVICE);
    assertThat(activityManager.getPackageImportance(context.getPackageName()))
        .isEqualTo(IMPORTANCE_FOREGROUND_SERVICE);
  }

  @Test
  @Config(minSdk = P)
  public void isBackgroundRestricted_returnsValueSet() {
    shadowActivityManager.setBackgroundRestricted(true);

    assertThat(activityManager.isBackgroundRestricted()).isTrue();
  }

  @Config(minSdk = R)
  @Test
  public void getHistoricalProcessExitReasons_noRecord_emptyListReturned() {
    List<ApplicationExitInfo> applicationExitInfoList =
        activityManager.getHistoricalProcessExitReasons(context.getPackageName(), 0, 0);

    assertThat(applicationExitInfoList).isEmpty();
  }

  @Config(minSdk = R)
  @Test
  public void getHistoricalProcessExitReasons_recordsReturnedInCorrectOrder() {
    addApplicationExitInfo(/* pid= */ 1);
    addApplicationExitInfo(/* pid= */ 2);
    addApplicationExitInfo(/* pid= */ 3);

    List<ApplicationExitInfo> applicationExitInfoList =
        activityManager.getHistoricalProcessExitReasons(
            context.getPackageName(), /* pid= */ 0, /* maxNum= */ 0);

    assertThat(applicationExitInfoList).hasSize(3);
    assertThat(applicationExitInfoList.get(0).getPid()).isEqualTo(3);
    assertThat(applicationExitInfoList.get(1).getPid()).isEqualTo(2);
    assertThat(applicationExitInfoList.get(2).getPid()).isEqualTo(1);
  }

  @Config(minSdk = R)
  @Test
  public void getHistoricalProcessExitReasons_pidSpecified_correctRecordReturned() {
    addApplicationExitInfo(/* pid= */ 1);
    addApplicationExitInfo(/* pid= */ 2);
    addApplicationExitInfo(/* pid= */ 3);

    List<ApplicationExitInfo> applicationExitInfoList =
        activityManager.getHistoricalProcessExitReasons(
            context.getPackageName(), /* pid= */ 2, /* maxNum= */ 0);

    assertThat(applicationExitInfoList).hasSize(1);
    assertThat(applicationExitInfoList.get(0).getPid()).isEqualTo(2);
  }

  @Config(minSdk = R)
  @Test
  public void getHistoricalProcessExitReasons_maxNumSpecified_correctNumberOfRecordsReturned() {
    addApplicationExitInfo(/* pid= */ 1);
    addApplicationExitInfo(/* pid= */ 2);
    addApplicationExitInfo(/* pid= */ 3);

    List<ApplicationExitInfo> applicationExitInfoList =
        activityManager.getHistoricalProcessExitReasons(
            context.getPackageName(), /* pid= */ 0, /* maxNum= */ 2);

    assertThat(applicationExitInfoList).hasSize(2);
    assertThat(applicationExitInfoList.get(0).getPid()).isEqualTo(3);
    assertThat(applicationExitInfoList.get(1).getPid()).isEqualTo(2);
  }

  @Config(minSdk = R)
  @Test
  public void addApplicationExitInfo_reasonSet() {
    addApplicationExitInfo(/* pid= */ 1, ApplicationExitInfo.REASON_ANR, /* status= */ 0);
    addApplicationExitInfo(/* pid= */ 2, ApplicationExitInfo.REASON_CRASH, /* status= */ 0);

    List<ApplicationExitInfo> applicationExitInfoList =
        activityManager.getHistoricalProcessExitReasons(
            context.getPackageName(), /* pid= */ 0, /* maxNum= */ 0);

    assertThat(applicationExitInfoList).hasSize(2);
    assertThat(applicationExitInfoList.get(0).getReason())
        .isEqualTo(ApplicationExitInfo.REASON_CRASH);
    assertThat(applicationExitInfoList.get(1).getReason())
        .isEqualTo(ApplicationExitInfo.REASON_ANR);
  }

  @Config(minSdk = R)
  @Test
  public void addApplicationExitInfo_statusSet() {
    addApplicationExitInfo(/* pid= */ 1, ApplicationExitInfo.REASON_SIGNALED, OsConstants.SIGABRT);
    addApplicationExitInfo(/* pid= */ 2, ApplicationExitInfo.REASON_CRASH, /* status= */ 0);

    List<ApplicationExitInfo> applicationExitInfoList =
        activityManager.getHistoricalProcessExitReasons(
            context.getPackageName(), /* pid= */ 0, /* maxNum= */ 0);

    assertThat(applicationExitInfoList).hasSize(2);
    assertThat(applicationExitInfoList.get(0).getStatus()).isEqualTo(0);
    assertThat(applicationExitInfoList.get(1).getStatus()).isEqualTo(OsConstants.SIGABRT);
  }

  @Config(minSdk = R)
  @Test
  public void addApplicationExitInfo_processNameSet() {
    addApplicationExitInfo(/* pid= */ 1);

    List<ApplicationExitInfo> applicationExitInfoList =
        activityManager.getHistoricalProcessExitReasons(
            context.getPackageName(), /* pid= */ 0, /* maxNum= */ 0);

    assertThat(applicationExitInfoList).hasSize(1);
    assertThat(applicationExitInfoList.get(0).getProcessName()).isEqualTo(PROCESS_NAME);
  }

  @Config(minSdk = R)
  @Test
  public void addApplicationExitInfo_timestampSet() {
    shadowActivityManager.addApplicationExitInfo(
        ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder().setTimestamp(123).build());
    shadowActivityManager.addApplicationExitInfo(
        ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder().setTimestamp(456).build());

    List<ApplicationExitInfo> applicationExitInfoList =
        activityManager.getHistoricalProcessExitReasons(
            context.getPackageName(), /* pid= */ 0, /* maxNum= */ 0);

    assertThat(applicationExitInfoList).hasSize(2);
    assertThat(applicationExitInfoList.get(0).getTimestamp()).isEqualTo(456);
    assertThat(applicationExitInfoList.get(1).getTimestamp()).isEqualTo(123);
  }

  @Config(minSdk = R)
  @Test
  public void addApplicationExitInfo_subReasonSet() {
    shadowActivityManager.addApplicationExitInfo(
        ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
            .setReason(ApplicationExitInfo.REASON_LOW_MEMORY)
            .setSubReason(9)
            .build());

    List<ApplicationExitInfo> applicationExitInfoList =
        activityManager.getHistoricalProcessExitReasons(
            context.getPackageName(), /* pid= */ 0, /* maxNum= */ 0);

    assertThat(applicationExitInfoList).hasSize(1);
    ApplicationExitInfo exitInfo = applicationExitInfoList.get(0);
    assertThat(exitInfo.getReason()).isEqualTo(ApplicationExitInfo.REASON_LOW_MEMORY);
    assertThat(reflector(ApplicationExitInfoReflector.class, exitInfo).getSubReason()).isEqualTo(9);
  }

  @Config(minSdk = VANILLA_ICE_CREAM)
  @Test
  public void addHistoricalProcessStartReason_builderWorks() {
    shadowActivityManager.addHistoricalProcessStartReason(
        ShadowActivityManager.ApplicationStartInfoBuilder.newBuilder()
            .setReason(ApplicationStartInfo.START_REASON_LAUNCHER)
            .setPid(123)
            .setProcessName("com.example")
            .build());

    List<ApplicationStartInfo> startInfos =
        activityManager.getHistoricalProcessStartReasons(/* maxNum= */ 1);

    assertThat(startInfos).hasSize(1);
    assertThat(startInfos.get(0).getReason()).isEqualTo(ApplicationStartInfo.START_REASON_LAUNCHER);
    assertThat(startInfos.get(0).getPid()).isEqualTo(123);
    assertThat(startInfos.get(0).getProcessName()).isEqualTo("com.example");
  }

  @Config(minSdk = VANILLA_ICE_CREAM)
  @Test
  public void addHistoricalProcessStartReason_intOverloadWorks() {
    shadowActivityManager.addHistoricalProcessStartReason(
        ApplicationStartInfo.START_REASON_LAUNCHER);

    List<ApplicationStartInfo> startInfos =
        activityManager.getHistoricalProcessStartReasons(/* maxNum= */ 1);

    assertThat(startInfos).hasSize(1);
    assertThat(startInfos.get(0).getReason()).isEqualTo(ApplicationStartInfo.START_REASON_LAUNCHER);
  }

  @Test
  public void getDeviceConfigurationInfo_returnsValueSet() {
    ConfigurationInfo configurationInfo = new ConfigurationInfo();
    shadowActivityManager.setDeviceConfigurationInfo(configurationInfo);

    assertThat(activityManager.getDeviceConfigurationInfo()).isEqualTo(configurationInfo);
  }

  @Test
  public void isApplicationUserDataCleared_returnsDefaultFalse() {
    assertThat(shadowActivityManager.isApplicationUserDataCleared()).isFalse();
  }

  @Test
  public void isApplicationUserDataCleared_returnsTrue() {
    activityManager.clearApplicationUserData();
    assertThat(shadowActivityManager.isApplicationUserDataCleared()).isTrue();
  }

  @Test
  @Config(minSdk = VERSION_CODES.Q)
  public void testSetDeviceLocales() {
    assertThat(shadowActivityManager.getDeviceLocales()).isNull();

    shadowActivityManager.setDeviceLocales(null);
    assertThat(shadowActivityManager.getDeviceLocales().get(0)).isEqualTo(Locale.ENGLISH);

    shadowActivityManager.setDeviceLocales(
        LocaleList.forLanguageTags(Locale.CANADA.toLanguageTag()));

    assertThat(shadowActivityManager.getDeviceLocales().get(0)).isEqualTo(Locale.CANADA);
  }

  @Test
  @Config(minSdk = VERSION_CODES.R)
  public void testAppNotResponding() {
    assertThat(shadowActivityManager.getAppNotRespondingReason()).isNull();

    shadowActivityManager.appNotResponding("Operation takes too long");
    assertThat(shadowActivityManager.getAppNotRespondingReason())
        .isEqualTo("Operation takes too long");
  }

  private void addApplicationExitInfo(int pid) {
    addApplicationExitInfo(
        /* pid= */ pid, ApplicationExitInfo.REASON_SIGNALED, /* status= */ OsConstants.SIGKILL);
  }

  private void addApplicationExitInfo(int pid, int reason, int status) {
    shadowActivityManager.addApplicationExitInfo(
        ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
            .setProcessName(PROCESS_NAME)
            .setPid(pid)
            .setReason(reason)
            .setStatus(status)
            .build());
  }

  private ActivityManager.RunningTaskInfo buildTaskInfo(ComponentName name) {
    final ActivityManager.RunningTaskInfo info = new ActivityManager.RunningTaskInfo();
    info.baseActivity = name;
    return info;
  }

  private ActivityManager.RunningServiceInfo buildServiceInfo(ComponentName name) {
    final ActivityManager.RunningServiceInfo info = new ActivityManager.RunningServiceInfo();
    info.service = name;
    return info;
  }

  private ActivityManager.RunningAppProcessInfo buildProcessInfo(ComponentName name) {
    final ActivityManager.RunningAppProcessInfo info = new ActivityManager.RunningAppProcessInfo();
    info.importanceReasonComponent = name;
    return info;
  }

  @Test
  @Config(minSdk = O)
  public void activityManager_activityContextEnabled_retrievesConsistentLowRamDeviceStatus() {
    setSystemPropertyRule.set("robolectric.createActivityContexts", "true");

    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      ActivityManager applicationActivityManager =
          (ActivityManager)
              ApplicationProvider.getApplicationContext()
                  .getSystemService(Context.ACTIVITY_SERVICE);

      Activity activity = controller.get();
      ActivityManager activityActivityManager =
          (ActivityManager) activity.getSystemService(Context.ACTIVITY_SERVICE);

      boolean applicationLowRamStatus = applicationActivityManager.isLowRamDevice();
      boolean activityLowRamStatus = activityActivityManager.isLowRamDevice();

      assertThat(activityLowRamStatus).isEqualTo(applicationLowRamStatus);
    }
  }

  @Test
  @Config(minSdk = VERSION_CODES.Q)
  public void isActivityStartAllowedOnDisplay_onADisplayThatExists_isTrue() {
    int displayId = ShadowDisplayManager.addDisplay("w960dp-h540dp");
    Intent intent = new Intent(context, Activity.class);

    assertThat(activityManager.isActivityStartAllowedOnDisplay(context, displayId, intent))
        .isTrue();
    assertThat(
            activityManager.isActivityStartAllowedOnDisplay(
                context, Display.DEFAULT_DISPLAY, intent))
        .isTrue();
  }

  @Test
  @Config(minSdk = VERSION_CODES.Q)
  public void isActivityStartAllowedOnDisplay_onADisplayThatDoesNotExist_isFalse() {
    Intent intent = new Intent(context, Activity.class);

    assertThat(activityManager.isActivityStartAllowedOnDisplay(context, 42, intent)).isFalse();
  }

  @Test
  @Config(minSdk = VERSION_CODES.Q)
  public void isActivityStartAllowedOnDisplay_onAPrivateDisplay_isOnlyTrueForItsOwner() {
    DisplayManager displayManager = context.getSystemService(DisplayManager.class);
    VirtualDisplay ownDisplay =
        displayManager.createVirtualDisplay(
            "Own display", 800, 600, DisplayMetrics.DENSITY_MEDIUM, null, /* flags= */ 0);
    Display otherDisplay =
        displayManager.getDisplay(ShadowDisplayManager.addDisplay("w960dp-h540dp"));
    shadowOf(otherDisplay).setFlags(Display.FLAG_PRIVATE);
    Intent intent = new Intent(context, Activity.class);

    assertThat(
            activityManager.isActivityStartAllowedOnDisplay(
                context, ownDisplay.getDisplay().getDisplayId(), intent))
        .isTrue();
    assertThat(
            activityManager.isActivityStartAllowedOnDisplay(
                context, otherDisplay.getDisplayId(), intent))
        .isFalse();
  }

  @ForType(ApplicationExitInfo.class)
  private interface ApplicationExitInfoReflector {
    int getSubReason();
  }
}
