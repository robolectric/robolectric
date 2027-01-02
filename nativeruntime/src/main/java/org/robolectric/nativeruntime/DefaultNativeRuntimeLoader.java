package org.robolectric.nativeruntime;

import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.O;
import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static com.google.common.base.StandardSystemProperty.OS_ARCH;
import static com.google.common.base.StandardSystemProperty.OS_NAME;
import static java.nio.file.Files.copy;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.COPY_ATTRIBUTES;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.database.CursorWindow;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Build.VERSION;
import android.text.Hyphenator;
import com.google.auto.service.AutoService;
import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Iterables;
import com.google.common.hash.Hashing;
import com.google.common.io.ByteStreams;
import com.google.common.io.Files;
import com.google.common.io.Resources;
import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import javax.annotation.Priority;
import org.robolectric.internal.NativeRuntimeLibraryClaims;
import org.robolectric.pluginapi.NativeRuntimeLoader;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.Logger;
import org.robolectric.util.OsUtil;
import org.robolectric.util.PerfStatsCollector;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import org.robolectric.util.TempDirectory;
import org.robolectric.util.inject.Injector;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.Direct.DirectFormat;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.Static;

/** Loads the Robolectric native runtime. */
@AutoService(NativeRuntimeLoader.class)
@Priority(Integer.MIN_VALUE)
public class DefaultNativeRuntimeLoader implements NativeRuntimeLoader {
  protected static final AtomicBoolean loaded = new AtomicBoolean(false);

  private static final AtomicReference<NativeRuntimeLoader> nativeRuntimeLoader =
      new AtomicReference<>();

  private static final String ASSET_CACHE_DIR_NAME = "robolectric-nativeruntime-assets";

  /** Written once a cache directory is fully populated, so partial extractions are never used. */
  private static final String ASSET_CACHE_MARKER = ".complete";

  protected static final String METHOD_BINDING_FORMAT = "$$robo$$${method}$nativeBinding";
  private static final String HYPHEN_DATA_DIR = "hyphen-data";
  private static final String FONTS_DIR = "fonts";
  private static final String ICU_DIR = "icu";

  // These system properties are used to configure JNI registration for RNG (libandroid_runtime)
  // when it is being loaded. They are also used by Paparazzi, which loads a different version of
  // libandroid_runtime that is packaged in Android Studio's LayoutLib. To ensure that RNG does not
  // inadvertently override the LayoutLib configuration, these properties are saved before RNG is
  // loaded and restored afterwards.
  private static final ImmutableList<String> PROPERTIES_TO_RESTORE =
      ImmutableList.of(
          "use_base_native_hostruntime", // Whether to use base HostRuntime or LayoutlibLoader.
          "core_native_classes", // Classes in base/core/jni to register.
          "graphics_native_classes", // Classes in libs/hwui/jni to register.
          "method_binding_format" // Format for method binding. Used to support shadows in RNG.
          );

  // Core classes for which native methods are to be registered for Android V and above.
  protected static final ImmutableList<String> CORE_CLASS_NATIVES =
      ImmutableList.copyOf(
          new String[] {
            "android.animation.PropertyValuesHolder",
            "android.database.CursorWindow",
            "android.database.sqlite.SQLiteConnection",
            "android.database.sqlite.SQLiteRawStatement",
            "android.media.ImageReader",
            "android.os.SystemProperties",
            "android.text.Hyphenator",
            "android.view.Surface",
            "com.android.internal.util.VirtualRefBasePtr",
            "libcore.util.NativeAllocationRegistry",
          });

  // Resource classes for which native methods are to be registered for Android Baklava and above.
  private static final ImmutableList<String> RESOURCE_CLASS_NATIVES =
      ImmutableList.copyOf(
          new String[] {
            "android.content.res.ApkAssets",
            "android.content.res.AssetManager",
            "android.content.res.StringBlock",
            "android.content.res.XmlBlock",
          });

