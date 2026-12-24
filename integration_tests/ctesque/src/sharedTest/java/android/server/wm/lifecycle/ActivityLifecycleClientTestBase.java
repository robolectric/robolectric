/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package android.server.wm.lifecycle;

import static android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK;
import static android.content.Intent.FLAG_ACTIVITY_NEW_TASK;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.UiAutomation;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.server.wm.MultiDisplayTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.junit.After;
import org.junit.Before;

/**
 * Base class for activity lifecycle CTS-style tests.
 *
 * <p>Inspired from
 * cts/tests/framework/base/windowmanager/util/src/android/server/wm/lifecycle/ActivityLifecycleClientTestBase.java
 * and LifecycleLog.java.
 *
 * <p>Uses only framework APIs so the tests run on both Robolectric and Android devices/emulators.
 */
public abstract class ActivityLifecycleClientTestBase extends MultiDisplayTestBase {

  private static final String START_REAL_ACTIVITIES_PROP = "robolectric.startRealActivities";

  protected static final LifecycleLog mLifecycleLog = new LifecycleLog();
  protected static final CopyOnWriteArrayList<CallbackTrackingActivity> sLiveActivities =
      new CopyOnWriteArrayList<>();
  protected static final ConcurrentHashMap<Class<? extends Activity>, CallbackTrackingActivity>
      sLatestActivityByClass = new ConcurrentHashMap<>();
  protected static volatile Consumer<Activity> sTrampolineAction;

  private String mPreviousStartRealActivities;

  @Before
  @Override
  public void setUp() throws Exception {
    super.setUp();
    mPreviousStartRealActivities = System.getProperty(START_REAL_ACTIVITIES_PROP);
    System.setProperty(START_REAL_ACTIVITIES_PROP, "true");
    mLifecycleLog.clear();
    sLiveActivities.clear();
    sLatestActivityByClass.clear();
    sTrampolineAction = null;
  }

  @After
  public void tearDownLifecycleActivities() {
    sTrampolineAction = null;
    try {
      final List<CallbackTrackingActivity> toFinish = new ArrayList<>();
      for (CallbackTrackingActivity activity : sLiveActivities) {
        if (!activity.mDestroyed && !activity.isFinishing()) {
          toFinish.add(activity);
        }
      }
      if (!toFinish.isEmpty()) {
        mInstrumentation.runOnMainSync(() -> {
          for (CallbackTrackingActivity activity : toFinish) {
            if (!activity.mDestroyed && !activity.isFinishing()) {
              activity.finish();
            }
          }
        });
      }
      waitForOrFail(
          "All launched lifecycle activities must be destroyed",
          () -> {
            for (CallbackTrackingActivity activity : sLiveActivities) {
              if (!activity.mDestroyed) {
                return false;
              }
            }
            return true;
          });
    } finally {
      sLiveActivities.clear();
      sLatestActivityByClass.clear();
      mLifecycleLog.clear();
      if (mPreviousStartRealActivities == null) {
        System.clearProperty(START_REAL_ACTIVITIES_PROP);
      } else {
        System.setProperty(START_REAL_ACTIVITIES_PROP, mPreviousStartRealActivities);
      }
    }
  }

  protected LifecycleLog getLifecycleLog() {
    return mLifecycleLog;
  }

  @SuppressWarnings("unchecked")
  protected <T extends CallbackTrackingActivity> T getLatestActivity(Class<T> activityClass) {
    return (T) sLatestActivityByClass.get(activityClass);
  }

