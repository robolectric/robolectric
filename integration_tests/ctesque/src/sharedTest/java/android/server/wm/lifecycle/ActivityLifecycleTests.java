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
import static android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP;
import static android.content.Intent.FLAG_ACTIVITY_FORWARD_RESULT;
import static android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK;
import static android.content.Intent.FLAG_ACTIVITY_NEW_TASK;
import static android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT;
import static android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_CREATE;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_DESTROY;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_NEW_INTENT;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_PAUSE;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_RESTART;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_RESUME;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_START;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_STOP;
import static com.google.common.truth.Truth.assertThat;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Build;
import android.util.AndroidRuntimeException;
import androidx.test.filters.SdkSuppress;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.robolectric.annotation.Config;

/**
 * CTS-style tests for activity lifecycle, launch modes, intent flags, task management, and results.
 *
 * <p>Inspired from
 * cts/tests/framework/base/windowmanager/src/android/server/wm/lifecycle/ActivityLifecycleTests.java
 * and cts/tests/framework/base/windowmanager/src/android/server/wm/StartActivityTests.java.
 */
public class ActivityLifecycleTests extends ActivityLifecycleClientTestBase {

  @Test
  public void testSingleLaunch() {
    final FirstActivity first = launchActivity(FirstActivity.class);

    assertThat(first.isTaskRoot()).isTrue();
    assertThat(getLifecycleLog().getActivityLogIgnoringTopResumed(FirstActivity.class))
        .containsExactly(ON_CREATE, ON_START, ON_RESUME)
        .inOrder();

    getLifecycleLog().clear();
    finishActivity(first);
    waitForCallback(FirstActivity.class, ON_DESTROY);

    assertThat(getLifecycleLog().getActivityLogIgnoringTopResumed(FirstActivity.class))
        .containsExactly(ON_PAUSE, ON_STOP, ON_DESTROY)
        .inOrder();
  }

  @Test
  public void testLaunchOnTop() {
    final FirstActivity first = launchActivity(FirstActivity.class);
    getLifecycleLog().clear();

    startActivityFrom(first, new Intent(first, SecondActivity.class));
    waitForCallback(SecondActivity.class, ON_RESUME);
    waitForCallback(FirstActivity.class, ON_STOP);

    final SecondActivity second = getLatestActivity(SecondActivity.class);
    assertThat(second.getTaskId()).isEqualTo(first.getTaskId());
    assertThat(first.isTaskRoot()).isTrue();
    assertThat(second.isTaskRoot()).isFalse();
    assertThat(getLifecycleLog().getActivityLogIgnoringTopResumed(FirstActivity.class))
        .containsExactly(ON_PAUSE, ON_STOP)
        .inOrder();
    assertThat(getLifecycleLog().getActivityLogIgnoringTopResumed(SecondActivity.class))
        .containsExactly(ON_CREATE, ON_START, ON_RESUME)
        .inOrder();
    assertThat(getLifecycleLog().indexOf(FirstActivity.class, ON_PAUSE))
        .isLessThan(getLifecycleLog().indexOf(SecondActivity.class, ON_CREATE));

    getLifecycleLog().clear();
    finishActivity(second);
    waitForCallback(FirstActivity.class, ON_RESUME);
    waitForCallback(SecondActivity.class, ON_DESTROY);

    assertThat(getLifecycleLog().getActivityLogIgnoringTopResumed(FirstActivity.class))
        .containsExactly(ON_RESTART, ON_START, ON_RESUME)
        .inOrder();
    assertThat(getLifecycleLog().getActivityLogIgnoringTopResumed(SecondActivity.class))
        .containsExactly(ON_PAUSE, ON_STOP, ON_DESTROY)
        .inOrder();
  }