  // Graphics classes for which native methods are to be registered.
  protected static final ImmutableList<String> GRAPHICS_CLASS_NATIVES =
      ImmutableList.copyOf(
          new String[] {
            "android.graphics.Bitmap",
            "android.graphics.BitmapFactory",
            "android.graphics.BitmapRegionDecoder",
            "android.graphics.ByteBufferStreamAdaptor",
            "android.graphics.Camera",
            "android.graphics.Canvas",
            "android.graphics.CanvasProperty",
            "android.graphics.Color",
            "android.graphics.ColorFilter",
            "android.graphics.ColorSpace",
            "android.graphics.CreateJavaOutputStreamAdaptor",
            "android.graphics.DrawFilter",
            "android.graphics.FontFamily",
            "android.graphics.Gainmap",
            "android.graphics.Graphics",
            "android.graphics.HardwareRenderer",
            "android.graphics.HardwareRendererObserver",
            "android.graphics.ImageDecoder",
            "android.graphics.Interpolator",
            "android.graphics.MaskFilter",
            "android.graphics.Matrix",
            "android.graphics.NinePatch",
            "android.graphics.Paint",
            "android.graphics.Path",
            "android.graphics.PathEffect",
            "android.graphics.PathIterator",
            "android.graphics.PathMeasure",
            "android.graphics.Picture",
            "android.graphics.RecordingCanvas",
            "android.graphics.Region",
            "android.graphics.RenderEffect",
            "android.graphics.RenderNode",
            "android.graphics.Shader",
            "android.graphics.Typeface",
            "android.graphics.YuvImage",
            "android.graphics.animation.NativeInterpolatorFactory",
            "android.graphics.animation.RenderNodeAnimator",
            "android.graphics.drawable.AnimatedVectorDrawable",
            "android.graphics.drawable.AnimatedImageDrawable",
            "android.graphics.drawable.VectorDrawable",
            "android.graphics.fonts.Font",
            "android.graphics.fonts.FontFamily",
            "android.graphics.text.LineBreaker",
            "android.graphics.text.MeasuredText",
            "android.graphics.text.TextRunShaper",
            "android.util.PathParser",
          });

  /**
   * {@code DEFERRED_STATIC_INITIALIZERS} that invoke their own native methods in static
   * initializers. Unlike libcore, registering JNI on the JVM causes static initialization to be
   * performed on the class. Because of this, static initializers cannot invoke the native methods
   * of the class under registration. Executing these static initializers must be deferred until
   * after JNI has been registered.
   */
  protected static final ImmutableList<String> DEFERRED_STATIC_INITIALIZERS =
      ImmutableList.copyOf(
          new String[] {
            "android.graphics.FontFamily",
            "android.graphics.Path",
            "android.graphics.PathIterator",
            "android.graphics.Typeface",
            "android.graphics.text.MeasuredText$Builder",
            "android.media.ImageReader",
          });

  private TempDirectory extractDirectory;

  /**
   * Where the hyphen data was made available. This is a shared directory when it is shared, and
   * {@link #extractDirectory}'s base path otherwise.
   */
  private Path hyphenDataDirectory;

  public static void injectAndLoad() {
    // Ensure a single instance.
    synchronized (nativeRuntimeLoader) {
      if (nativeRuntimeLoader.get() == null) {
        Injector injector = new Injector.Builder(CursorWindow.class.getClassLoader()).build();
        NativeRuntimeLoader loader = injector.getInstance(NativeRuntimeLoader.class);
        nativeRuntimeLoader.set(loader);
      }
    }
    nativeRuntimeLoader.get().ensureLoaded();
  }

  /** Overridable in Android, due to private resources. */
  protected void maybeCopyExtraResources(TempDirectory dir) {
    // default to no-op
  }

  /** Overridable in Android, due to changing shadows in private branches. */
  protected List<String> getCoreClassNatives() {
    if (VERSION.SDK_INT >= BAKLAVA) {
      return ImmutableList.<String>builder()
          .addAll(CORE_CLASS_NATIVES)
          .addAll(RESOURCE_CLASS_NATIVES)
          .build();
    }
    return CORE_CLASS_NATIVES;
  }

  /** Overridable in Android, due to changing shadows in private branches. */
  protected List<String> getDeferredStaticInitializers() {
    return DEFERRED_STATIC_INITIALIZERS;
  }

  /** Overridable in Android, due to changing shadows in private branches. */
  protected List<String> getGraphicsNatives() {
    return GRAPHICS_CLASS_NATIVES;
  }

