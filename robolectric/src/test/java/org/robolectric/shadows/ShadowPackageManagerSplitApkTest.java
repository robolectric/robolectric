package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.O;
import static com.google.common.truth.Truth.assertThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** Tests for split APK support in {@link ShadowPackageManager}. */
@RunWith(AndroidJUnit4.class)
public class ShadowPackageManagerSplitApkTest {

  private Application application;
  private PackageManager packageManager;

  @Before
  public void setUp() {
    application = ApplicationProvider.getApplicationContext();
    packageManager = application.getPackageManager();
  }

  @Test
  @Config(minSdk = O)
  public void installPackage_propagatesSplitNamesFromPackageInfoToApplicationInfo()
      throws Exception {
    PackageInfo packageInfo = new PackageInfo();
    packageInfo.packageName = "com.example.frompkg";
    packageInfo.splitNames = new String[] {"feature_a", "config.xxhdpi"};

    shadowOf(packageManager).installPackage(packageInfo);

    ApplicationInfo appInfo = packageManager.getApplicationInfo("com.example.frompkg", 0);
    assertThat(appInfo.splitNames).asList().containsExactly("feature_a", "config.xxhdpi").inOrder();
  }

  @Test
  @Config(minSdk = O)
  public void installPackage_propagatesSplitNamesFromApplicationInfoToPackageInfo()
      throws Exception {
    PackageInfo packageInfo = new PackageInfo();
    packageInfo.packageName = "com.example.fromapp";
    packageInfo.applicationInfo = new ApplicationInfo();
    packageInfo.applicationInfo.packageName = "com.example.fromapp";
    packageInfo.applicationInfo.splitNames = new String[] {"feature_b"};

    shadowOf(packageManager).installPackage(packageInfo);

    PackageInfo installed = packageManager.getPackageInfo("com.example.fromapp", 0);
    assertThat(installed.splitNames).asList().containsExactly("feature_b");
  }

  @Test
  public void installPackage_propagatesSplitPublicSourceDirsFromSplitSourceDirs() throws Exception {
    PackageInfo packageInfo = new PackageInfo();
    packageInfo.packageName = "com.example.dirs";
    packageInfo.applicationInfo = new ApplicationInfo();
    packageInfo.applicationInfo.packageName = "com.example.dirs";
    packageInfo.applicationInfo.splitSourceDirs = new String[] {"/path/to/split_a.apk"};

    shadowOf(packageManager).installPackage(packageInfo);

    ApplicationInfo appInfo = packageManager.getApplicationInfo("com.example.dirs", 0);
    assertThat(appInfo.splitPublicSourceDirs).asList().containsExactly("/path/to/split_a.apk");
  }

  @Test
  public void installPackage_withSplitSourceDirs_loadsAssetsViaGetResourcesForApplication()
      throws Exception {
    String pkgName = "com.example.splitassets";
    Path splitApk = createAssetSplitApk("feature_split", "split.txt", "hello-split");
    PackageInfo packageInfo = new PackageInfo();
    packageInfo.packageName = pkgName;
    packageInfo.applicationInfo = new ApplicationInfo();
    packageInfo.applicationInfo.packageName = pkgName;
    packageInfo.applicationInfo.splitSourceDirs = new String[] {splitApk.toString()};

    shadowOf(packageManager).installPackage(packageInfo);

    Resources resources = packageManager.getResourcesForApplication(pkgName);
    assertThat(readAsset(resources.getAssets(), "split.txt")).isEqualTo("hello-split");
  }

  private static Path createAssetSplitApk(String prefix, String assetPath, String content)
      throws IOException {
    Path dir = RuntimeEnvironment.getTempDirectory().createIfNotExists("split-test-apks");
    Path apkFile = Files.createTempFile(dir, prefix + "-", ".apk");
    try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(apkFile))) {
      zos.putNextEntry(new ZipEntry("assets/" + assetPath));
      zos.write(content.getBytes(UTF_8));
      zos.closeEntry();
    }
    return apkFile;
  }

  private static String readAsset(android.content.res.AssetManager assets, String path)
      throws IOException {
    try (BufferedReader reader =
        new BufferedReader(new InputStreamReader(assets.open(path), UTF_8))) {
      return reader.readLine();
    }
  }
}
