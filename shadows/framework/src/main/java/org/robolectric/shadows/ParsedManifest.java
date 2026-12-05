package org.robolectric.shadows;

import static org.robolectric.util.reflector.Reflector.reflector;

import android.content.pm.PackageManager.Property;
import android.content.pm.parsing.result.ParseInput;
import android.content.pm.parsing.result.ParseResult;
import android.content.pm.parsing.result.ParseTypeImpl;
import android.content.res.TypedArray;
import android.os.Build.VERSION_CODES;
import android.util.Log;
import com.android.internal.pm.parsing.pkg.PackageImpl;
import com.android.internal.pm.parsing.pkg.ParsedPackage;
import com.android.internal.pm.pkg.component.ParsedActivity;
import com.android.internal.pm.pkg.component.ParsedComponent;
import com.android.internal.pm.pkg.parsing.ParsingPackage;
import com.android.internal.pm.pkg.parsing.ParsingPackageUtils;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.Static;

/**
 * What an APK's manifest declares that the legacy {@code PackageParser} Robolectric uses skips,
 * read by parsing the APK with the framework's {@code ParsingPackageUtils}, as a device does. Only
 * call on S+.
 */
final class ParsedManifest {

  private static final String TAG = "ParsedManifest";

  private static final ParsedManifest EMPTY =
      new ParsedManifest(Collections.emptyList(), Collections.emptyMap());

  /** The parse of each APK, which stays the same for the life of the process. */
  private static final Map<File, ParsedManifest> cache = new HashMap<>();

  /** The {@code <property>} elements of the application and its components. */
  final List<Property> properties;

  /**
   * Each activity's {@code android:requiredDisplayCategory} (U+), by class name. Activities without
   * one are absent.
   */
  final Map<String, String> requiredDisplayCategories;

  private ParsedManifest(List<Property> properties, Map<String, String> requiredDisplayCategories) {
    this.properties = properties;
    this.requiredDisplayCategories = requiredDisplayCategories;
  }

  /** Returns the parse of the manifest of the APK at {@code apkPath}. */
  static ParsedManifest forApk(String apkPath) {
    return forApk(new File(apkPath));
  }

  /** Returns the parse of the manifest of {@code apk}. */
  static synchronized ParsedManifest forApk(File apk) {
    return cache.computeIfAbsent(apk, ParsedManifest::parse);
  }

  private static ParsedManifest parse(File apk) {
    try {
      return RuntimeEnvironment.getApiLevel() >= VERSION_CODES.VANILLA_ICE_CREAM
          ? InternalParser.parse(apk)
          : parseWithServerParser(apk);
    } catch (RuntimeException | LinkageError e) {
      // The parser can reach framework classes Robolectric lacks, such as SharedUidMigration.
      Log.w(TAG, "Could not parse " + apk, e);
      return EMPTY;
    }
  }

  /** S to U, where {@code parseDefault} supplies its own callback. */
  private static ParsedManifest parseWithServerParser(File apk) {
    ParseInput input = ParseTypeImpl.forParsingWithoutPlatformCompat();
    ParseResult<?> result =
        RuntimeEnvironment.getApiLevel() <= VERSION_CODES.S_V2
            ? reflector(ParsingPackageUtilsSReflector.class)
                .parseDefault(input, apk, 0, Collections.emptyList(), false)
            : reflector(ParsingPackageUtilsTReflector.class)
                .parseDefault(input, apk, 0, Collections.emptyList(), false);
    if (result.isError()) {
      logError(apk, result);
      return EMPTY;
    }
    Object pkg = result.getResult();
    List<Property> properties = new ArrayList<>(propertiesOf(pkg));
    for (String getter :
        new String[] {"getActivities", "getReceivers", "getServices", "getProviders"}) {
      for (Object component : ReflectionHelpers.<List<?>>callInstanceMethod(pkg, getter)) {
        properties.addAll(propertiesOf(component));
      }
    }
    Map<String, String> categories = new HashMap<>();
    if (RuntimeEnvironment.getApiLevel() >= VERSION_CODES.UPSIDE_DOWN_CAKE) {
      for (Object activity : ReflectionHelpers.<List<?>>callInstanceMethod(pkg, "getActivities")) {
        putCategory(
            categories,
            ReflectionHelpers.callInstanceMethod(activity, "getName"),
            ReflectionHelpers.callInstanceMethod(activity, "getRequiredDisplayCategory"));
      }
    }
    return new ParsedManifest(properties, categories);
  }

  private static void putCategory(
      Map<String, String> categories, String className, String category) {
    if (className != null && category != null) {
      categories.put(className, category);
    }
  }

  private static List<Property> propertiesOf(Object packageOrComponent) {
    Map<String, Property> properties =
        ReflectionHelpers.callInstanceMethod(packageOrComponent, "getProperties");
    return new ArrayList<>(properties.values());
  }

  private static void logError(File apk, ParseResult<?> result) {
    Log.w(TAG, "Could not parse " + apk + ": " + result.getErrorMessage(), result.getException());
  }

  /** V+, where the parser moved to {@code com.android.internal}. Not loaded on earlier SDKs. */
  private static final class InternalParser {
    static ParsedManifest parse(File apk) {
      ParseResult<ParsedPackage> result =
          ParsingPackageUtils.parseDefault(
              ParseTypeImpl.forParsingWithoutPlatformCompat(),
              apk,
              0,
              Collections.emptyList(),
              false,
              new Callback());
      if (result.isError()) {
        logError(apk, result);
        return EMPTY;
      }
      ParsedPackage pkg = result.getResult();
      List<Property> properties = new ArrayList<>(pkg.getProperties().values());
      List<ParsedComponent> components = new ArrayList<>();
      components.addAll(pkg.getActivities());
      components.addAll(pkg.getReceivers());
      components.addAll(pkg.getServices());
      components.addAll(pkg.getProviders());
      for (ParsedComponent component : components) {
        properties.addAll(component.getProperties().values());
      }
      Map<String, String> categories = new HashMap<>();
      for (ParsedActivity activity : pkg.getActivities()) {
        putCategory(categories, activity.getName(), activity.getRequiredDisplayCategory());
      }
      return new ParsedManifest(properties, categories);
    }
  }

  /** What the system's {@code PackageParser2} passes, without features or allowlists. */
  private static final class Callback implements ParsingPackageUtils.Callback {
    @Override
    public boolean hasFeature(String feature) {
      return false;
    }

    @Override
    public ParsingPackage startParsingPackage(
        String packageName,
        String baseApkPath,
        String path,
        TypedArray manifestArray,
        boolean isCoreApp) {
      return PackageImpl.forParsing(packageName, baseApkPath, path, manifestArray, isCoreApp, this);
    }

    @Override
    public Set<String> getHiddenApiWhitelistedApps() {
      return Collections.emptySet();
    }

    @Override
    public Set<String> getInstallConstraintsAllowlist() {
      return Collections.emptySet();
    }
  }

  @ForType(className = "android.content.pm.parsing.ParsingPackageUtils")
  interface ParsingPackageUtilsSReflector {
    @Static
    ParseResult<?> parseDefault(
        ParseInput input,
        File file,
        int parseFlags,
        List<?> splitPermissions,
        boolean collectCertificates);
  }

  @ForType(className = "com.android.server.pm.pkg.parsing.ParsingPackageUtils")
  interface ParsingPackageUtilsTReflector {
    @Static
    ParseResult<?> parseDefault(
        ParseInput input,
        File file,
        int parseFlags,
        List<?> splitPermissions,
        boolean collectCertificates);
  }
}