  @Override
  public synchronized void ensureLoaded() {
    if (loaded.get()) {
      return;
    }

    if (!isSupported()) {
      String errorMessage =
          String.format(
              "The Robolectric native runtime is not supported on %s (%s)",
              OS_NAME.value(), OS_ARCH.value());
      throw new AssertionError(errorMessage);
    }
    loaded.set(true);

    try {
      PerfStatsCollector.getInstance()
          .measure(
              "loadNativeRuntime",
              () -> {
                extractDirectory = new TempDirectory("nativeruntime");
                hyphenDataDirectory = extractDirectory.getBasePath();

                if (VERSION.SDK_INT >= O) {
                  // Only copy fonts if graphics is supported, not just SQLite.
                  maybeCopyFonts();
                  maybeCopyHyphenData();
                }
                Map<String, String> originalProperties = new HashMap<>();
                maybeCopyIcuData();
                maybeCopyExtraResources(extractDirectory);
                if (isAndroidVOrGreater()) {
                  originalProperties = saveSystemProperties();
                  System.setProperty("use_base_native_hostruntime", "true");
                  System.setProperty(
                      "core_native_classes", String.join(",", getCoreClassNatives()));
                  System.setProperty(
                      "graphics_native_classes", String.join(",", getGraphicsNatives()));
                  System.setProperty("method_binding_format", METHOD_BINDING_FORMAT);
                }
                try {
                  loadLibrary(extractDirectory);
                } finally {
                  restoreSystemProperties(originalProperties);
                }
                String hyphenDataDir =
                    hyphenDataDirectory.resolve(HYPHEN_DATA_DIR).toFile().getAbsolutePath();
                if (isAndroidVOrGreater()) {
                  invokeDeferredStaticInitializers();
                  setNativeSystemProperty("ro.hyphen.data.dir", hyphenDataDir);
                  Typeface.loadPreinstalledSystemFontMap();
                } else {
                  System.setProperty("hyphen.data.dir", hyphenDataDir);
                }
                if (VERSION.SDK_INT >= O) {
                  initializeJniConstants();
                }
                if (VERSION.SDK_INT >= P) {
                  Hyphenator.init();
                }
              });
    } catch (IOException e) {
      throw new AssertionError("Unable to load Robolectric native runtime library", e);
    }
  }

  /**
   * A resource carried only by the android-all archive of the SDK under test, which from
   * VANILLA_ICE_CREAM supplies the ICU data and the hyphen data.
   */
  private static URL androidAllResource() {
    return Resources.getResource("build.prop");
  }

  private static File androidAllArchive() throws IOException {
    try {
      String jarPath =
          Iterables.get(Splitter.on('!').split(androidAllResource().toURI().toString()), 0)
              .substring("jar:file:".length());
      return new File(jarPath);
    } catch (URISyntaxException syntaxException) {
      throw new IOException(syntaxException);
    }
  }

  /** The single ICU dat entry of the given android-all archive. */
  private static JarEntry icuDatEntry(JarFile jarFile) {
    List<JarEntry> found = new ArrayList<>();
    Enumeration<JarEntry> entries = jarFile.entries();
    while (entries.hasMoreElements()) {
      JarEntry entry = entries.nextElement();
      if (entry.getName().startsWith(ICU_DIR + "/icudt") && !entry.isDirectory()) {
        found.add(entry);
      }
    }
    if (found.size() != 1) {
      throw new RuntimeException("More than one icudt file in android-all jar: " + found);
    }
    return found.get(0);
  }

  /** Attempts to load the ICU dat file. This is only relevant for native graphics. */
  private void maybeCopyIcuData() throws IOException {
    Path baseDir =
        assetDirectory(ICU_DIR, icuDataSource(), DefaultNativeRuntimeLoader::copyIcuData);
    System.setProperty("icu.data.path", icuDatPath(baseDir).toAbsolutePath().toString());
    System.setProperty("icu.locale.default", Locale.getDefault().toLanguageTag());
  }

  /**
   * A resource of the archive that supplies the ICU data, which keys the copy of it.
   *
   * <p>Up to UPSIDE_DOWN_CAKE that is the dat file itself, whose name is fixed. From
   * VANILLA_ICE_CREAM the dat file comes from the android-all archive under a name that varies with
   * its ICU version, and the only way to learn that name is to enumerate the archive, so {@code
   * build.prop} stands in for it. That keeps the enumeration off the path of a load which finds the
   * data already copied, and {@link #copyIcuData} reads the dat file out of this same archive, so
   * the copy always comes from the archive its directory is keyed by.
   */
  private static URL icuDataSource() {
    try {
      return Build.VERSION.SDK_INT <= UPSIDE_DOWN_CAKE
          ? Resources.getResource(ICU_DIR + "/icudt68l.dat")
          : androidAllResource();
    } catch (IllegalArgumentException e) {
      System.out.println("Could not load icu data file ");
      throw new RuntimeException(e);
    }
  }

  /** The ICU dat file under the given directory, which holds exactly the one. */
  private static Path icuDatPath(Path baseDir) throws IOException {
    try (Stream<Path> files = java.nio.file.Files.list(baseDir.resolve(ICU_DIR))) {
      return Iterables.getOnlyElement(ImmutableList.copyOf(files.iterator()));
    }
  }

