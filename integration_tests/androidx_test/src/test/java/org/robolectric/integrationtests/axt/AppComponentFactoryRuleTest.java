package org.robolectric.integrationtests.axt;

import static android.os.Build.VERSION_CODES.P;
import static com.google.common.truth.Truth.assertThat;

import android.app.Activity;
import android.app.AppComponentFactory;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.rules.AppComponentFactoryRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.integrationtests.axt.ActivityScenarioTest.ActivityWithCustomConstructor;
import org.robolectric.integrationtests.axt.ActivityScenarioTest.TranscriptActivity;

/**
 * Tests that Robolectric creates components with the factory of {@link AppComponentFactoryRule}.
 */
@RunWith(AndroidJUnit4.class)
@Config(minSdk = P)
public class AppComponentFactoryRuleTest {

  // The manifest's own factory creates ActivityWithCustomConstructor with 100.
  private static final int VALUE = 200;

  @Rule
  public final AppComponentFactoryRule factoryRule =
      new AppComponentFactoryRule(new TestAppComponentFactory());

  @Test
  public void launch_createsActivityWithFactoryOfRule() {
    try (ActivityScenario<ActivityWithCustomConstructor> scenario =
        ActivityScenario.launch(ActivityWithCustomConstructor.class)) {
      scenario.onActivity(activity -> assertThat(activity.getIntValue()).isEqualTo(VALUE));
    }
  }

  @Test
  public void recreate_createsActivityWithFactoryOfRule() {
    try (ActivityScenario<ActivityWithCustomConstructor> scenario =
        ActivityScenario.launch(ActivityWithCustomConstructor.class)) {
      scenario.recreate();
      scenario.onActivity(activity -> assertThat(activity.getIntValue()).isEqualTo(VALUE));
    }
  }

  @Test
  public void launch_activityTheFactoryDoesNotHandle() {
    try (ActivityScenario<TranscriptActivity> scenario =
        ActivityScenario.launch(TranscriptActivity.class)) {
      scenario.onActivity(activity -> assertThat(activity).isInstanceOf(TranscriptActivity.class));
    }
  }

  @Test
  public void buildActivity_createsActivityWithFactoryOfRule() {
    ActivityWithCustomConstructor activity =
        Robolectric.buildActivity(ActivityWithCustomConstructor.class).get();

    assertThat(activity.getIntValue()).isEqualTo(VALUE);
  }

  @Test
  public void buildService_createsServiceWithFactoryOfRule() {
    ServiceWithCustomConstructor service =
        Robolectric.buildService(ServiceWithCustomConstructor.class).get();

    assertThat(service.intValue).isEqualTo(VALUE);
  }

  /**
   * @noinspection NewClassNamingConvention
   */
  public static class ServiceWithCustomConstructor extends Service {
    private final int intValue;

    public ServiceWithCustomConstructor(int intValue) {
      this.intValue = intValue;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
      return null;
    }
  }

  private static class TestAppComponentFactory extends AppComponentFactory {

    @Nonnull
    @Override
    public Activity instantiateActivity(
        @Nonnull ClassLoader cl, @Nonnull String className, @Nullable Intent intent)
        throws ClassNotFoundException, IllegalAccessException, InstantiationException {
      if (className.equals(ActivityWithCustomConstructor.class.getName())) {
        return new ActivityWithCustomConstructor(VALUE);
      }
      return super.instantiateActivity(cl, className, intent);
    }

    @Nonnull
    @Override
    public Service instantiateService(
        @Nonnull ClassLoader cl, @Nonnull String className, @Nullable Intent intent)
        throws ClassNotFoundException, IllegalAccessException, InstantiationException {
      if (className.equals(ServiceWithCustomConstructor.class.getName())) {
        return new ServiceWithCustomConstructor(VALUE);
      }
      return super.instantiateService(cl, className, intent);
    }
  }
}