  @Test
  public void testFinishInOnCreate() {
    final FirstActivity first = launchActivity(FirstActivity.class);
    getLifecycleLog().clear();

    startActivityFrom(first, new Intent(first, TrampolineActivity.class));
    waitForCallback(TrampolineActivity.class, ON_DESTROY);
    waitForCallback(FirstActivity.class, ON_RESUME);

    assertThat(getLifecycleLog().getActivityLogIgnoringTopResumed(TrampolineActivity.class))
        .containsExactly(ON_CREATE, ON_DESTROY)
        .inOrder();
  }

  @Test
  public void testTrampolineActivity() {
    final FirstActivity first = launchActivity(FirstActivity.class);
    getLifecycleLog().clear();
    sTrampolineAction =
        trampoline -> {
          trampoline.startActivity(new Intent(trampoline, SecondActivity.class));
          trampoline.finish();
        };

    startActivityFrom(first, new Intent(first, TrampolineActivity.class));
    waitForCallback(TrampolineActivity.class, ON_DESTROY);
    waitForCallback(SecondActivity.class, ON_RESUME);
    waitForCallback(FirstActivity.class, ON_STOP);

    assertThat(getLifecycleLog().getActivityLogIgnoringTopResumed(TrampolineActivity.class))
        .containsExactly(ON_CREATE, ON_DESTROY)
        .inOrder();
    assertThat(getLifecycleLog().getActivityLogIgnoringTopResumed(FirstActivity.class))
        .containsExactly(ON_PAUSE, ON_STOP)
        .inOrder();
    assertThat(getLifecycleLog().getActivityLogIgnoringTopResumed(SecondActivity.class))
        .containsExactly(ON_CREATE, ON_START, ON_RESUME)
        .inOrder();
  }

  @Test
  public void testSingleTop() {
    final SingleTopActivity first = launchActivity(SingleTopActivity.class);
    getLifecycleLog().clear();

    startActivityFrom(first, new Intent(first, SingleTopActivity.class).putExtra("key", "v1"));
    waitForCallback(SingleTopActivity.class, ON_RESUME);

    assertThat(getLatestActivity(SingleTopActivity.class)).isSameInstanceAs(first);
    assertThat(getLifecycleLog().getActivityLogIgnoringTopResumed(SingleTopActivity.class))
        .containsExactly(ON_PAUSE, ON_NEW_INTENT, ON_RESUME)
        .inOrder();
    assertThat(first.mLastNewIntent).isNotNull();
    assertThat(first.mLastNewIntent.getStringExtra("key")).isEqualTo("v1");
  }

