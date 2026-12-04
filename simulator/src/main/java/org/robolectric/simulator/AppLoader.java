package org.robolectric.simulator;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import com.google.common.base.Preconditions;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.internal.AndroidTestEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.SQLiteMode;
import org.robolectric.annotation.experimental.LazyApplication;
import org.robolectric.internal.AndroidSandbox;
import org.robolectric.manifest.AndroidManifest;
import org.robolectric.pluginapi.config.Configurer;
import org.robolectric.util.inject.Injector;

/** Loads an apk into the simulator */
public class AppLoader implements Runnable {

  static final String LOOPER_MODE_PROPERTY = "robolectric.looperMode";

  private final AndroidSandbox sandbox;

  private final Path apkPath;

  public AppLoader(AndroidSandbox sandbox, Path apkPath) {
    this.sandbox = sandbox;
    this.apkPath = apkPath;
  }

  @SuppressWarnings("unchecked")
  private Config getBestConfig() {
    Injector injector =
        new Injector.Builder().bind(Properties.class, System.getProperties()).build();
    Configurer<?>[] configurers = injector.getInstance(Configurer[].class);
    Configurer<Config> bestConfigConfigurer = null;
    for (Configurer<?> configurer : configurers) {
      if (configurer.getConfigClass().equals(Config.class)) {
        // The array is sorted based on priority and Supersedes annotations, so the first
        // configurer in the list is the best one.
        bestConfigConfigurer = (Configurer<Config>) configurer;
        break;
      }
    }
    return bestConfigConfigurer.defaultConfig();
  }

  @Override
  public void run() {
    Thread.currentThread().setContextClassLoader(sandbox.getRobolectricClassLoader());
    // Android always has a default uncaught exception handler, and apps' crash reporters wrap it.
    // With robolectric.installDefaultUncaughtExceptionHandler, which the simulator Gradle plugin
    // sets, AndroidTestEnvironment installs one that logs the crash and then hands it to this one,
    // so a crash on another thread ends the simulator, like a crash on the main thread does.
    Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> System.exit(1));

    LooperMode.Mode looperMode = getLooperMode();

    AndroidManifest manifest = new AndroidManifest(null, null, null, null, "", this.apkPath);

    FixedConfiguration configuration =
        FixedConfiguration.newBuilder()
            .put(ConscryptMode.Mode.class, ConscryptMode.Mode.ON)
            .put(LooperMode.Mode.class, looperMode)
            .put(LazyApplication.LazyLoad.class, LazyApplication.LazyLoad.OFF)
            .put(GraphicsMode.Mode.class, GraphicsMode.Mode.NATIVE)
            .put(SQLiteMode.Mode.class, SQLiteMode.Mode.NATIVE)
            .put(Config.class, getBestConfig())
            .build();

    AndroidTestEnvironment testEnvironment = (AndroidTestEnvironment) sandbox.getTestEnvironment();
    // Android creates the manifest's content providers before Application.onCreate, and libraries
    // such as androidx.startup and Firebase initialize themselves from one.
    testEnvironment.setInstallContentProviders(true);
    testEnvironment.setUpApplicationState("simulator", configuration, manifest);

    Application application = RuntimeEnvironment.getApplication();

    // Create an intent that will find the main launcher activity
    Intent intent = new Intent(Intent.ACTION_MAIN, null);
    intent.addCategory(Intent.CATEGORY_LAUNCHER);

    // Query the PackageManager for activities matching the intent
    List<ResolveInfo> resolveInfoList =
        application.getPackageManager().queryIntentActivities(intent, 0);

    Preconditions.checkArgument(
        !resolveInfoList.isEmpty(), "Could not find a launcher Activity in provided manifest");

    ActivityInfo activityInfo = firstInManifestOrder(application, resolveInfoList);

    Objects.requireNonNull(activityInfo);
    Objects.requireNonNull(activityInfo.name);
    // An activity alias names the alias, not a class; launch the activity it targets.
    String activityClassName =
        activityInfo.targetActivity != null ? activityInfo.targetActivity : activityInfo.name;
    // Start the main Activity
    try {
      Class<? extends Activity> activityClass =
          Class.forName(activityClassName).asSubclass(Activity.class);
      new Simulator(activityClass).start();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  static LooperMode.Mode getLooperMode() {
    String looperModeProperty = System.getProperty(LOOPER_MODE_PROPERTY);
    if (looperModeProperty == null) {
      return LooperMode.Mode.PAUSED;
    }
    LooperMode.Mode looperMode = LooperMode.Mode.valueOf(looperModeProperty);
    Preconditions.checkArgument(
        looperMode == LooperMode.Mode.PAUSED || looperMode == LooperMode.Mode.RUNNING,
        "Unsupported robolectric.looperMode: %s. Only PAUSED and RUNNING are supported.",
        looperMode);
    return looperMode;
  }

  /**
   * Returns the launcher that the manifest declares first. Robolectric's PackageManager returns
   * activities sorted by name, but a merged manifest lists the app's own activities before the ones
   * its libraries add, such as LeakCanary's launcher, and Android launches the first one.
   */
  private static ActivityInfo firstInManifestOrder(
      Application application, List<ResolveInfo> launchers) {
    try {
      PackageInfo packageInfo =
          application
              .getPackageManager()
              .getPackageInfo(application.getPackageName(), PackageManager.GET_ACTIVITIES);
      if (packageInfo.activities != null) {
        for (ActivityInfo declared : packageInfo.activities) {
          for (ResolveInfo launcher : launchers) {
            if (launcher.activityInfo.name.equals(declared.name)) {
              return launcher.activityInfo;
            }
          }
        }
      }
    } catch (PackageManager.NameNotFoundException e) {
      // Fall back to the first launcher below.
    }
    return launchers.get(0).activityInfo;
  }
}