  protected <T extends CallbackTrackingActivity> T launchActivity(Class<T> activityClass) {
    final Intent intent =
        new Intent(mContext, activityClass)
            .addFlags(FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK);
    mInstrumentation.runOnMainSync(() -> mContext.startActivity(intent));
    waitForCallback(activityClass, ActivityCallback.ON_RESUME);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      waitForCallback(activityClass, ActivityCallback.ON_TOP_POSITION_GAINED);
    }
    return getLatestActivity(activityClass);
  }

  protected <T extends CallbackTrackingActivity> T launchLifecycleActivityOnDisplay(
      Class<T> activityClass, int displayId) {
    final Intent intent = new Intent(mContext, activityClass).addFlags(FLAG_ACTIVITY_NEW_TASK);
    final ActivityOptions launchOptions = ActivityOptions.makeBasic();
    launchOptions.setLaunchDisplayId(displayId);
    final Bundle bundle = launchOptions.toBundle();
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
      mInstrumentation.runOnMainSync(() -> mContext.startActivity(intent, bundle));
    } else {
      final UiAutomation uiAutomation = mInstrumentation.getUiAutomation();
      uiAutomation.adoptShellPermissionIdentity();
      try {
        mInstrumentation.runOnMainSync(() -> mContext.startActivity(intent, bundle));
      } finally {
        uiAutomation.dropShellPermissionIdentity();
      }
    }
    waitForCallback(activityClass, ActivityCallback.ON_RESUME);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      waitForCallback(activityClass, ActivityCallback.ON_TOP_POSITION_GAINED);
    }
    waitForOrFail(
        activityClass.getSimpleName() + " must be on display " + displayId,
        () -> {
          final T activity = getLatestActivity(activityClass);
          return activity != null
              && activity.getWindowManager().getDefaultDisplay().getDisplayId() == displayId;
        });
    return getLatestActivity(activityClass);
  }

  protected void startActivityFrom(Activity caller, Intent intent) {
    mInstrumentation.runOnMainSync(() -> caller.startActivity(intent));
  }

  protected void startActivityForResultFrom(Activity caller, Intent intent, int requestCode) {
    mInstrumentation.runOnMainSync(() -> caller.startActivityForResult(intent, requestCode));
  }

  protected void finishActivity(Activity activity) {
    mInstrumentation.runOnMainSync(activity::finish);
  }

  protected void waitForCallback(Class<? extends Activity> cls, ActivityCallback callback) {
    waitForCallbackCount(cls, callback, 1);
  }

  protected void waitForCallbackCount(
      Class<? extends Activity> cls, ActivityCallback callback, int expectedCount) {
    waitForOrFail(
        cls.getSimpleName() + " did not receive " + callback + " x" + expectedCount,
        () -> mLifecycleLog.count(cls, callback) >= expectedCount);
  }

  /** Activity lifecycle callbacks tracked by {@link LifecycleLog}. */
  public enum ActivityCallback {
    ON_CREATE,
    ON_START,
    ON_RESUME,
    ON_PAUSE,
    ON_STOP,
    ON_RESTART,
    ON_DESTROY,
    ON_NEW_INTENT,
    ON_TOP_POSITION_GAINED,
    ON_TOP_POSITION_LOST
  }

  /** Thread-safe ordered log of activity lifecycle callbacks. */
  public static final class LifecycleLog {
    /** Single callback record. */
    public static final class LogEntry {
      public final Class<? extends Activity> activityClass;
      public final ActivityCallback callback;

      LogEntry(Class<? extends Activity> activityClass, ActivityCallback callback) {
        this.activityClass = activityClass;
        this.callback = callback;
      }

      @Override
      public String toString() {
        return activityClass.getSimpleName() + ":" + callback;
      }
    }

    private final List<LogEntry> mLog = new ArrayList<>();

    public synchronized void onCallback(
        Class<? extends Activity> activityClass, ActivityCallback callback) {
      mLog.add(new LogEntry(activityClass, callback));
    }

    public synchronized void clear() {
      mLog.clear();
    }

    public synchronized List<LogEntry> getLog() {
      return new ArrayList<>(mLog);
    }

    public synchronized List<ActivityCallback> getActivityLog(
        Class<? extends Activity> activityClass) {
      final List<ActivityCallback> result = new ArrayList<>();
      for (LogEntry entry : mLog) {
        if (entry.activityClass.equals(activityClass)) {
          result.add(entry.callback);
        }
      }
      return result;
    }

    public synchronized List<ActivityCallback> getActivityLogIgnoringTopResumed(
        Class<? extends Activity> activityClass) {
      final List<ActivityCallback> result = new ArrayList<>();
      for (LogEntry entry : mLog) {
        if (entry.activityClass.equals(activityClass)
            && entry.callback != ActivityCallback.ON_TOP_POSITION_GAINED
            && entry.callback != ActivityCallback.ON_TOP_POSITION_LOST) {
          result.add(entry.callback);
        }
      }
      return result;
    }

    public synchronized int count(
        Class<? extends Activity> activityClass, ActivityCallback callback) {
      int count = 0;
      for (LogEntry entry : mLog) {
        if (entry.activityClass.equals(activityClass) && entry.callback == callback) {
          count++;
        }
      }
      return count;
    }

    public synchronized int indexOf(
        Class<? extends Activity> activityClass, ActivityCallback callback) {
      for (int i = 0; i < mLog.size(); i++) {
        final LogEntry entry = mLog.get(i);
        if (entry.activityClass.equals(activityClass) && entry.callback == callback) {
          return i;
        }
      }
      return -1;
    }
  }

  /** Base activity that records lifecycle, new-intent, top-resumed, and result callbacks. */
  public abstract static class CallbackTrackingActivity extends Activity {
    public volatile Intent mLastNewIntent;
    public volatile int mLastRequestCode = -1;
    public volatile int mLastResultCode;
    public volatile Intent mLastResultData;
    public volatile boolean mResultReceived;
    public volatile boolean mDestroyed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
      super.onCreate(savedInstanceState);
      sLiveActivities.add(this);
      sLatestActivityByClass.put(getClass(), this);
      mLifecycleLog.onCallback(getClass(), ActivityCallback.ON_CREATE);
    }

    @Override
    protected void onStart() {
      super.onStart();
      mLifecycleLog.onCallback(getClass(), ActivityCallback.ON_START);
    }

    @Override
    protected void onResume() {
      super.onResume();
      mLifecycleLog.onCallback(getClass(), ActivityCallback.ON_RESUME);
    }

    @Override
    protected void onPause() {
      super.onPause();
      mLifecycleLog.onCallback(getClass(), ActivityCallback.ON_PAUSE);
    }

    @Override
    protected void onStop() {
      super.onStop();
      mLifecycleLog.onCallback(getClass(), ActivityCallback.ON_STOP);
    }

    @Override
    protected void onRestart() {
      super.onRestart();
      mLifecycleLog.onCallback(getClass(), ActivityCallback.ON_RESTART);
    }

    @Override
    protected void onDestroy() {
      super.onDestroy();
      mDestroyed = true;
      mLifecycleLog.onCallback(getClass(), ActivityCallback.ON_DESTROY);
    }

    @Override
    protected void onNewIntent(Intent intent) {
      super.onNewIntent(intent);
      mLastNewIntent = intent;
      mLifecycleLog.onCallback(getClass(), ActivityCallback.ON_NEW_INTENT);
    }

    @Override
    public void onTopResumedActivityChanged(boolean isTopResumedActivity) {
      super.onTopResumedActivityChanged(isTopResumedActivity);
      mLifecycleLog.onCallback(
          getClass(),
          isTopResumedActivity
              ? ActivityCallback.ON_TOP_POSITION_GAINED
              : ActivityCallback.ON_TOP_POSITION_LOST);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
      super.onActivityResult(requestCode, resultCode, data);
      mLastRequestCode = requestCode;
      mLastResultCode = resultCode;
      mLastResultData = data;
      mResultReceived = true;
    }
  }

  public static class FirstActivity extends CallbackTrackingActivity {}

  public static class SecondActivity extends CallbackTrackingActivity {}

  public static class ThirdActivity extends CallbackTrackingActivity {}

  public static class SingleTopActivity extends CallbackTrackingActivity {}

  public static class SingleTaskActivity extends CallbackTrackingActivity {}

  public static class SingleInstanceActivity extends CallbackTrackingActivity {}

  public static class SingleInstancePerTaskActivity extends CallbackTrackingActivity {}

  public static class NoHistoryActivity extends CallbackTrackingActivity {}

  public static class OtherAffinityActivity extends CallbackTrackingActivity {}

  public static class TrampolineActivity extends CallbackTrackingActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
      super.onCreate(savedInstanceState);
      final Consumer<Activity> action = sTrampolineAction;
      sTrampolineAction = null;
      if (action != null) {
        action.accept(this);
      } else {
        finish();
      }
    }
  }
}
