package org.robolectric.shadows;

import android.content.pm.PackageInfo;
import android.content.pm.PackageParser;
import android.content.pm.PackageParser.Callback;
import android.content.pm.PackageParser.Package;
import android.content.res.AssetManager;
import android.content.res.XmlResourceParser;
import android.os.Build;
import android.util.DisplayMetrics;
import android.util.Log;
import java.io.File;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLog.LogItem;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.Static;
import org.robolectric.util.reflector.WithType;
import org.xmlpull.v1.XmlPullParser;

@Implements(value = PackageParser.class, isInAndroidSdk = false)
@SuppressWarnings("NewApi")
public class ShadowPackageParser {

  /** Parses an AndroidManifest.xml file using the framework PackageParser. */
  public static Package callParsePackage(Path apkFile) {
    PackageParser packageParser = new PackageParser();

    // The deprecated PackageParser emits warnings for manifest elements it doesn't understand,
    // such as <queries> (API 30) and <property> under <service> (API 33). These are valid
    // manifest elements - the warnings are an artifact of using the deprecated parser.
    // Suppress them to avoid spamming logs on every test class initialization.
    // Note: this level intentionally persists for the duration of the test class.
    // ShadowLog.reset() (called by @Resetter between test classes) restores the default.
    ShadowLog.setLoggable("PackageParser", Log.ERROR);

    try {
      // TODO(christianw/brettchabot): workaround for NPE from probable bug in Q.
      // Can be removed when upstream properly handles a null callback
      // PackageParser#setMinAspectRatio(Package)
      if (RuntimeEnvironment.getApiLevel() >= Build.VERSION_CODES.Q) {
        QHelper.setCallback(packageParser);
      }
      Package thePackage = packageParser.parsePackage(apkFile.toFile(), 0);

      if (thePackage == null) {
        List<LogItem> logItems = ShadowLog.getLogsForTag("PackageParser");
        if (logItems.isEmpty()) {
          throw new RuntimeException("Failed to parse package " + apkFile);
        } else {
          // Prefer the first error-level log; fall back to the first entry if none found,
          // since warnings (e.g. "Unknown element") may precede the actual parse failure.
          LogItem logItem =
              logItems.stream()
                  .filter(i -> i.type >= Log.ERROR)
                  .findFirst()
                  .orElse(logItems.get(0));
          throw new RuntimeException(
              "Failed to parse package " + apkFile + ": " + logItem.msg, logItem.throwable);
        }
      }

      if (RuntimeEnvironment.getApiLevel() >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        applyRequiredDisplayCategories(thePackage, apkFile);
      }
      return thePackage;
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  private static final String ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android";

  /**
   * Sets {@link android.content.pm.ActivityInfo#requiredDisplayCategory} (U+) from the manifest.
   * The legacy {@link PackageParser} predates the attribute and skips it, so every activity's
   * category was null; a device parses it with {@code ParsingPackageUtils}. A manifest that cannot
   * be read leaves the categories unset.
   */
  private static void applyRequiredDisplayCategories(Package thePackage, Path apkFile) {
    if (thePackage.activities == null || thePackage.activities.isEmpty()) {
      return;
    }
    Map<String, String> categories = new HashMap<>();
    AssetManager assets = new AssetManager();
    try {
      int cookie = assets.addAssetPath(apkFile.toString());
      if (cookie == 0) {
        return;
      }
      try (XmlResourceParser parser =
          assets.openXmlResourceParser(cookie, PackageParser.ANDROID_MANIFEST_FILENAME)) {
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT) {
          if (type != XmlPullParser.START_TAG
              || !("activity".equals(parser.getName())
                  || "activity-alias".equals(parser.getName()))) {
            continue;
          }
          String category = parser.getAttributeValue(ANDROID_NAMESPACE, "requiredDisplayCategory");
          String name = parser.getAttributeValue(ANDROID_NAMESPACE, "name");
          if (category != null && name != null) {
            categories.put(className(thePackage.packageName, name), category);
          }
        }
      }
    } catch (Exception e) {
      Log.w("PackageParser", "Couldn't read requiredDisplayCategory from " + apkFile, e);
      return;
    } finally {
      assets.close();
    }
    for (PackageParser.Activity activity : thePackage.activities) {
      String category = categories.get(activity.info.name);
      if (category != null) {
        activity.info.requiredDisplayCategory = category;
      }
    }
  }

  /** A manifest class name as the parser expands it: relative names are under the package. */
  private static String className(String packageName, String name) {
    if (name.startsWith(".")) {
      return packageName + name;
    }
    return name.indexOf('.') < 0 ? packageName + "." + name : name;
  }

  /** Prevents ClassNotFoundError for Callback on pre-26. */
  private static class QHelper {
    private static void setCallback(PackageParser packageParser) {
      // TODO(christianw): this should be a CallbackImpl with the ApplicationPackageManager...

      packageParser.setCallback(
          new Callback() {
            @Override
            public boolean hasFeature(String s) {
              return false;
            }

            // @Override for SDK < 30
            public String[] getOverlayPaths(String s, String s1) {
              return null;
            }

            // @Override for SDK < 30
            public String[] getOverlayApks(String s) {
              return null;
            }
          });
    }
  }

  /** Accessor interface for {@link PackageParser}'s internals. */
  @ForType(PackageParser.class)
  interface PackageParserReflector {

    @Static
    PackageInfo generatePackageInfo(
        PackageParser.Package p,
        int[] gids,
        int flags,
        long firstInstallTime,
        long lastUpdateTime,
        Set<String> grantedPermissions,
        @WithType("android.content.pm.PackageUserState") Object state);

    default PackageInfo generatePackageInfo(
        PackageParser.Package p,
        int[] gids,
        int flags,
        long firstInstallTime,
        long lastUpdateTime) {

      return generatePackageInfo(
          p,
          gids,
          flags,
          firstInstallTime,
          lastUpdateTime,
          (Set<String>) new HashSet<String>(),
          newPackageUserState());
    }

    Package parsePackage(File file, String fileName, DisplayMetrics displayMetrics, int flags);
  }

  private static Object newPackageUserState() {
    try {
      return ReflectionHelpers.newInstance(Class.forName("android.content.pm.PackageUserState"));
    } catch (ClassNotFoundException e) {
      throw new AssertionError(e);
    }
  }

  /** Accessor interface for {@link Package}'s internals. */
  @ForType(Package.class)
  public interface PackageReflector {

    @Accessor("mPath")
    String getPath();
  }
}
