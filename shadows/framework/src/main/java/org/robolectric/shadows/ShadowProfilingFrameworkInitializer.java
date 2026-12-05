package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;

import android.os.ProfilingFrameworkInitializer;
import android.os.ProfilingServiceManager;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Resetter;

/**
 * Lazily initializes {@link ProfilingServiceManager} so {@link android.os.ProfilingManager}
 * resolves the {@code "profiling_service"} binder registered in {@link ShadowServiceManager}.
 */
@Implements(
    value = ProfilingFrameworkInitializer.class,
    isInAndroidSdk = false,
    minSdk = VANILLA_ICE_CREAM)
public class ShadowProfilingFrameworkInitializer {
  private static volatile ProfilingServiceManager profilingServiceManager = null;

  @Implementation
  protected static ProfilingServiceManager getProfilingServiceManager() {
    ProfilingServiceManager manager = profilingServiceManager;
    if (manager == null) {
      synchronized (ShadowProfilingFrameworkInitializer.class) {
        manager = profilingServiceManager;
        if (manager == null) {
          manager = new ProfilingServiceManager();
          profilingServiceManager = manager;
        }
      }
    }
    return manager;
  }

  /** Clears the cached {@link ProfilingServiceManager} instance between tests. */
  @Resetter
  public static void reset() {
    profilingServiceManager = null;
  }
}
