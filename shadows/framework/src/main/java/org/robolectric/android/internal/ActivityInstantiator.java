package org.robolectric.android.internal;

import static android.os.Build.VERSION_CODES.P;

import android.app.Activity;
import android.app.ActivityThread;
import android.app.Application;
import android.app.LoadedApk;
import android.content.Context;
import android.content.Intent;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.Logger;
import org.robolectric.util.ReflectionHelpers;

/**
 * Makes activity instances as {@code ActivityThread} does, through the app's {@code
 * AppComponentFactory} on P and later, so that building an activity and recreating it share one
 * path.
 *
 * <p>Robolectric internal, do not use.
 */
public final class ActivityInstantiator {

  private ActivityInstantiator() {}

  /**
   * Returns a new instance of {@code activityClass}, made through the app's {@code
   * AppComponentFactory} if it has one and it returns an instance of that class, or else through
   * the class's no-arg constructor.
   */
  @SuppressWarnings({"unchecked", "NewApi"})
  public static <T extends Activity> T instantiateActivity(Class<T> activityClass, Intent intent) {
    if (RuntimeEnvironment.getApiLevel() >= P) {
      ActivityThread activityThread = (ActivityThread) RuntimeEnvironment.getActivityThread();
      Application application = activityThread.getApplication();
      if (application != null && application.getApplicationInfo().appComponentFactory != null) {
        LoadedApk loadedApk =
            activityThread.getPackageInfo(
                application.getApplicationInfo(), null, Context.CONTEXT_INCLUDE_CODE);
        try {
          Activity instance =
              loadedApk
                  .getAppFactory()
                  .instantiateActivity(loadedApk.getClassLoader(), activityClass.getName(), intent);
          if (activityClass.isInstance(instance)) {
            return (T) instance;
          }
        } catch (ReflectiveOperationException e) {
          Logger.debug("Failed to instantiate Activity using AppComponentFactory", e);
        }
      }
    }
    return ReflectionHelpers.callConstructor(activityClass);
  }
}
