package org.robolectric.shadows;

import android.os.Build.VERSION_CODES;
import android.system.SystemCleaner;
import java.lang.ref.Cleaner;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/**
 * Shadow for {@link SystemCleaner}, whose own code asks for a JDK-internal cleaner that java.base
 * does not export.
 */
@Implements(value = SystemCleaner.class, minSdk = VERSION_CODES.TIRAMISU)
public class ShadowSystemCleaner {

  @Implementation
  protected static Cleaner cleaner() {
    return CleanerHolder.CLEANER;
  }

  /** Starts the cleaner's thread only when it is first used. */
  private static class CleanerHolder {
    private static final Cleaner CLEANER = Cleaner.create();
  }
}
