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

import static android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY;
import static android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_CREATE;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_DESTROY;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_NEW_INTENT;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_PAUSE;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_RESTART;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_RESUME;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_START;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_STOP;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_TOP_POSITION_GAINED;
import static android.server.wm.lifecycle.ActivityLifecycleClientTestBase.ActivityCallback.ON_TOP_POSITION_LOST;
import static com.google.common.truth.Truth.assertThat;

import android.app.UiAutomation;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.hardware.display.VirtualDisplay;
import android.media.ImageReader;
import android.os.Build;
import android.view.Display;
import androidx.test.filters.SdkSuppress;
import org.junit.Test;
import org.robolectric.annotation.Config;

/**
 * CTS-style tests for the top-resumed activity state callbacks introduced in Android Q.
 *
 * <p>Inspired from
 * cts/tests/framework/base/windowmanager/src/android/server/wm/lifecycle/ActivityLifecycleTopResumedStateTests.java.
 */
@Config(minSdk = Build.VERSION_CODES.Q)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
public class ActivityLifecycleTopResumedStateTests extends ActivityLifecycleClientTestBase {

  // DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED (hidden API).
  private static final int VIRTUAL_DISPLAY_FLAG_TRUSTED = 1 << 10;

  @Test
  public void testTopPositionAfterLaunch() {
    launchActivity(FirstActivity.class);

    assertThat(getLifecycleLog().getActivityLog(FirstActivity.class))
        .containsExactly(ON_CREATE, ON_START, ON_RESUME, ON_TOP_POSITION_GAINED)
        .inOrder();
  }

  @Test
  public void testTopPositionLostWhenLaunchingAnotherActivity() {
    final FirstActivity first = launchActivity(FirstActivity.class);
    getLifecycleLog().clear();

    startActivityFrom(first, new Intent(first, SecondActivity.class));
    waitForCallback(SecondActivity.class, ON_TOP_POSITION_GAINED);
    waitForCallback(FirstActivity.class, ON_STOP);

    assertThat(getLifecycleLog().getActivityLog(FirstActivity.class))
        .containsExactly(ON_TOP_POSITION_LOST, ON_PAUSE, ON_STOP)
        .inOrder();
    assertThat(getLifecycleLog().getActivityLog(SecondActivity.class))
        .containsExactly(ON_CREATE, ON_START, ON_RESUME, ON_TOP_POSITION_GAINED)
        .inOrder();

    final SecondActivity second = getLatestActivity(SecondActivity.class);
    getLifecycleLog().clear();
    finishActivity(second);
    waitForCallback(FirstActivity.class, ON_TOP_POSITION_GAINED);
    waitForCallback(SecondActivity.class, ON_DESTROY);

    assertThat(getLifecycleLog().getActivityLog(SecondActivity.class))
        .containsExactly(ON_TOP_POSITION_LOST, ON_PAUSE, ON_STOP, ON_DESTROY)
        .inOrder();
    assertThat(getLifecycleLog().getActivityLog(FirstActivity.class))
        .containsExactly(ON_RESTART, ON_START, ON_RESUME, ON_TOP_POSITION_GAINED)
        .inOrder();
  }

  @Test
  public void testTopPositionAcrossDisplays() {
    try (ImageReader reader = ImageReader.newInstance(800, 480, PixelFormat.RGBA_8888, 2)) {
      final VirtualDisplay virtualDisplay = createTrustedVirtualDisplay(reader);
      try {
        final int secondaryDisplayId = virtualDisplay.getDisplay().getDisplayId();
        final FirstActivity first = launchActivity(FirstActivity.class);
        assertThat(first.getWindowManager().getDefaultDisplay().getDisplayId())
            .isEqualTo(Display.DEFAULT_DISPLAY);
        getLifecycleLog().clear();

        final SecondActivity second =
            launchLifecycleActivityOnDisplay(SecondActivity.class, secondaryDisplayId);
        waitForCallback(FirstActivity.class, ON_TOP_POSITION_LOST);

        assertThat(second.getWindowManager().getDefaultDisplay().getDisplayId())
            .isEqualTo(secondaryDisplayId);
        assertThat(getLifecycleLog().getActivityLog(FirstActivity.class))
            .containsExactly(ON_TOP_POSITION_LOST);
        assertThat(getLifecycleLog().getActivityLog(SecondActivity.class))
            .containsExactly(ON_CREATE, ON_START, ON_RESUME, ON_TOP_POSITION_GAINED)
            .inOrder();

        getLifecycleLog().clear();
        finishActivity(second);
        waitForCallback(FirstActivity.class, ON_TOP_POSITION_GAINED);
        waitForCallback(SecondActivity.class, ON_DESTROY);

        assertThat(getLifecycleLog().getActivityLog(FirstActivity.class))
            .containsExactly(ON_TOP_POSITION_GAINED);
      } finally {
        virtualDisplay.release();
      }
    }
  }

  @Test
  public void testTopPositionAfterSingleTopRelaunch() {
    final SingleTopActivity top = launchActivity(SingleTopActivity.class);
    getLifecycleLog().clear();

    startActivityFrom(top, new Intent(top, SingleTopActivity.class));
    waitForCallback(SingleTopActivity.class, ON_TOP_POSITION_GAINED);

    assertThat(getLifecycleLog().getActivityLog(SingleTopActivity.class))
        .containsExactly(
            ON_TOP_POSITION_LOST, ON_PAUSE, ON_NEW_INTENT, ON_RESUME, ON_TOP_POSITION_GAINED)
        .inOrder();
  }

  private VirtualDisplay createTrustedVirtualDisplay(ImageReader reader) {
    int flags = VIRTUAL_DISPLAY_FLAG_PUBLIC | VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY;
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      flags |= VIRTUAL_DISPLAY_FLAG_TRUSTED;
      final UiAutomation uiAutomation = mInstrumentation.getUiAutomation();
      uiAutomation.adoptShellPermissionIdentity();
      try {
        return mDm.createVirtualDisplay(
            "CtsTrustedVirtualDisplay", 800, 480, CUSTOM_DENSITY_DPI, reader.getSurface(), flags);
      } finally {
        uiAutomation.dropShellPermissionIdentity();
      }
    }
    return mDm.createVirtualDisplay(
        "CtsTrustedVirtualDisplay", 800, 480, CUSTOM_DENSITY_DPI, reader.getSurface(), flags);
  }
}
