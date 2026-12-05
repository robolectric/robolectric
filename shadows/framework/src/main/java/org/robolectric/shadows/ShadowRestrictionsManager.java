package org.robolectric.shadows;

import static org.robolectric.util.reflector.Reflector.reflector;

import android.content.Context;
import android.content.RestrictionsManager;
import android.os.Bundle;
import android.os.UserManager;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.annotation.Resetter;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.ForType;

/** Shadow of {@link android.content.RestrictionsManager}. */
@Implements(RestrictionsManager.class)
public class ShadowRestrictionsManager {
  private static Bundle applicationRestrictions;

  @RealObject private RestrictionsManager realRestrictionsManager;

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
   * Returns the restrictions set with {@link #setApplicationRestrictions(Bundle)}, or else, as on a
   * device, the app's restrictions from {@link UserManager#getApplicationRestrictions(String)},
   * which are an empty {@link Bundle} when no managed configuration is set.
   */
  @Implementation
  protected Bundle getApplicationRestrictions() {
    if (applicationRestrictions != null) {
      return applicationRestrictions;
    }
    Context context =
        reflector(RestrictionsManagerReflector.class, realRestrictionsManager).getContext();
    UserManager userManager = context.getSystemService(UserManager.class);
    return userManager.getApplicationRestrictions(context.getPackageName());
  }

  @ForType(RestrictionsManager.class)
  interface RestrictionsManagerReflector {
    @Accessor("mContext")
    Context getContext();
  }
}
