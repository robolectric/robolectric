package org.robolectric.shadows;

import android.content.RestrictionsManager;
import android.os.Bundle;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Resetter;

/** Shadow of {@link android.content.RestrictionsManager}. */
@Implements(RestrictionsManager.class)
public class ShadowRestrictionsManager {
  private static Bundle applicationRestrictions;

  @Resetter
  public static void reset() {
    applicationRestrictions = null;
  }

  /**
   * Sets the application restrictions as returned by {@link
   * RestrictionsManager#getApplicationRestrictions()}.
   */
  public void setApplicationRestrictions(Bundle applicationRestrictions) {
    ShadowRestrictionsManager.applicationRestrictions = applicationRestrictions;
  }

  /**
   * Returns the restrictions set with {@link #setApplicationRestrictions(Bundle)}, or, as on a
   * device with no managed configuration, an empty {@link Bundle}.
   */
  @Implementation
  protected Bundle getApplicationRestrictions() {
    return applicationRestrictions != null ? applicationRestrictions : new Bundle();
  }
}