  private static void copyIcuData(Path baseDir) throws IOException {
    Path icuPath = baseDir.resolve(ICU_DIR);
    java.nio.file.Files.createDirectories(icuPath);
    if (Build.VERSION.SDK_INT <= UPSIDE_DOWN_CAKE) {
      URL icuDatUrl = Resources.getResource(ICU_DIR + "/icudt68l.dat");
      Resources.asByteSource(icuDatUrl)
          .copyTo(Files.asByteSink(icuPath.resolve("icudt68l.dat").toFile()));
      return;
    }
    // Read the dat file straight out of the archive that keyed this directory rather than
    // resolving it by name through the classpath. The instrumented and uninstrumented android-all
    // archives both carry one, so which of them the classpath answers with depends on the load,
    // and the copy has to come from the archive the key names.
    try (JarFile jarFile = new JarFile(androidAllArchive())) {
      JarEntry icuDatEntry = icuDatEntry(jarFile);
      String fileName = Iterables.getLast(Splitter.on('/').splitToList(icuDatEntry.getName()));
      // An archive entry can name anything, including a path that climbs out of the directory it
      // is being written under, so resolve it and check it stayed put before writing.
      Path icuDatPath = icuPath.resolve(fileName).normalize();
      if (!icuDatPath.startsWith(icuPath)) {
        throw new IOException("Unexpected ICU data entry name: " + icuDatEntry.getName());
      }
      try (InputStream input = jarFile.getInputStream(icuDatEntry)) {
        java.nio.file.Files.copy(input, icuDatPath, REPLACE_EXISTING);
      }
    }
  }

  /**
   * Attempts to copy the system fonts to a temporary directory. This is only relevant for native
   * graphics.
   */
  private void maybeCopyFonts() throws IOException {
    URL fontsResource;
    URI fontsUri;
    try {
      fontsResource = Resources.getResource(FONTS_DIR + "/");
      fontsUri = fontsResource.toURI();
    } catch (IllegalArgumentException | URISyntaxException e) {
      return;
    }

    Path baseDir =
        assetDirectory(
            FONTS_DIR,
            fontsResource,
            directory -> copyResourceDirectory(FONTS_DIR, fontsUri, directory));

    System.setProperty(
        "robolectric.nativeruntime.fontdir",
        // Android's FontListParser expects a trailing slash for the base font directory.
        baseDir.resolve(FONTS_DIR).toAbsolutePath() + File.separator);
  }

  /**
   * Attempts to copy the hyphen data to a temporary directory. This is only relevant for native
   * graphics.
   */
  private void maybeCopyHyphenData() throws IOException {
    URL hyphenDataResource;
    URI hyphenDataUri;
    try {
      hyphenDataResource = Resources.getResource(HYPHEN_DATA_DIR + "/");
      hyphenDataUri = hyphenDataResource.toURI();
    } catch (IllegalArgumentException | URISyntaxException e) {
      Logger.info("Could not load hyphen data files: " + e.getMessage());
      return;
    }

    hyphenDataDirectory =
        assetDirectory(
            HYPHEN_DATA_DIR,
            hyphenDataResource,
            directory -> copyResourceDirectory(HYPHEN_DATA_DIR, hyphenDataUri, directory));
  }

  /**
   * Copies every file of the classpath resource directory {@code directoryName} into a directory of
   * the same name under {@code baseDir}.
   *
   * <p>When the resources are packaged in a jar, the directory is walked through a zip {@link
   * FileSystem}. Such a filesystem may already be open for that jar in this JVM: another
   * Robolectric sandbox (a test class running several SDK levels) or {@code org.robolectric.res.Fs}
   * can hold one, and {@link FileSystems#newFileSystem} then throws {@link
   * FileSystemAlreadyExistsException}. In that case the existing filesystem is reused and left to
   * its owner. A filesystem opened here is always closed, even when the copy fails, so that it
   * never leaks into the next sandbox.
   */
  private static void copyResourceDirectory(String directoryName, URI directoryUri, Path baseDir)
      throws IOException {

    FileSystem ownedZipfs = null;
    if ("jar".equals(directoryUri.getScheme())) {
      try {
        ownedZipfs = FileSystems.newFileSystem(directoryUri, ImmutableMap.of("create", "true"));
      } catch (FileSystemAlreadyExistsException e) {
        // Already open elsewhere in this JVM: reuse it, its owner is responsible for closing it.
      }
    }

    try {
      java.nio.file.Files.createDirectories(baseDir.resolve(directoryName));
      try (Stream<Path> pathStream = java.nio.file.Files.walk(Paths.get(directoryUri))) {
        Iterator<Path> fileIterator = pathStream.iterator();
        while (fileIterator.hasNext()) {
          Path path = fileIterator.next();
          // Avoid copying parent directory.
          if (directoryName.equals(path.getFileName().toString())) {
            continue;
          }
          String resourcePath = directoryName + "/" + path.getFileName();
          URL resource = Resources.getResource(resourcePath);
          Path outputPath = baseDir.resolve(resourcePath);
          Resources.asByteSource(resource).copyTo(Files.asByteSink(outputPath.toFile()));
        }
      }
    } finally {
      if (ownedZipfs != null) {
        ownedZipfs.close();
      }
    }
  }

