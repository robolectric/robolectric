package org.robolectric;

import static com.google.common.truth.Truth.assertThat;

import android.app.Activity;
import android.app.Service;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.content.res.Configuration;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import javax.annotation.Nonnull;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.CustomConstructorServices.CustomConstructorIntentService;
import org.robolectric.CustomConstructorServices.CustomConstructorJobService;
import org.robolectric.CustomConstructorServices.CustomConstructorService;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(AndroidJUnit4.class)
@Config(manifest = "TestAndroidManifestWithAppComponentFactory.xml", minSdk = Build.VERSION_CODES.P)
public class CustomAppComponentFactoryTest {

  @Test
  public void recreate_instantiatesActivityWithCustomConstructor() {
    ActivityController<CustomConstructorActivity> controller =
        Robolectric.buildActivity(CustomConstructorActivity.class).setup();
    CustomConstructorActivity original = controller.get();

    controller.recreate();

    assertThat(controller.get()).isNotSameInstanceAs(original);
    assertThat(controller.get().getIntValue()).isEqualTo(100);
  }

  @Test
  public void configurationChange_instantiatesActivityWithCustomConstructor() {
    ActivityController<CustomConstructorActivity> controller =
        Robolectric.buildActivity(CustomConstructorActivity.class).setup();
    CustomConstructorActivity original = controller.get();
    Configuration config = new Configuration(original.getResources().getConfiguration());
    config.orientation =
        config.orientation == Configuration.ORIENTATION_LANDSCAPE
            ? Configuration.ORIENTATION_PORTRAIT
            : Configuration.ORIENTATION_LANDSCAPE;

    controller.configurationChange(config);

    assertThat(controller.get()).isNotSameInstanceAs(original);
    assertThat(controller.get().getIntValue()).isEqualTo(100);
  }

  @Test
  public void recreate_afterSetIntent_givesFactoryTheLaunchIntent() {
    Intent launchIntent = new Intent("launch");
    ActivityController<CustomConstructorActivity> controller =
        Robolectric.buildActivity(CustomConstructorActivity.class, launchIntent).setup();
    controller.get().setIntent(new Intent("replaced"));

    controller.recreate();

    assertThat(controller.get().getFactoryIntent().getAction()).isEqualTo("launch");
  }

  @Test
  public void configurationChange_afterSetIntent_givesFactoryTheLaunchIntent() {
    Intent launchIntent = new Intent("launch");
    ActivityController<CustomConstructorActivity> controller =
        Robolectric.buildActivity(CustomConstructorActivity.class, launchIntent).setup();
    CustomConstructorActivity original = controller.get();
    original.setIntent(new Intent("replaced"));
    Configuration config = new Configuration(original.getResources().getConfiguration());
    config.orientation =
        config.orientation == Configuration.ORIENTATION_LANDSCAPE
            ? Configuration.ORIENTATION_PORTRAIT
            : Configuration.ORIENTATION_LANDSCAPE;

    controller.configurationChange(config);

    assertThat(controller.get()).isNotSameInstanceAs(original);
    assertThat(controller.get().getFactoryIntent().getAction()).isEqualTo("launch");
  }

  @Test
  public void instantiateServiceWithCustomConstructor() {
    CustomConstructorService service = Robolectric.setupService(CustomConstructorService.class);
    assertThat(service.getIntValue()).isEqualTo(100);
  }

  @Test
  public void instantiateIntentServiceWithCustomConstructor() {
    CustomConstructorIntentService service =
        Robolectric.setupService(CustomConstructorIntentService.class);
    assertThat(service.getIntValue()).isEqualTo(100);
  }

  @Test
  public void instantiateJobServiceWithCustomConstructor() {
    CustomConstructorJobService service =
        Robolectric.setupService(CustomConstructorJobService.class);
    assertThat(service.getIntValue()).isEqualTo(100);
  }

  @Test
  public void instantiatePrivateServiceClass() {
    PrivateService service = Robolectric.setupService(PrivateService.class);
    assertThat(service.isCreated).isTrue();
  }

  @Test
  public void instantiateContentProviderWithCustomConstructor() {
    CustomConstructorContentProvider provider =
        Robolectric.setupContentProvider(CustomConstructorContentProvider.class);
    assertThat(provider.getIntValue()).isEqualTo(100);
  }

  @Test
  public void instantiateContentProviderWithCustomConstructorAndAuthority() {
    CustomConstructorContentProvider provider =
        Robolectric.setupContentProvider(
            CustomConstructorContentProvider.class, "org.robolectric.authority");
    assertThat(provider.getIntValue()).isEqualTo(100);
  }

  @Test
  public void instantiatePrivateContentProviderClass() {
    PrivateContentProvider provider =
        Robolectric.setupContentProvider(PrivateContentProvider.class);
    assertThat(provider.isCreated).isTrue();
  }

  @Test
  @SuppressWarnings("deprecation")
  public void instantiateActivityWithCustomConstructor() {
    CustomConstructorActivity activity = Robolectric.setupActivity(CustomConstructorActivity.class);
    assertThat(activity.getIntValue()).isEqualTo(100);
  }

  @Test
  public void instantiateActivityWithCustomConstructorAndIntent() {
    Uri intentUri = Uri.parse("https://robolectric.org");
    Intent intent = new Intent(Intent.ACTION_VIEW, intentUri);
    try (ActivityController<CustomConstructorActivity> activity =
        Robolectric.buildActivity(CustomConstructorActivity.class, intent)) {
      assertThat(activity.get().getIntValue()).isEqualTo(100);
      assertThat(activity.get().getIntent().getData()).isEqualTo(intentUri);
      assertThat(activity.get().getIntent().getAction()).isEqualTo(Intent.ACTION_VIEW);
    }
  }

  @Test
  @SuppressWarnings("deprecation")
  public void instantiatePrivateActivityClass() {
    PrivateActivity activity = Robolectric.setupActivity(PrivateActivity.class);
    assertThat(activity.isCreated).isTrue();
  }

  private static class PrivateService extends Service {
    public boolean isCreated = false;

    @Override
    public void onCreate() {
      super.onCreate();
      isCreated = true;
    }

    @Override
    public IBinder onBind(Intent intent) {
      return null;
    }
  }

  private static class PrivateContentProvider extends ContentProvider {
    public boolean isCreated = false;

    @Override
    public boolean onCreate() {
      isCreated = true;
      return false;
    }

    @Override
    public Cursor query(
        @Nonnull Uri uri, String[] strings, String s, String[] strings1, String s1) {
      return null;
    }

    @Override
    public String getType(@Nonnull Uri uri) {
      return null;
    }

    @Override
    public Uri insert(@Nonnull Uri uri, ContentValues contentValues) {
      return null;
    }

    @Override
    public int delete(@Nonnull Uri uri, String s, String[] strings) {
      return 0;
    }

    @Override
    public int update(@Nonnull Uri uri, ContentValues contentValues, String s, String[] strings) {
      return 0;
    }
  }

  private static class PrivateActivity extends Activity {
    public boolean isCreated = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
      super.onCreate(savedInstanceState);
      isCreated = true;
    }
  }
}
