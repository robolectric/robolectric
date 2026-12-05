package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.O;
import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.RestrictionEntry;
import android.content.RestrictionsManager;
import android.os.Bundle;
import android.os.UserManager;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.google.common.collect.Iterables;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.junit.rules.SetSystemPropertyRule;

@RunWith(AndroidJUnit4.class)
public final class ShadowRestrictionsManagerTest {
  @Rule public SetSystemPropertyRule setSystemPropertyRule = new SetSystemPropertyRule();

  private RestrictionsManager restrictionsManager;
  private Context context;

  @Before
  public void setUp() {
    context = ApplicationProvider.getApplicationContext();
    restrictionsManager =
        (RestrictionsManager) context.getSystemService(Context.RESTRICTIONS_SERVICE);
  }

  @Test
  public void getApplicationRestrictions() {
    assertThat(restrictionsManager.getApplicationRestrictions().isEmpty()).isTrue();

    Bundle bundle = new Bundle();
    bundle.putCharSequence("test_key", "test_value");
    shadowOf(restrictionsManager).setApplicationRestrictions(bundle);

    assertThat(
            restrictionsManager.getApplicationRestrictions().getCharSequence("test_key").toString())
        .isEqualTo("test_value");
  }

  @Test
  public void getApplicationRestrictions_byDefault_isAnEmptyBundle() {
    Bundle restrictions = restrictionsManager.getApplicationRestrictions();

    assertThat(restrictions).isNotNull();
    assertThat(restrictions.isEmpty()).isTrue();
  }

  @Test
  public void getApplicationRestrictions_afterSettingNull_isAnEmptyBundle() {
    shadowOf(restrictionsManager).setApplicationRestrictions(null);

    assertThat(restrictionsManager.getApplicationRestrictions().isEmpty()).isTrue();
  }

  @Test
  public void getApplicationRestrictions_setThroughUserManager_areReturned() {
    Bundle bundle = new Bundle();
    bundle.putString("server_url", "https://example.com");
    UserManager userManager = context.getSystemService(UserManager.class);
    shadowOf(userManager).setApplicationRestrictions(context.getPackageName(), bundle);

    assertThat(restrictionsManager.getApplicationRestrictions().getString("server_url"))
        .isEqualTo("https://example.com");
  }

  @Test
  public void getApplicationRestrictions_setOnRestrictionsManager_takePrecedence() {
    Bundle userManagerBundle = new Bundle();
    userManagerBundle.putString("server_url", "https://user-manager.example.com");
    shadowOf(context.getSystemService(UserManager.class))
        .setApplicationRestrictions(context.getPackageName(), userManagerBundle);
    Bundle bundle = new Bundle();
    bundle.putString("server_url", "https://restrictions-manager.example.com");
    shadowOf(restrictionsManager).setApplicationRestrictions(bundle);

    assertThat(restrictionsManager.getApplicationRestrictions().getString("server_url"))
        .isEqualTo("https://restrictions-manager.example.com");
  }

  @Test
  public void getManifestRestrictions() {
    RestrictionEntry restrictionEntry =
        Iterables.getOnlyElement(
            restrictionsManager.getManifestRestrictions(context.getPackageName()));

    assertThat(restrictionEntry.getKey()).isEqualTo("restrictionKey");
  }

  @Test
  @Config(minSdk = O)
  public void restrictionsManager_activityContextEnabled_hasConsistentRestrictionsProvider() {
    setSystemPropertyRule.set("robolectric.createActivityContexts", "true");

    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      RestrictionsManager applicationRestrictionsManager =
          ApplicationProvider.getApplicationContext().getSystemService(RestrictionsManager.class);
      Activity activity = controller.get();
      RestrictionsManager activityRestrictionsManager =
          activity.getSystemService(RestrictionsManager.class);

      assertThat(applicationRestrictionsManager).isNotSameInstanceAs(activityRestrictionsManager);

      boolean applicationHasProvider = applicationRestrictionsManager.hasRestrictionsProvider();
      boolean activityHasProvider = activityRestrictionsManager.hasRestrictionsProvider();

      assertThat(activityHasProvider).isEqualTo(applicationHasProvider);
    }
  }
}