  /** Copies a group of the native runtime's data assets into the given directory. */
  private interface AssetCopier {
    void copyTo(Path directory) throws IOException;
  }

  /**
   * Makes the named group of data assets available and returns the directory holding it. The group
   * is shared with other loads where possible, and copied into this instance's own temporary
   * directory otherwise.
   */
  private Path assetDirectory(String group, URL source, AssetCopier copier) throws IOException {
    Path shared = sharedAssetDirectory(group, source, copier);
    if (shared != null) {
      return shared;
    }
    Path own = extractDirectory.getBasePath();
    copier.copyTo(own);
    return own;
  }

  /**
   * Returns a directory shared with other loads that holds the named group of data assets, copying
   * them into it if they are not there yet, or {@code null} if the group has to be copied per
   * instance instead.
   *
   * <p>Each group is keyed by the source that supplies it rather than by a single archive for all
   * of them, because they do not all come from the same place: the fonts, and the ICU data up to
   * UPSIDE_DOWN_CAKE, come from the nativeruntime dist archive, which is the same whatever the SDK
   * under test, while from VANILLA_ICE_CREAM the ICU data and the hyphen data come from that SDK's
   * android-all archive. Keying every group on one archive would hand a directory populated for one
   * SDK to a load running at another, which then points icu.data.path at an ICU dat file that was
   * never copied, since that file is named after its ICU version. Keying the groups separately also
   * keeps the fonts, by far the largest group, to a single copy across every SDK.
   *
   * <p>A lock file is held across the copy so that concurrent test JVMs (a build tool will
   * typically run several) cooperate rather than each writing the same files, and the marker file
   * is only written once the copy has finished, so a partially populated directory is never used.
   */
  private Path sharedAssetDirectory(String group, URL source, AssetCopier copier) {
    Path directory;
    try {
      directory = assetCacheDirectory(group, source, null);
    } catch (IOException | RuntimeException e) {
      Logger.info("Unable to determine native runtime asset cache directory: " + e.getMessage());
      return null;
    }
    if (directory == null) {
      return null;
    }
    Path marker = directory.resolve(ASSET_CACHE_MARKER);
    if (java.nio.file.Files.exists(marker)) {
      return directory;
    }
    Path lockFile = directory.resolveSibling(directory.getFileName() + ".lock");
    try {
      java.nio.file.Files.createDirectories(directory.getParent());
      try (RandomAccessFile lockHandle = new RandomAccessFile(lockFile.toFile(), "rw");
          FileChannel channel = lockHandle.getChannel();
          FileLock lock = channel.lock()) {
        // Another process may have finished while this one waited for the lock.
        if (java.nio.file.Files.exists(marker)) {
          return directory;
        }
        java.nio.file.Files.createDirectories(directory);
        copier.copyTo(directory);
        java.nio.file.Files.createFile(marker);
        Logger.info("Copied native runtime %s to %s", group, directory);
        return directory;
      }
    } catch (IOException | RuntimeException e) {
      // Fall back to copying into this instance's temporary directory.
      Logger.info("Unable to share native runtime " + group + ": " + e.getMessage());
      return null;
    }
  }

  /**
   * Returns the shared cache directory for the named group, keyed by the archive that supplies it,
   * or {@code null} if no archive supplies it. The cache root is created if needed and must be
   * private to the current user.
   */
  private static Path assetCacheDirectory(String group, URL source, Path cacheRoot)
      throws IOException {
    String identity = archiveIdentity(source);
    if (identity == null) {
      Logger.info("Not sharing native runtime %s: %s is not supplied by an archive", group, source);
      return null;
    }
    String key =
        Hashing.sha256().hashString(identity, StandardCharsets.UTF_8).toString().substring(0, 32);
    Path root =
        cacheRoot != null
            ? cacheRoot
            : Paths.get(System.getProperty("java.io.tmpdir"), ASSET_CACHE_DIR_NAME);
    ensurePrivateCacheRoot(root);
    return root.resolve(group + "-" + key);
  }

