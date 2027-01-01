package org.robolectric.android.internal;

import static android.os.Build.VERSION_CODES.P;

import android.app.Activity;
import android.app.ActivityThread;
import android.app.AppComponentFactory;
import android.app.Application;
import android.app.LoadedApk;
import android.content.Context;
import android.content.Intent;
import javax.annotation.Nullable;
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
   * Returns a new instance of {@code activityClass}, made through the factory a test registered
   * with androidx.test, or else the app's {@code AppComponentFactory}, if there is one and it
   * returns an instance of that class, or else through the class's no-arg constructor.
   */
  @SuppressWarnings({"unchecked", "NewApi"})
  public static <T extends Activity> T instantiateActivity(Class<T> activityClass, Intent intent) {
    if (RuntimeEnvironment.getApiLevel() >= P) {
      ActivityThread activityThread = (ActivityThread) RuntimeEnvironment.getActivityThread();
      Application application = activityThread.getApplication();
      AppComponentFactory testFactory = getTestAppComponentFactory();
      if (application != null
          && (testFactory != null
              || application.getApplicationInfo().appComponentFactory != null)) {
        LoadedApk loadedApk =
            activityThread.getPackageInfo(
                application.getApplicationInfo(), null, Context.CONTEXT_INCLUDE_CODE);
        try {
          AppComponentFactory factory =
              testFactory != null ? testFactory : loadedApk.getAppFactory();
          Activity instance =
              factory.instantiateActivity(
                  loadedApk.getClassLoader(), activityClass.getName(), intent);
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

  /**
   * Returns the factory in androidx.test's registry, if any. Uses reflection so that Robolectric
   * does not depend on androidx.test.
   */
  @Nullable
  public static AppComponentFactory getTestAppComponentFactory() {
    return ReflectionHelpers.attemptLoadClass(
            ActivityInstantiator.class.getClassLoader(),
            "androidx.test.platform.app.AppComponentFactoryRegistry")
        .<AppComponentFactory>map(
            registry -> ReflectionHelpers.callStaticMethod(registry, "getAppComponentFactory"))
        .orElse(null);
  }
}