  @Test
  public void testClearTopWithSingleTop() {
    final FirstActivity first = launchActivity(FirstActivity.class);
    startActivityFrom(first, new Intent(first, SecondActivity.class));
    waitForCallback(SecondActivity.class, ON_RESUME);
    final SecondActivity second = getLatestActivity(SecondActivity.class);

    startActivityFrom(second, new Intent(second, ThirdActivity.class));
    waitForCallback(ThirdActivity.class, ON_RESUME);
    final ThirdActivity third = getLatestActivity(ThirdActivity.class);
    getLifecycleLog().clear();

    startActivityFrom(
        third,
        new Intent(third, FirstActivity.class)
            .addFlags(FLAG_ACTIVITY_CLEAR_TOP | FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("from", "clearTop"));
    waitForCallback(FirstActivity.class, ON_RESUME);
    waitForCallback(SecondActivity.class, ON_DESTROY);
    waitForCallback(ThirdActivity.class, ON_DESTROY);

    assertThat(getLatestActivity(FirstActivity.class)).isSameInstanceAs(first);
    assertThat(first.mLastNewIntent).isNotNull();
    assertThat(first.mLastNewIntent.getStringExtra("from")).isEqualTo("clearTop");
    assertThat(getLifecycleLog().getActivityLogIgnoringTopResumed(FirstActivity.class))
        .containsExactly(ON_RESTART, ON_START, ON_NEW_INTENT, ON_RESUME)
        .inOrder();
  }

  @Test
  public void testClearTopRecreatesTarget() {
    final FirstActivity first = launchActivity(FirstActivity.class);
    final int taskId = first.getTaskId();
    startActivityFrom(first, new Intent(first, SecondActivity.class));
    waitForCallback(SecondActivity.class, ON_RESUME);
    final SecondActivity second = getLatestActivity(SecondActivity.class);
    getLifecycleLog().clear();

    startActivityFrom(
        second, new Intent(second, FirstActivity.class).addFlags(FLAG_ACTIVITY_CLEAR_TOP));
    waitForCallback(SecondActivity.class, ON_DESTROY);
    waitForOrFail("Original FirstActivity must be destroyed", () -> first.mDestroyed);
    waitForCallback(FirstActivity.class, ON_RESUME);

    final FirstActivity recreated = getLatestActivity(FirstActivity.class);
    assertThat(recreated).isNotSameInstanceAs(first);
    assertThat(recreated.getTaskId()).isEqualTo(taskId);
    assertThat(recreated.isTaskRoot()).isTrue();
  }

  @Test
  public void testSingleTask() {
    final SingleTaskActivity singleTask = launchActivity(SingleTaskActivity.class);
    startActivityFrom(singleTask, new Intent(singleTask, SecondActivity.class));
    waitForCallback(SecondActivity.class, ON_RESUME);
    final SecondActivity second = getLatestActivity(SecondActivity.class);
    getLifecycleLog().clear();

    startActivityFrom(
        second, new Intent(second, SingleTaskActivity.class).putExtra("deep", "link"));
    waitForCallback(SingleTaskActivity.class, ON_RESUME);
    waitForCallback(SecondActivity.class, ON_DESTROY);

    assertThat(getLatestActivity(SingleTaskActivity.class)).isSameInstanceAs(singleTask);
    assertThat(singleTask.mLastNewIntent).isNotNull();
    assertThat(singleTask.mLastNewIntent.getStringExtra("deep")).isEqualTo("link");
    assertThat(getLifecycleLog().getActivityLogIgnoringTopResumed(SingleTaskActivity.class))
        .containsExactly(ON_RESTART, ON_START, ON_NEW_INTENT, ON_RESUME)
        .inOrder();
  }

  @Test
  public void testSingleInstance() {
    final FirstActivity first = launchActivity(FirstActivity.class);

    startActivityFrom(first, new Intent(first, SingleInstanceActivity.class));
    waitForCallback(SingleInstanceActivity.class, ON_RESUME);
    final SingleInstanceActivity singleInstance = getLatestActivity(SingleInstanceActivity.class);

    assertThat(singleInstance.getTaskId()).isNotEqualTo(first.getTaskId());
    assertThat(singleInstance.isTaskRoot()).isTrue();

    startActivityFrom(singleInstance, new Intent(singleInstance, SecondActivity.class));
    waitForCallback(SecondActivity.class, ON_RESUME);
    final SecondActivity second = getLatestActivity(SecondActivity.class);

    assertThat(second.getTaskId()).isNotEqualTo(singleInstance.getTaskId());
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.S)
  @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
  public void testSingleInstancePerTask() {
    final SingleInstancePerTaskActivity first = launchActivity(SingleInstancePerTaskActivity.class);
    final int firstTaskId = first.getTaskId();

    startActivityFrom(first, new Intent(first, SecondActivity.class));
    waitForCallback(SecondActivity.class, ON_RESUME);
    final SecondActivity second = getLatestActivity(SecondActivity.class);
    assertThat(second.getTaskId()).isEqualTo(firstTaskId);

    getLifecycleLog().clear();
    startActivityFrom(second, new Intent(second, SingleInstancePerTaskActivity.class));
    waitForCallback(SingleInstancePerTaskActivity.class, ON_RESUME);
    assertThat(getLatestActivity(SingleInstancePerTaskActivity.class).getTaskId())
        .isEqualTo(firstTaskId);

    getLifecycleLog().clear();
    startActivityFrom(
        second,
        new Intent(second, SingleInstancePerTaskActivity.class)
            .addFlags(FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_MULTIPLE_TASK));
    waitForCallback(SingleInstancePerTaskActivity.class, ON_RESUME);
    assertThat(getLatestActivity(SingleInstancePerTaskActivity.class).getTaskId())
        .isNotEqualTo(firstTaskId);
  }

  @Test
  public void testReorderToFront() {
    final FirstActivity first = launchActivity(FirstActivity.class);
    startActivityFrom(first, new Intent(first, SecondActivity.class));
    waitForCallback(SecondActivity.class, ON_RESUME);
    final SecondActivity second = getLatestActivity(SecondActivity.class);
    getLifecycleLog().clear();

    startActivityFrom(
        second, new Intent(second, FirstActivity.class).addFlags(FLAG_ACTIVITY_REORDER_TO_FRONT));
    waitForCallback(FirstActivity.class, ON_RESUME);
    waitForCallback(SecondActivity.class, ON_STOP);

    assertThat(second.mDestroyed).isFalse();
    assertThat(getLatestActivity(FirstActivity.class)).isSameInstanceAs(first);
    assertThat(getLifecycleLog().getActivityLogIgnoringTopResumed(FirstActivity.class))
        .containsExactly(ON_RESTART, ON_START, ON_NEW_INTENT, ON_RESUME)
        .inOrder();

    getLifecycleLog().clear();
    finishActivity(first);
    waitForCallback(SecondActivity.class, ON_RESUME);
    waitForCallback(FirstActivity.class, ON_DESTROY);
  }

  @Test
  public void testNoHistory() {
    final FirstActivity first = launchActivity(FirstActivity.class);
    startActivityFrom(first, new Intent(first, NoHistoryActivity.class));
    waitForCallback(NoHistoryActivity.class, ON_RESUME);
    final NoHistoryActivity noHistory = getLatestActivity(NoHistoryActivity.class);

    startActivityFrom(noHistory, new Intent(noHistory, SecondActivity.class));
    waitForCallback(SecondActivity.class, ON_RESUME);
    waitForCallback(NoHistoryActivity.class, ON_DESTROY);

    assertThat(noHistory.mDestroyed).isTrue();
  }

  @Test
  public void testClearTask() {
    final FirstActivity first = launchActivity(FirstActivity.class);
    startActivityFrom(first, new Intent(first, SecondActivity.class));
    waitForCallback(SecondActivity.class, ON_RESUME);
    final SecondActivity second = getLatestActivity(SecondActivity.class);
    getLifecycleLog().clear();

    startActivityFrom(
        second,
        new Intent(second, ThirdActivity.class)
            .addFlags(FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK));
    waitForCallback(ThirdActivity.class, ON_RESUME);
    waitForCallback(FirstActivity.class, ON_DESTROY);
    waitForCallback(SecondActivity.class, ON_DESTROY);

    assertThat(getLatestActivity(ThirdActivity.class).isTaskRoot()).isTrue();
  }

  @Test
  public void testForwardResult() {
    final FirstActivity first = launchActivity(FirstActivity.class);
    sTrampolineAction =
        trampoline -> {
          trampoline.startActivity(
              new Intent(trampoline, SecondActivity.class).addFlags(FLAG_ACTIVITY_FORWARD_RESULT));
          trampoline.finish();
        };

    startActivityForResultFrom(first, new Intent(first, TrampolineActivity.class), 42);
    waitForCallback(SecondActivity.class, ON_RESUME);
    waitForCallback(TrampolineActivity.class, ON_DESTROY);

    final SecondActivity second = getLatestActivity(SecondActivity.class);
    assertThat(second.getCallingActivity())
        .isEqualTo(new ComponentName(mContext, FirstActivity.class));

    mInstrumentation.runOnMainSync(() -> {
      second.setResult(Activity.RESULT_OK, new Intent().putExtra("res", "ok"));
      second.finish();
    });
    waitForOrFail("FirstActivity must receive forwarded result", () -> first.mResultReceived);
    waitForCallbackCount(FirstActivity.class, ON_RESUME, 2);

    assertThat(first.mLastRequestCode).isEqualTo(42);
    assertThat(first.mLastResultCode).isEqualTo(Activity.RESULT_OK);
    assertThat(first.mLastResultData).isNotNull();
    assertThat(first.mLastResultData.getStringExtra("res")).isEqualTo("ok");
  }

  @Test
  public void testForwardResultWithRequestCodeThrows() {
    final FirstActivity first = launchActivity(FirstActivity.class);
    final AtomicReference<Throwable> thrown = new AtomicReference<>();

    mInstrumentation.runOnMainSync(() -> {
      try {
        first.startActivityForResult(
            new Intent(first, SecondActivity.class).addFlags(FLAG_ACTIVITY_FORWARD_RESULT), 1);
      } catch (Throwable t) {
        thrown.set(t);
      }
    });

    assertThat(thrown.get()).isInstanceOf(AndroidRuntimeException.class);
  }

  @Test
  public void testFinishAffinity() {
    final OtherAffinityActivity other = launchActivity(OtherAffinityActivity.class);
    startActivityFrom(other, new Intent(other, FirstActivity.class));
    waitForCallback(FirstActivity.class, ON_RESUME);
    final FirstActivity first = getLatestActivity(FirstActivity.class);

    startActivityFrom(first, new Intent(first, SecondActivity.class));
    waitForCallback(SecondActivity.class, ON_RESUME);
    final SecondActivity second = getLatestActivity(SecondActivity.class);
    getLifecycleLog().clear();

    mInstrumentation.runOnMainSync(second::finishAffinity);
    waitForCallback(SecondActivity.class, ON_DESTROY);
    waitForCallback(FirstActivity.class, ON_DESTROY);
    waitForCallback(OtherAffinityActivity.class, ON_RESUME);

    assertThat(other.mDestroyed).isFalse();
  }

  @Test
  public void testFinishAndRemoveTask() {
    final FirstActivity first = launchActivity(FirstActivity.class);
    startActivityFrom(first, new Intent(first, SecondActivity.class));
    waitForCallback(SecondActivity.class, ON_RESUME);
    final SecondActivity second = getLatestActivity(SecondActivity.class);
    getLifecycleLog().clear();

    // Non-root finishAndRemoveTask only finishes that activity.
    mInstrumentation.runOnMainSync(second::finishAndRemoveTask);
    waitForCallback(SecondActivity.class, ON_DESTROY);
    waitForCallback(FirstActivity.class, ON_RESUME);
    assertThat(first.mDestroyed).isFalse();

    // Root finishAndRemoveTask finishes the root and removes the entire task.
    startActivityFrom(first, new Intent(first, ThirdActivity.class));
    waitForCallback(ThirdActivity.class, ON_RESUME);
    mInstrumentation.runOnMainSync(first::finishAndRemoveTask);
    waitForCallback(FirstActivity.class, ON_DESTROY);
    waitForCallback(ThirdActivity.class, ON_DESTROY);
  }

  @Test
  public void testMoveTaskToBack() {
    final FirstActivity first = launchActivity(FirstActivity.class);
    startActivityFrom(first, new Intent(first, SecondActivity.class));
    waitForCallback(SecondActivity.class, ON_RESUME);
    final SecondActivity second = getLatestActivity(SecondActivity.class);
    getLifecycleLog().clear();

    final AtomicBoolean nonRootMoved = new AtomicBoolean(true);
    mInstrumentation.runOnMainSync(() -> nonRootMoved.set(second.moveTaskToBack(false)));
    assertThat(nonRootMoved.get()).isFalse();

    final AtomicBoolean rootMoved = new AtomicBoolean(false);
    mInstrumentation.runOnMainSync(() -> rootMoved.set(first.moveTaskToBack(false)));
    assertThat(rootMoved.get()).isTrue();
    waitForCallback(SecondActivity.class, ON_STOP);
  }
}