  /**
   * Creates the cache root if it is missing, and otherwise checks that it is a directory owned by
   * the current user and removes write access for everyone else. Native code is loaded from the
   * cache, and {@code java.io.tmpdir} is shared by every user on Linux, so a root another user
   * created must not be used.
   */
  private static void ensurePrivateCacheRoot(Path root) throws IOException {
    if (!root.getFileSystem().supportedFileAttributeViews().contains("posix")) {
      // Without POSIX permissions (Windows), the temporary directory is already per user.
      java.nio.file.Files.createDirectories(root);
      return;
    }
    try {
      java.nio.file.Files.createDirectory(
          root, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    } catch (FileAlreadyExistsException e) {
      // Checked below, like any existing root.
    }
    PosixFileAttributes attributes =
        java.nio.file.Files.readAttributes(
            root, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    UserPrincipal user =
        root.getFileSystem()
            .getUserPrincipalLookupService()
            .lookupPrincipalByName(System.getProperty("user.name"));
    if (!attributes.isDirectory() || !attributes.owner().equals(user)) {
      throw new IOException(root + " must be a directory owned by " + user);
    }
    Set<PosixFilePermission> permissions = attributes.permissions();
    if (permissions.contains(PosixFilePermission.GROUP_WRITE)
        || permissions.contains(PosixFilePermission.OTHERS_WRITE)) {
      // Roots created before this check got the user's umask, such as 0775 under umask 002.
      java.nio.file.Files.setPosixFilePermissions(
          root, PosixFilePermissions.fromString("rwx------"));
    }
  }

  /**
   * Identifies the archive that supplies the given resource by its location plus its size and
   * modification time, so that a rebuilt archive is not mistaken for a cached one. Returns {@code
   * null} if no archive supplies it.
   *
   * <p>These assets only ever arrive in a jar: the fonts and the ICU data up to UPSIDE_DOWN_CAKE
   * from the published nativeruntime dist archive, which ships prebuilt rather than being built
   * from source, and from VANILLA_ICE_CREAM the ICU and hyphen data from an android-all archive. A
   * resource sitting on the classpath unpacked could be edited in place without its location ever
   * changing, and nothing as cheap identifies it, so rather than key a shared directory on
   * something that stale it is not shared at all.
   */
  private static String archiveIdentity(URL resource) {
    if ("jar".equals(resource.getProtocol())) {
      String jarPath = Iterables.get(Splitter.on('!').split(resource.toString()), 0);
      String filePrefix = "jar:file:";
      if (jarPath.startsWith(filePrefix)) {
        File jarFile = new File(jarPath.substring(filePrefix.length()));
        if (jarFile.isFile()) {
          return jarFile.getAbsolutePath() + ":" + jarFile.length() + ":" + jarFile.lastModified();
        }
      }
    }
    return null;
  }

  private void loadLibrary(TempDirectory tempDirectory) throws IOException {
    URL libraryResource = Resources.getResource(nativeLibraryPath());
    Path libraryPath = prepareLibrary(libraryResource, runtimeFileName(), tempDirectory);
    Logger.info("Loading android native library from: %s", libraryPath);
    try {
      System.load(libraryPath.toAbsolutePath().toString());
    } catch (IllegalCallerException e) {
      // JEP 472 made System.load a restricted method in JDK 24. Robolectric is on the classpath,
      // so it is in the unnamed module and needs native access granted by the launcher; there is
      // no way for the library to grant it to itself.
      throw new IllegalStateException(
          "Robolectric could not load its native runtime because the JVM denied native access to"
              + " code on the classpath. Add --enable-native-access=ALL-UNNAMED to the JVM"
              + " arguments of the test task, for example in Gradle:\n"
              + "  tasks.withType(Test).configureEach {\n"
              + "    jvmArgs '--enable-native-access=ALL-UNNAMED'\n"
              + "  }",
          e);
    }
  }

  private Path prepareLibrary(URL resource, String name, TempDirectory tempDirectory)
      throws IOException {
    return prepareLibrary(resource, name, tempDirectory, null);
  }

  @VisibleForTesting
  Path prepareLibrary(URL resource, String name, TempDirectory tempDirectory, Path cacheRoot)
      throws IOException {
    try {
      Path cached = cachedLibrary(resource, name, cacheRoot);
      if (cached != null) {
        // Native libraries belong to one ClassLoader, even after that loader is closed.
        if (NativeRuntimeLibraryClaims.claim(cached)) {
          return cached;
        }
        Path copy = tempDirectory.getBasePath().resolve(name);
        // Path-to-path copying can use filesystem cloning while preserving distinct file
        // identity.
        copy(cached, copy, COPY_ATTRIBUTES, REPLACE_EXISTING);
        return copy;
      }
    } catch (IOException | RuntimeException e) {
      Logger.info("Unable to use the cached native library, extracting it instead: " + e);
    }
    Path library = tempDirectory.getBasePath().resolve(name);
    copyLibraryResource(resource, library);
    return library;
  }

  /**
   * Returns the native library from the shared cache, extracting it there first if it is missing or
   * its size does not match the archive entry, or {@code null} if it is not supplied by an archive.
   *
   * <p>Temporary-file cleaners delete files one at a time, so the library is checked itself rather
   * than trusting a marker. It is never rewritten in place, since another JVM may have it loaded: a
   * replacement is extracted beside it and atomically moved over it, leaving any loaded copy
   * intact.
   */
  private static Path cachedLibrary(URL resource, String name, Path cacheRoot) throws IOException {
    Path directory =
        assetCacheDirectory("library-" + osName() + "-" + arch() + "-" + name, resource, cacheRoot);
    if (directory == null) {
      return null;
    }
    long size = entrySize(resource);
    Path library = directory.resolve(name);
    if (hasSize(library, size)) {
      return library;
    }
    java.nio.file.Files.createDirectories(directory);
    Path lockFile = directory.resolveSibling(directory.getFileName() + ".lock");
    try (RandomAccessFile lockHandle = new RandomAccessFile(lockFile.toFile(), "rw");
        FileChannel channel = lockHandle.getChannel();
        FileLock lock = channel.lock()) {
      // Another process may have extracted it while this one waited for the lock.
      if (hasSize(library, size)) {
        return library;
      }
      Path extracted = java.nio.file.Files.createTempFile(directory, name, ".tmp");
      try {
        copyLibraryResource(resource, extracted);
        if (!hasSize(extracted, size)) {
          throw new IOException("Extracted " + name + " does not match its archive entry");
        }
        java.nio.file.Files.move(extracted, library, ATOMIC_MOVE);
      } finally {
        java.nio.file.Files.deleteIfExists(extracted);
      }
      Logger.info("Copied native library to %s", library);
      return library;
    }
  }

  private static long entrySize(URL resource) throws IOException {
    URLConnection connection = resource.openConnection();
    if (!(connection instanceof JarURLConnection)) {
      throw new IOException(resource + " is not an archive entry");
    }
    JarURLConnection jarConnection = (JarURLConnection) connection;
    // Rebuilt archives must not be read through a stale JarURLConnection cache.
    jarConnection.setUseCaches(false);
    try (JarFile jar = jarConnection.getJarFile()) {
      long size = jarConnection.getJarEntry().getSize();
      if (size < 0) {
        throw new IOException("Unknown size for " + resource);
      }
      return size;
    }
  }

  private static boolean hasSize(Path file, long size) throws IOException {
    return java.nio.file.Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
        && java.nio.file.Files.size(file) == size;
  }

  private static void copyLibraryResource(URL source, Path destination) throws IOException {
    URLConnection connection = source.openConnection();
    // Rebuilt archives must not be read through a stale JarURLConnection cache.
    connection.setUseCaches(false);
    try (InputStream input = connection.getInputStream();
        var output = Files.asByteSink(destination.toFile()).openStream()) {
      ByteStreams.copy(input, output);
    }
    if (renamesRuntime()) {
      // Keeps the AOSP soname if the binary does not have the expected layout.
      ElfSoname.rename(destination, ElfSoname.uniquePrefix(VERSION.SDK_INT));
    }
  }

  /**
   * The V+ runtime is AOSP's host libandroid_runtime, the same library layoutlib ships, and both
   * are named libandroid_runtime.so: glibc satisfies layoutlib_jni.so's DT_NEEDED with whichever
   * object of that soname or name is loaded first. Once this copy is loaded, Paparazzi in the same
   * JVM binds layoutlib to it and the JVM aborts while layoutlib registers its natives. On Linux,
   * each SDK's copy is extracted under a file name, soname and hwui self-lookup name of its own, so
   * it can neither satisfy another library's lookup nor, through hwui's
   * dlopen("libandroid_runtime.so") of itself, acquire that name. The rewrite happens as the
   * library is extracted, before it reaches the shared cache (which keys entries by this name), so
   * a cached copy is never modified in place.
   */
  private static boolean renamesRuntime() {
    return isAndroidVOrGreater() && OsUtil.isLinux();
  }

  private static String runtimeFileName() {
    return renamesRuntime()
        ? ElfSoname.libraryName(ElfSoname.uniquePrefix(VERSION.SDK_INT))
        : libraryName();
  }

  private static boolean isSupported() {
    return (OsUtil.isMac()
            && (Objects.equals(arch(), "aarch64") || Objects.equals(arch(), "x86_64")))
        || (OsUtil.isLinux()
            && (Objects.equals(arch(), "aarch64") || Objects.equals(arch(), "x86_64")))
        || (OsUtil.isWindows() && Objects.equals(arch(), "x86_64"));
  }

  private static String nativeLibraryPath() {
    return String.format("native/%s/%s/%s", osName(), arch(), libraryName());
  }

  protected static String libraryName() {
    if (isAndroidVOrGreater()) {
      // For V and above, hwui's android_graphics_HardwareRenderer.cpp has shared library symbol
      // lookup logic that assumes that Windows library name is "libandroid_runtime.dll".
      return System.mapLibraryName(OsUtil.isWindows() ? "libandroid_runtime" : "android_runtime");
    } else {
      return System.mapLibraryName("robolectric-nativeruntime");
    }
  }

  private static String osName() {
    if (OsUtil.isLinux()) {
      return "linux";
    } else if (OsUtil.isMac()) {
      return "mac";
    } else if (OsUtil.isWindows()) {
      return "windows";
    }
    return "unknown";
  }

  private static String arch() {
    String arch = OS_ARCH.value().toLowerCase(Locale.US);
    if (arch.equals("x86_64") || arch.equals("amd64")) {
      return "x86_64";
    }
    return arch;
  }

  @VisibleForTesting
  static boolean isLoaded() {
    return loaded.get();
  }

  @VisibleForTesting
  Path getDirectory() {
    return extractDirectory == null ? null : extractDirectory.getBasePath();
  }

  /** The directory the hyphen data was made available in. */
  @VisibleForTesting
  Path getHyphenDataDirectory() {
    return hyphenDataDirectory;
  }

  @VisibleForTesting
  static void resetLoaded() {
    loaded.set(false);
  }

  protected void invokeDeferredStaticInitializers() {
    for (String className : DEFERRED_STATIC_INITIALIZERS) {
      ReflectionHelpers.callStaticMethod(
          Shadow.class.getClassLoader(), className, "__staticInitializer__");
    }
  }

  private static boolean isAndroidVOrGreater() {
    return VERSION.SDK_INT >= VANILLA_ICE_CREAM;
  }

  private Map<String, String> saveSystemProperties() {
    Map<String, String> originalProperties = new HashMap<>();
    for (String property : PROPERTIES_TO_RESTORE) {
      originalProperties.put(property, System.getProperty(property));
    }
    return originalProperties;
  }

  private void restoreSystemProperties(Map<String, String> originalProperties) {
    for (Map.Entry<String, String> entry : originalProperties.entrySet()) {
      if (entry.getValue() == null) {
        System.clearProperty(entry.getKey());
      } else {
        System.setProperty(entry.getKey(), entry.getValue());
      }
    }
  }

  /**
   * Makes libnativehelper look up the Java classes that it caches, such as {@link FileDescriptor}
   * and the NIO buffers. It does this on first use, but aborts the JVM if several threads get there
   * at once, for example when they decode images. Any native method that takes a {@link
   * FileDescriptor} triggers it, and this one has no side effects.
   */
  private static void initializeJniConstants() {
    if (isAndroidVOrGreater()) {
      reflector(BitmapFactoryReflector.class).nativeIsSeekable(FileDescriptor.in);
    } else {
      BitmapFactoryNatives.nativeIsSeekable(FileDescriptor.in);
    }
  }

  /**
   * Sets a system property in native code. This is required to communicate certain pieces of
   * configuration data to native code, such as the hyphenation data directory for Android V+.
   */
  protected static void setNativeSystemProperty(String key, String value) {
    String nativeSetMethodName =
        Shadow.directNativeMethodName("android.os.SystemProperties", "native_set");
    ReflectionHelpers.callStaticMethod(
        Shadow.class.getClassLoader(),
        "android.os.SystemProperties",
        nativeSetMethodName,
        ClassParameter.from(String.class, key),
        ClassParameter.from(String.class, value));
  }

  @ForType(BitmapFactory.class)
  interface BitmapFactoryReflector {
    @Static
    @Direct(format = DirectFormat.NATIVE)
    boolean nativeIsSeekable(FileDescriptor fd);
  }
}
