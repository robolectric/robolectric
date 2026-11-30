package org.robolectric.android.internal;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.view.Display;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.platform.device.DeviceController;
import androidx.test.platform.device.UnsupportedDeviceOperationException;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;
import java.util.Collection;
import org.robolectric.RuntimeEnvironment;

/**
 * A {@link DeviceController} that runs on a local JVM with Robolectric, so that Espresso Device can
 * rotate the screen.
 */
public class LocalDeviceController implements DeviceController {

  @Override
  public void setDeviceMode(int deviceMode) {
    throw new UnsupportedDeviceOperationException(
        "Robolectric can't fold the device. Use androidx.window:window-testing to publish folding"
            + " features instead.");
  }

  @Override
  public void setScreenOrientation(int screenOrientation) {
    int targetOrientation;
    String qualifiers;
    if (screenOrientation == ScreenOrientation.LANDSCAPE.ordinal()) {
      targetOrientation = Configuration.ORIENTATION_LANDSCAPE;
      qualifiers = "+land";
    } else if (screenOrientation == ScreenOrientation.PORTRAIT.ordinal()) {
      targetOrientation = Configuration.ORIENTATION_PORTRAIT;
      qualifiers = "+port";
    } else {
      throw new IllegalArgumentException("Unknown screen orientation: " + screenOrientation);
    }
    InstrumentationRegistry.getInstrumentation()
        .runOnMainSync(() -> {
          if (!isOrientationLockedByForegroundActivity(targetOrientation)) {
            RuntimeEnvironment.setQualifiers(qualifiers);
          }
        });
  }

  /**
   * Returns whether a resumed fullscreen activity on the default display locks the display to a
   * different orientation while the display honors orientation requests.
   */
  private static boolean isOrientationLockedByForegroundActivity(int targetOrientation) {
    if (WindowConfigurations.isIgnoringOrientationRequest(Display.DEFAULT_DISPLAY)) {
      return false;
    }
    Collection<Activity> resumedActivities;
    try {
      resumedActivities =
          ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED);
    } catch (IllegalStateException e) {
      return false;
    }
    for (Activity activity : resumedActivities) {
      if (activity.getWindowManager().getDefaultDisplay().getDisplayId() != Display.DEFAULT_DISPLAY
          || WindowConfigurations.isInMultiWindowMode(activity.getResources().getConfiguration())) {
        continue;
      }
      int requestedOrientation = activity.getRequestedOrientation();
      int fixedOrientation = WindowConfigurations.getFixedOrientation(requestedOrientation);
      boolean locksToDifferentOrientation =
          (fixedOrientation != Configuration.ORIENTATION_UNDEFINED
                  && fixedOrientation != targetOrientation)
              || (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LOCKED
                  && activity.getResources().getConfiguration().orientation != targetOrientation);
      if (locksToDifferentOrientation
          && !WindowConfigurations.isUniversalResizeable(
              activity.getPackageManager(),
              activity.getApplicationInfo(),
              activity.getComponentName(),
              Display.DEFAULT_DISPLAY)) {
        return true;
      }
    }
    return false;
  }
}
