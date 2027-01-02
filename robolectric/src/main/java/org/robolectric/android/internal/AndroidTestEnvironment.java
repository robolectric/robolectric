package org.robolectric.android.internal;

import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.O;
import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.R;
import static android.os.Build.VERSION_CODES.S;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static org.robolectric.shadow.api.Shadow.newInstanceOf;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.annotation.SuppressLint;
import android.app.ActivityThread;
import android.app.AppCompatCallbacks;
import android.app.Application;
import android.app.Instrumentation;
import android.app.LoadedApk;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.Context;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageParser;
import android.content.pm.PackageParser.Package;
import android.content.pm.ProviderInfo;
import android.content.res.Resources;
import android.content.type.DefaultMimeMapFactory;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Build.VERSION_CODES;
import android.os.Bundle;
import android.os.Handler;
import android.os.LocaleList;
import android.os.Looper;
import android.os.Process;
import android.provider.FontsContract;
import android.provider.MediaStore;
import android.security.keystore2.AndroidKeyStoreProvider;
import android.util.DisplayMetrics;
import androidx.test.platform.app.InstrumentationRegistry;
import com.android.internal.os.ApplicationSharedMemory;
import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Preconditions;
import com.google.common.base.Splitter;
import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import com.google.common.base.Throwables;
import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Uninterruptibles;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Provider;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nullable;
import javax.inject.Named;
import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSession;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.conscrypt.OkHostnameVerifier;
import org.conscrypt.OpenSSLProvider;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.Bootstrap;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.ResourcesMode;
import org.robolectric.annotation.SQLiteMode;
import org.robolectric.annotation.experimental.LazyApplication.LazyLoad;
import org.robolectric.config.ConfigurationRegistry;
import org.robolectric.fakes.FakeMediaProvider;
import org.robolectric.internal.ClassTracker;
import org.robolectric.internal.ShadowProvider;
import org.robolectric.internal.TestEnvironment;
import org.robolectric.manifest.AndroidManifest;
import org.robolectric.manifest.BroadcastReceiverData;
import org.robolectric.nativeruntime.DefaultNativeRuntimeLoader;
import org.robolectric.pluginapi.Sdk;
import org.robolectric.pluginapi.TestEnvironmentLifecyclePlugin;
import org.robolectric.pluginapi.config.ConfigurationStrategy.Configuration;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ClassNameResolver;
import org.robolectric.shadows.ShadowActivityThread;
import org.robolectric.shadows.ShadowActivityThread.ActivityThreadReflector;
import org.robolectric.shadows.ShadowActivityThread.AppBindDataReflector;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowContextImpl.ContextImplReflector;
import org.robolectric.shadows.ShadowInstrumentation;
import org.robolectric.shadows.ShadowInstrumentation.InstrumentationReflector;
import org.robolectric.shadows.ShadowLegacyLooper;
import org.robolectric.shadows.ShadowLoadedApk.LoadedApkReflector;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowPackageParser;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.shadows.ShadowView;
import org.robolectric.util.Logger;
import org.robolectric.util.PerfStatsCollector;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.Scheduler;
import org.robolectric.util.TempDirectory;
import org.robolectric.util.Util;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.Constructor;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.Static;

@SuppressLint("NewApi")
public class AndroidTestEnvironment implements TestEnvironment {

  /**
   * Constructing Bouncy Castle's provider registers its two thousand or so services, which takes
   * around 80 ms in a fresh JVM. It is started on a background thread as soon as this class is
   * initialized, so that it overlaps the rest of the sandbox's setup, such as loading the native
   * runtime and Conscrypt, rather than adding to it. {@link #bouncyCastleProvider()} returns it
   * once it is done.
   */
  private static final FutureTask<BouncyCastleProvider> BOUNCY_CASTLE_PROVIDER =
      startBouncyCastleProvider();

  /** Cluster package directories for apps with splits, keyed by their base and split APKs. */
  private static final Map<List<Path>, Path> clusterPackageDirs = new HashMap<>();

  // Cache the Conscrypt provider to avoid creating it multiple times across tests. It is
  // initialized lazily as some platforms may not support it.
  private static final AtomicReference<OpenSSLProvider> cachedConscryptProvider =
      new AtomicReference<>();

  private final Sdk compileSdk;

  private final int apiLevel;

  private boolean loggingInitialized = false;
  private FakeMediaProvider fakeMediaProvider;
  private final Path sdkJarPath;
  private final ShadowProvider[] shadowProviders;
  private final TestEnvironmentLifecyclePlugin[] testEnvironmentLifecyclePlugins;
  private final Locale initialLocale = Locale.getDefault();
  private boolean installContentProviders;
  private boolean installedUncaughtExceptionHandler;
  @Nullable private Thread.UncaughtExceptionHandler previousUncaughtExceptionHandler;

  public AndroidTestEnvironment(
      @Named("runtimeSdk") Sdk runtimeSdk,
      @Named("compileSdk") Sdk compileSdk,
      ShadowProvider[] shadowProviders,
      TestEnvironmentLifecyclePlugin[] lifecyclePlugins) {
    this.compileSdk = compileSdk;

    apiLevel = runtimeSdk.getApiLevel();
    sdkJarPath = runtimeSdk.getJarPath();
    this.shadowProviders = shadowProviders;
    this.testEnvironmentLifecyclePlugins = lifecyclePlugins;

    reflector(RuntimeEnvironmentReflector.class).setApiLevel(apiLevel);
  }

  /**
   * Sets whether {@link #setUpApplicationState} creates the content providers declared in the
   * manifest before Application.onCreate, as Android does. Only the simulator turns this on, since
   * it starts one application per process. Tests start a new application for every test, and the
   * providers of widely used libraries, such as androidx.startup's InitializationProvider, keep the
   * first application in process-wide singletons and skip initialization after that.
   */
  public void setInstallContentProviders(boolean installContentProviders) {
    this.installContentProviders = installContentProviders;
  }

  @Override
  public void setUpApplicationState(
      String tmpDirName, Configuration configuration, AndroidManifest appManifest) {
    Preconditions.checkArgument(tmpDirName != null && !tmpDirName.isEmpty());
    Config config = configuration.get(Config.class);

    ConfigurationRegistry.instance = new ConfigurationRegistry(configuration.map());
    if (ShadowLooper.looperMode() == LooperMode.Mode.RUNNING && apiLevel < UPSIDE_DOWN_CAKE) {
      throw new UnsupportedOperationException(
          "RUNNING mode is not supported on API < UPSIDE_DOWN_CAKE");
    }

    for (TestEnvironmentLifecyclePlugin e : testEnvironmentLifecyclePlugins) {
      e.onSetupApplicationState();
    }

    clearEnvironment();
    // Off by default, since many tests rely on uncaught exceptions reaching their handler as is.
    // The simulator turns it on.
    if (Boolean.getBoolean("robolectric.installDefaultUncaughtExceptionHandler")) {
      installUncaughtExceptionHandler();
    }

    // Starting in Android V and above, the native runtime does not support begin lazy-loaded, it
    // must be loaded upfront.
    if (shouldLoadNativeRuntime() && RuntimeEnvironment.getApiLevel() >= VANILLA_ICE_CREAM) {
      DefaultNativeRuntimeLoader.injectAndLoad();
    }

    RuntimeEnvironment.setTempDirectory(new TempDirectory(tmpDirName));
    if (ShadowLooper.looperMode() == LooperMode.Mode.LEGACY) {
      RuntimeEnvironment.setMasterScheduler(new Scheduler());
      RuntimeEnvironment.setMainThread(Thread.currentThread());
      ShadowLegacyLooper.internalInitializeBackgroundThreadScheduler();
    }

    if (!loggingInitialized) {
      ShadowLog.setupLogging();
      loggingInitialized = true;
    }

    ConscryptMode.Mode conscryptMode = configuration.get(ConscryptMode.Mode.class);
    // Setting robolectric.installSecurityProviders to false leaves the JCA providers exactly as
    // they are, for environments that install and order their own.
    if (Boolean.parseBoolean(System.getProperty("robolectric.installSecurityProviders", "true"))) {
      installSecurityProviders(conscryptMode);
    }

    android.content.res.Configuration androidConfiguration =
        new android.content.res.Configuration();
    DisplayMetrics displayMetrics = new DisplayMetrics();

    Bootstrap.applyQualifiers(config.qualifiers(), apiLevel, androidConfiguration, displayMetrics);

    androidConfiguration.fontScale = config.fontScale();

    if (ShadowView.useRealGraphics()) {
      Bitmap.setDefaultDensity(displayMetrics.densityDpi);
    }
    // LocaleList.setDefault will internally call java.util.Locale.setDefault()
    LocaleList.setDefault(androidConfiguration.getLocales());

    if (ShadowLooper.looperMode() == LooperMode.Mode.LEGACY) {
      if (Looper.myLooper() == null) {
        Looper.prepareMainLooper();
      }
      ShadowLooper.getShadowMainLooper().resetScheduler();
    } else {
      ShadowPausedLooper.resetLoopers();
      RuntimeEnvironment.setMasterScheduler(new LooperDelegatingScheduler(Looper.getMainLooper()));
    }

    preloadClasses(apiLevel);

    // ApplicationSharedMemory is required by some classes in Baklava and above.
    // In real Android, this is set in ActivityThread#bindApplication
    if (apiLevel >= BAKLAVA) {
      ApplicationSharedMemory.setInstance(ApplicationSharedMemory.create());
    }

    RuntimeEnvironment.setAndroidFrameworkJarPath(sdkJarPath);
    Bootstrap.setDisplayConfiguration(androidConfiguration, displayMetrics);

    // mime resources only available on S and above
    if (RuntimeEnvironment.getApiLevel() >= S) {
      libcore.content.type.MimeMap.setDefaultSupplier(DefaultMimeMapFactory::create);
    }

    Instrumentation instrumentation = createInstrumentation();
    InstrumentationRegistry.registerInstance(instrumentation, new Bundle());
    Supplier<Application> applicationSupplier = createApplicationSupplier(appManifest, config);
    RuntimeEnvironment.setApplicationSupplier(applicationSupplier);

    if (configuration.get(LazyLoad.class) == LazyLoad.ON) {
      RuntimeEnvironment.setConfiguredApplicationClass(
          getApplicationClass(appManifest, config, new ApplicationInfo()));
    } else {
      // force eager load of the application
      RuntimeEnvironment.getApplication();
    }
  }

  /**
   * Lets Bouncy Castle read version 1 BKS key stores, which Android's platform provider reads and
   * apps still ship as trust stores, but desktop Bouncy Castle rejects unless this is set.
   */
  @VisibleForTesting static final String BKS_ENABLE_V1 = "org.bouncycastle.bks.enable_v1";

  private static FutureTask<BouncyCastleProvider> startBouncyCastleProvider() {
    if (System.getProperty(BKS_ENABLE_V1) == null) {
      System.setProperty(BKS_ENABLE_V1, "true");
    }
    FutureTask<BouncyCastleProvider> task = new FutureTask<>(BouncyCastleProvider::new);
    if (Boolean.parseBoolean(System.getProperty("robolectric.installSecurityProviders", "true"))) {
      Thread thread = new Thread(task, "Robolectric BouncyCastleProvider initializer");
      thread.setDaemon(true);
      thread.start();
    }
    return task;
  }

  /** Returns the Bouncy Castle provider, waiting for its construction to finish if need be. */
  private static BouncyCastleProvider bouncyCastleProvider() {
    // Constructs it on this thread if the background thread has not started on it yet, and does
    // nothing otherwise.
    BOUNCY_CASTLE_PROVIDER.run();
    try {
      return Uninterruptibles.getUninterruptibly(BOUNCY_CASTLE_PROVIDER);
    } catch (ExecutionException e) {
      Throwables.throwIfUnchecked(e.getCause());
      throw new IllegalStateException("Unable to create the Bouncy Castle provider", e.getCause());
    }
  }

  /**
   * Removes every installed Conscrypt provider. Conscrypt registers itself under a name that
   * depends on its build: "Conscrypt" for the OpenJDK build and "AndroidOpenSSL" for the Android
   * one, so match on the provider class rather than the name.
   */
  private static void removeConscryptProviders() {
    for (Provider provider : Security.getProviders()) {
      if (provider.getClass().getName().equals(OpenSSLProvider.class.getName())) {
        Security.removeProvider(provider.getName());
      }
    }
  }

  /**
   * Installs the JCA providers Android has, in Android's order: Conscrypt first, unless {@link
   * ConscryptMode} is off, then Bouncy Castle, then the AndroidKeyStore providers on S and above.
   */
  private void installSecurityProviders(ConscryptMode.Mode conscryptMode) {
    removeConscryptProviders();
    Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME);
    if (conscryptMode != ConscryptMode.Mode.OFF) {
      OpenSSLProvider conscryptProvider = cachedConscryptProvider.get();
      if (conscryptProvider == null) {
        conscryptProvider = createConscryptProvider();
        cachedConscryptProvider.set(conscryptProvider);
      }
      Security.insertProviderAt(conscryptProvider, 1);
      // Like Android, use Bouncy Castle for what Conscrypt does not implement, not the JDK's
      // providers, which can behave differently, e.g. SunJCE only allows 8-byte PBE salts.
      Security.insertProviderAt(bouncyCastleProvider(), 2);
      // The JDK's default hostname verifier rejects every host, whereas Android's default is
      // OkHostnameVerifier, which checks the host name against the server certificate's subject
      // alternative names. Conscrypt ships the same verifier, but behind its own interface that
      // takes the peer certificates as an argument, so adapt it to javax.net.ssl.HostnameVerifier
      // by reading them from the session. A session that has no verified peer certificates fails.
      HttpsURLConnection.setDefaultHostnameVerifier(
          new HostnameVerifier() {
            private final OkHostnameVerifier conscryptVerifier = OkHostnameVerifier.INSTANCE;

            @Override
            public boolean verify(String hostname, SSLSession session) {
              try {
                Certificate[] certificates = session.getPeerCertificates();
                X509Certificate[] x509Certificates =
                    Arrays.copyOf(certificates, certificates.length, X509Certificate[].class);
                return conscryptVerifier.verify(x509Certificates, hostname, session);
              } catch (SSLException e) {
                return false;
              }
            }
          });
    } else {
      Security.addProvider(bouncyCastleProvider());
    }

    // Like Android, install the AndroidKeyStore provider, which Robolectric backs with a software
    // keystore2 daemon. Setting robolectric.enableAndroidKeyStore to false leaves the providers as
    // they are, neither installing nor removing any.
    if (Boolean.parseBoolean(System.getProperty("robolectric.enableAndroidKeyStore", "true"))) {
      Security.removeProvider("AndroidKeyStore");
      Security.removeProvider("AndroidKeyStoreBCWorkaround");
      if (apiLevel >= S) {
        AndroidKeyStoreProvider.install();
        Security.getProvider("AndroidKeyStore")
            .put("KeyStore.AndroidKeyStore", AndroidKeyStoreSpiOnJvm.class.getName());
      }
    }
  }

  // Remove XDH KeyPairGenerator from Conscrypt to prevent handshake failures
  // in the JVM's TLS stack (https://github.com/robolectric/robolectric/issues/11345).
  // Let XDH key generation fall back to the JDK, which interoperates fine with Conscrypt.
  // TODO(hoisie): Remove when https://github.com/google/conscrypt/issues/1299 is fixed.
  private static OpenSSLProvider createConscryptProvider() {
    OpenSSLProvider provider = new OpenSSLProvider();
    provider.remove("KeyPairGenerator.XDH");
    return provider;
  }

  // If certain Android classes are required to be loaded in a particular order, do so here.
  // Android's Zygote has a class preloading mechanism, and there have been obscure crashes caused
  // by Android bugs requiring a specific initialization order.
  private void preloadClasses(int apiLevel) {
    if (apiLevel >= Q) {
      // Preload URI to avoid a static initializer cycle that can be caused by using Uri.Builder
      // before Uri.EMPTY.
      try {
        Class.forName("android.net.Uri", true, this.getClass().getClassLoader());
      } catch (ClassNotFoundException e) {
        throw new RuntimeException(e);
      }
    }
  }

  // TODO Move synchronization logic into its own class for better readability
  private Supplier<Application> createApplicationSupplier(
      AndroidManifest appManifest, Config config) {
    final ActivityThread activityThread = (ActivityThread) RuntimeEnvironment.getActivityThread();
    final ActivityThreadReflector activityThreadReflector =
        reflector(ActivityThreadReflector.class, activityThread);
    final ShadowActivityThread shadowActivityThread = Shadow.extract(activityThread);
    // A lazily created application is created after setup returns, so use the setting from now.
    final boolean installContentProviders = this.installContentProviders;

    return Suppliers.memoize(() ->
        PerfStatsCollector.getInstance()
            .measure(
                "installAndCreateApplication",
                () ->
                    installAndCreateApplication(
                        appManifest,
                        config,
                        shadowActivityThread,
                        activityThreadReflector,
                        activityThread.getInstrumentation(),
                        installContentProviders)));
  }

  private Application installAndCreateApplication(
      AndroidManifest appManifest,
      Config config,
      ShadowActivityThread shadowActivityThread,
      ActivityThreadReflector activityThreadReflector,
      Instrumentation androidInstrumentation,
      boolean installContentProviders) {
    ActivityThread activityThread = (ActivityThread) RuntimeEnvironment.getActivityThread();

    // Starting in Android V and above, the native runtime does not support begin lazy-loaded, it
    // must be loaded upfront.
    if (shouldLoadNativeRuntime() && RuntimeEnvironment.getApiLevel() >= VANILLA_ICE_CREAM) {
      DefaultNativeRuntimeLoader.injectAndLoad();
    }

    // Bootstrap.getConfiguration gets any potential updates to configuration via
    // RuntimeEnvironment.setQualifiers.
    android.content.res.Configuration androidConfiguration = Bootstrap.getConfiguration();
    shadowActivityThread.setCompatConfiguration(androidConfiguration);

    activityThread.applyConfigurationToResources(androidConfiguration);

    Context systemContextImpl =
        reflector(ContextImplReflector.class).createSystemContext(activityThread);
    RuntimeEnvironment.systemContext = systemContextImpl;

    Application dummyInitialApplication = new Application();
    activityThreadReflector.setInitialApplication(dummyInitialApplication);
    ShadowApplication shadowInitialApplication = Shadow.extract(dummyInitialApplication);
    shadowInitialApplication.callAttach(systemContextImpl);

    Package parsedPackage = loadAppPackage(appManifest);

    ApplicationInfo applicationInfo = parsedPackage.applicationInfo;
    applicationInfo.uid = Process.myUid();
    Class<? extends Application> applicationClass =
        getApplicationClass(appManifest, config, applicationInfo);
    applicationInfo.className = applicationClass.getName();

    ComponentName actualComponentName =
        new ComponentName(
            applicationInfo.packageName, androidInstrumentation.getClass().getSimpleName());
    reflector(InstrumentationReflector.class, androidInstrumentation)
        .setComponent(actualComponentName);

    // unclear why, but prior to P the processName wasn't set
    if (apiLevel < P && applicationInfo.processName == null) {
      applicationInfo.processName = parsedPackage.packageName;
    }

    setUpPackageStorage(applicationInfo, parsedPackage);

    // Bit of a hack... Context.createPackageContext() is called before the application is created.
    // It calls through
    // to ActivityThread for the package which in turn calls the PackageManagerService directly.
    // This works for now
    // but it might be nicer to have ShadowPackageManager implementation move into the service as
    // there is also lots of
    // code in there that can be reusable, e.g: the XxxxIntentResolver code.
    ShadowActivityThread.setApplicationInfo(applicationInfo);

    RuntimeEnvironment.setConfiguredApplicationClass(applicationClass);

    final Class<?> appBindDataClass;
    try {
      appBindDataClass = Class.forName("android.app.ActivityThread$AppBindData");
    } catch (ClassNotFoundException e) {
      throw new RuntimeException(e);
    }
    final Object appBindData = ReflectionHelpers.callConstructor(appBindDataClass);
    final AppBindDataReflector appBindDataReflector =
        reflector(AppBindDataReflector.class, appBindData);
    appBindDataReflector.setProcessName(parsedPackage.packageName);
    appBindDataReflector.setAppInfo(applicationInfo);
    activityThreadReflector.setBoundApplication(appBindData);

    final LoadedApk loadedApk =
        activityThread.getPackageInfo(applicationInfo, null, Context.CONTEXT_INCLUDE_CODE);
    final LoadedApkReflector loadedApkReflector = reflector(LoadedApkReflector.class, loadedApk);

    Context contextImpl =
        reflector(ContextImplReflector.class).createAppContext(activityThread, loadedApk);
    ShadowPackageManager shadowPackageManager = Shadow.extract(contextImpl.getPackageManager());
    shadowPackageManager.addPackageInternal(parsedPackage);

    // If we're SDK 28+ and have an AppComponentFactory, call through it if possible
    Application application;
    if (loadedApk != null && apiLevel >= P && loadedApk.getAppFactory() != null) {
      try {
        application =
            loadedApk
                .getAppFactory()
                .instantiateApplication(loadedApk.getClassLoader(), applicationClass.getName());
      } catch (ReflectiveOperationException e) {
        throw new RuntimeException(e);
      }
    } else {
      application = ReflectionHelpers.callConstructor(applicationClass);
    }

    RuntimeEnvironment.application = application;

    activityThreadReflector.setInitialApplication(application);
    ShadowApplication shadowApplication = Shadow.extract(application);
    shadowApplication.callAttach(contextImpl);
    reflector(ContextImplReflector.class, contextImpl).setOuterContext(application);
    if (apiLevel >= VERSION_CODES.O) {
      reflector(ContextImplReflector.class, contextImpl)
          .setClassLoader(this.getClass().getClassLoader());
    }

    Resources appResources = application.getResources();
    loadedApkReflector.setResources(appResources);
    loadedApkReflector.setApplication(application);
    if (RuntimeEnvironment.getApiLevel() >= VERSION_CODES.O) {
      // Preload fonts resources
      FontsContract.setApplicationContextForResources(application);
    }

    appResources.updateConfiguration(androidConfiguration, Bootstrap.getDisplayMetrics());

    // Circumvent the 'No Compatibility callbacks set!' log. See #8509
    if (apiLevel >= VANILLA_ICE_CREAM) {
      // Adds loggableChanges parameter.
      reflector(AppCompatCallbacksReflector.class).install(new long[0], new long[0]);
    } else if (apiLevel >= R) {
      // Invoke the previous version.
      reflector(AppCompatCallbacksReflector.class).install(new long[0]);
    }

    if (RuntimeEnvironment.getApiLevel() >= Q
        && Boolean.parseBoolean(
            System.getProperty("robolectric.installFakeMediaProvider", "true"))) {
      ProviderInfo providerInfo = new ProviderInfo();
      providerInfo.authority = MediaStore.AUTHORITY;
      providerInfo.exported = true;
      this.fakeMediaProvider =
          Robolectric.buildContentProvider(FakeMediaProvider.class).create(providerInfo).get();
    }

    if (installContentProviders) {
      PerfStatsCollector.getInstance()
          .measure(
              "install content providers",
              () -> installContentProviders(application, parsedPackage, loadedApk));
    }

    PerfStatsCollector.getInstance()
        .measure(
            "application onCreate()",
            () -> androidInstrumentation.callApplicationOnCreate(application));

    // Register manifest broadcast receivers after Application.onCreate() so receiver constructors
    // can safely access state initialized during onCreate().
    registerBroadcastReceivers(application, appManifest, loadedApk);

    return application;
  }

  private Package loadAppPackage(AndroidManifest appManifest) {
    return PerfStatsCollector.getInstance()
        .measure("parse package", () -> loadAppPackage_measured(appManifest));
  }

  private Package loadAppPackage_measured(AndroidManifest appManifest) {

    Package parsedPackage;

    // lazy load the compile sdk jar path. It should only be needed when the deprecated
    // AttributeSetBuilder is used
    RuntimeEnvironment.setCompileTimeSystemResources(compileSdk::getJarPath);

    Path packageFile = appManifest.getApkFile();
    if (packageFile != null && !appManifest.getSplitApkFiles().isEmpty()) {
      parsedPackage =
          ShadowPackageParser.callParsePackage(
              getClusterPackageDir(packageFile, appManifest.getSplitApkFiles()));
    } else if (packageFile != null) {
      parsedPackage = ShadowPackageParser.callParsePackage(packageFile);
    } else {
      parsedPackage = new Package("org.robolectric.default");
    }
    // An AndroidManifest made from an APK alone, as the simulator makes one, has no manifest file
    // to read these from, and would replace what PackageParser read from the APK with defaults.
    // Without an APK, the manifest's values are all there is.
    if (parsedPackage != null
        && parsedPackage.applicationInfo != null
        && (packageFile == null || appManifest.getAndroidManifestFile() != null)) {
      parsedPackage.applicationInfo.targetSdkVersion = appManifest.getTargetSdkVersion();
      if (RuntimeEnvironment.getApiLevel() >= P) {
        parsedPackage.applicationInfo.appComponentFactory = appManifest.getAppComponentFactory();
      }
    }
    return parsedPackage;
  }

  /**
   * Returns a directory laid out like an installed package with splits, which is what the framework
   * parses to load a base APK together with its splits.
   */
  private static synchronized Path getClusterPackageDir(Path baseApk, List<Path> splitApks) {
    List<Path> apks = new ArrayList<>();
    apks.add(baseApk);
    apks.addAll(splitApks);
    return clusterPackageDirs.computeIfAbsent(
        apks,
        unused -> {
          try {
            Path dir = Files.createTempDirectory("robolectric-app-");
            dir.toFile().deleteOnExit();
            List<Path> targets = new ArrayList<>();
            targets.add(dir.resolve("base.apk"));
            for (int i = 0; i < splitApks.size(); i++) {
              targets.add(dir.resolve("split_" + i + ".apk"));
            }
            for (int i = 0; i < apks.size(); i++) {
              Files.copy(apks.get(i), targets.get(i));
              targets.get(i).toFile().deleteOnExit();
            }
            return dir;
          } catch (IOException e) {
            throw new UncheckedIOException(e);
          }
        });
  }

  @VisibleForTesting
  static Class<? extends Application> getApplicationClass(
      AndroidManifest appManifest, Config config, ApplicationInfo applicationInfo) {
    Class<? extends Application> applicationClass = null;
    if (config != null && !Config.Builder.isDefaultApplication(config.application())) {
      if (config.application().getCanonicalName() != null) {
        try {
          applicationClass = ClassNameResolver.resolve(null, config.application().getName());
        } catch (ClassNotFoundException e) {
          throw new RuntimeException(e);
        }
      }
    } else if (appManifest != null && appManifest.getApplicationName() != null) {
      try {
        applicationClass =
            ClassNameResolver.resolve(
                appManifest.getPackageName(),
                getTestApplicationName(appManifest.getApplicationName()));
      } catch (ClassNotFoundException e) {
        // no problem
      }

      if (applicationClass == null) {
        try {
          applicationClass =
              ClassNameResolver.resolve(
                  appManifest.getPackageName(), appManifest.getApplicationName());
        } catch (ClassNotFoundException e) {
          throw new RuntimeException(e);
        }
      }
    } else {
      if (applicationInfo.className != null) {
        try {
          applicationClass =
              (Class<? extends Application>)
                  Class.forName(getTestApplicationName(applicationInfo.className));
        } catch (ClassNotFoundException e) {
          // no problem
        }

        if (applicationClass == null) {
          try {
            applicationClass =
                (Class<? extends Application>) Class.forName(applicationInfo.className);
          } catch (ClassNotFoundException e) {
            throw new RuntimeException(e);
          }
        }
      } else {
        applicationClass = Application.class;
      }
    }

    return applicationClass;
  }

  @VisibleForTesting
  static String getTestApplicationName(String applicationName) {
    int lastDot = applicationName.lastIndexOf('.');
    if (lastDot > -1) {
      return applicationName.substring(0, lastDot)
          + ".Test"
          + applicationName.substring(lastDot + 1);
    } else {
      return "Test" + applicationName;
    }
  }

  protected Instrumentation pickInstrumentation() {
    return new RoboMonitoringInstrumentation();
  }

  private Instrumentation createInstrumentation() {
    Instrumentation androidInstrumentation = pickInstrumentation();
    androidInstrumentation.runOnMainSync(() -> {
      ActivityThread activityThread = reflector(ActivityThreadReflector.class).newInstance();
      reflector(ActivityThreadReflector.class)
          .setMainThreadHandler(new Handler(Looper.getMainLooper()));
      reflector(ActivityThreadReflector.class, activityThread)
          .setInstrumentation(androidInstrumentation);
      RuntimeEnvironment.setActivityThread(activityThread);

      Application dummyInitialApplication = new Application();
      final ComponentName dummyInitialComponent =
          new ComponentName("", androidInstrumentation.getClass().getSimpleName());
      reflector(InstrumentationReflector.class, androidInstrumentation)
          .init(
              activityThread,
              dummyInitialApplication,
              dummyInitialApplication,
              dummyInitialComponent,
              null,
              null);
    });

    androidInstrumentation.onCreate(new Bundle());
    return androidInstrumentation;
  }

  private static RuntimeException combineThreadErrors(List<RuntimeException> errors) {
    RuntimeException first = errors.get(0);
    for (int i = 1; i < errors.size(); i++) {
      first.addSuppressed(errors.get(i));
    }
    return first;
  }

  @Override
  public void tearDownApplication() {
    if (RuntimeEnvironment.application != null) {
      ShadowInstrumentation.runOnMainSyncNoIdle(RuntimeEnvironment.getApplication()::onTerminate);
      ShadowInstrumentation.getInstrumentation().finish(1, new Bundle());
    }
    ImmutableList<RuntimeException> errors = ShadowView.getAndClear();
    if (!errors.isEmpty()) {
      throw combineThreadErrors(errors);
    }
  }

  /**
   * Clear the global variables set and used by AndroidTestEnvironment TODO Move synchronization
   * logic into its own class for better readability
   */
  private void clearEnvironment() {
    // Need to clear both the application supplier and the instrumentation here *before* clearing
    // RuntimeEnvironment.application. That way if RuntimeEnvironment.getApplication() or
    // ApplicationProvider.getApplicationContext() get called in between here and the end of this
    // method, we don't accidentally trigger application loading with stale references
    RuntimeEnvironment.setApplicationSupplier(null);
    InstrumentationRegistry.registerInstance(null, new Bundle());
    RuntimeEnvironment.setActivityThread(null);
    RuntimeEnvironment.application = null;
    RuntimeEnvironment.systemContext = null;
  }

  @Override
  public void checkStateAfterTestFailure(Throwable t) throws Throwable {
    ImmutableList<RuntimeException> errors = ShadowView.getAndClear();
    if (!errors.isEmpty()) {
      for (RuntimeException error : errors) {
        t.addSuppressed(error);
      }
    }
    if (hasUnexecutedRunnables()) {
      t.addSuppressed(new UnExecutedRunnablesException());
    }
  }

  private static final class UnExecutedRunnablesException extends Exception {

    UnExecutedRunnablesException() {
      super(
          "Main looper has queued unexecuted runnables. "
              + "This might be the cause of the test failure. "
              + "You might need a shadowOf(Looper.getMainLooper()).idle() call.");
    }

    @Override
    public synchronized Throwable fillInStackTrace() {
      setStackTrace(new StackTraceElement[0]);
      return this; // no stack trace, wouldn't be useful anyway
    }
  }

  private boolean hasUnexecutedRunnables() {
    ShadowLooper shadowLooper = Shadow.extract(Looper.getMainLooper());
    return !shadowLooper.isIdle();
  }

  /**
   * Installs a default uncaught exception handler like the one Android always has, so crash
   * reporters that wrap it in Application.onCreate work. It is removed again after the test, along
   * with any handler the app put in front of it.
   */
  private void installUncaughtExceptionHandler() {
    if (installedUncaughtExceptionHandler) {
      return;
    }
    previousUncaughtExceptionHandler = Thread.getDefaultUncaughtExceptionHandler();
    Thread.setDefaultUncaughtExceptionHandler(
        new AndroidUncaughtExceptionHandler(previousUncaughtExceptionHandler));
    installedUncaughtExceptionHandler = true;
  }

  private void restoreUncaughtExceptionHandler() {
    if (!installedUncaughtExceptionHandler) {
      return;
    }
    Thread.setDefaultUncaughtExceptionHandler(previousUncaughtExceptionHandler);
    previousUncaughtExceptionHandler = null;
    installedUncaughtExceptionHandler = false;
  }

  @Override
  public void resetState() {
    Locale.setDefault(initialLocale);
    restoreUncaughtExceptionHandler();
    if (fakeMediaProvider != null) {
      fakeMediaProvider.shutdown();
      fakeMediaProvider = null;
    }
    List<Throwable> exceptions = new ArrayList<>();
    for (ShadowProvider provider : shadowProviders) {
      try {
        provider.reset((ClassTracker) Instrumentation.class.getClassLoader());
      } catch (Throwable e) {
        exceptions.add(e);
      }
    }

    if (!exceptions.isEmpty()) {
      Throwable first = exceptions.remove(0);
      for (Throwable t : exceptions) {
        first.addSuppressed(t);
      }
      Util.sneakyThrow(first);
    }
  }

  // TODO(christianw): reconcile with ShadowPackageManager.setUpPackageStorage
  private void setUpPackageStorage(
      ApplicationInfo applicationInfo, PackageParser.Package parsedPackage) {
    // TempDirectory tempDirectory = RuntimeEnvironment.getTempDirectory();
    // packageInfo.setVolumeUuid(tempDirectory.createIfNotExists(packageInfo.packageName +
    // "-dataDir").toAbsolutePath().toString());

    applicationInfo.publicSourceDir = parsedPackage.baseCodePath;
    applicationInfo.sourceDir = parsedPackage.baseCodePath;
    if (parsedPackage.splitNames != null) {
      // PackageManagerService does this when it installs a package with splits.
      if (RuntimeEnvironment.getApiLevel() >= O) {
        applicationInfo.splitNames = parsedPackage.splitNames;
      }
      applicationInfo.splitSourceDirs = parsedPackage.splitCodePaths;
      applicationInfo.splitPublicSourceDirs = parsedPackage.splitCodePaths;
    }

    applicationInfo.dataDir = createTempDir(applicationInfo.packageName + "-dataDir");

    applicationInfo.credentialProtectedDataDir = createTempDir("userDataDir");
    applicationInfo.deviceProtectedDataDir = createTempDir("deviceDataDir");
  }

  private String createTempDir(String name) {
    return RuntimeEnvironment.getTempDirectory()
        .createIfNotExists(name)
        .toAbsolutePath()
        .toString();
  }

  /**
   * Creates the content providers declared in the manifest and registers them with the content
   * resolver, as ActivityThread.installContentProviders does after the application is attached and
   * before Application.onCreate. Providers that run in other processes are skipped.
   */
  private static void installContentProviders(
      Application application, Package parsedPackage, LoadedApk loadedApk) {
    String processName = application.getApplicationInfo().processName;
    List<ProviderInfo> providerInfos = new ArrayList<>();
    for (PackageParser.Provider provider : parsedPackage.providers) {
      ProviderInfo info = provider.info;
      if (info.enabled && (info.processName == null || info.processName.equals(processName))) {
        providerInfos.add(info);
      }
    }
    // The package manager returns providers by descending initOrder, keeping manifest order
    // otherwise.
    providerInfos.sort(Comparator.comparingInt((ProviderInfo info) -> info.initOrder).reversed());
    for (ProviderInfo info : providerInfos) {
      ContentProvider provider = newContentProvider(info.name, loadedApk);
      provider.attachInfo(application, info);
      for (String authority : Splitter.on(';').split(info.authority)) {
        ShadowContentResolver.registerProviderInternal(authority, provider);
      }
    }
  }

  private static ContentProvider newContentProvider(String className, LoadedApk loadedApk) {
    if (loadedApk == null
        || RuntimeEnvironment.getApiLevel() < P
        || loadedApk.getAppFactory() == null) {
      return (ContentProvider) newInstanceOf(className);
    }
    try {
      return loadedApk
          .getAppFactory()
          .instantiateProvider(Shadow.class.getClassLoader(), className);
    } catch (ReflectiveOperationException e) {
      throw new RuntimeException(e);
    }
  }

  private static BroadcastReceiver newBroadcastReceiverFromP(
      String receiverClassName, LoadedApk loadedApk) {
    ClassLoader classLoader = Shadow.class.getClassLoader();
    if (loadedApk == null || loadedApk.getAppFactory() == null) {
      return (BroadcastReceiver) newInstanceOf(receiverClassName);
    } else {
      try {
        return loadedApk.getAppFactory().instantiateReceiver(classLoader, receiverClassName, null);
      } catch (ReflectiveOperationException e) {
        Logger.warn(
            "Failed to initialize receiver %s with AppComponentFactory %s: %s",
            receiverClassName, loadedApk.getAppFactory(), e);
      }
    }
    return null;
  }

  private static boolean shouldLoadNativeRuntime() {
    GraphicsMode.Mode graphicsMode = ConfigurationRegistry.get(GraphicsMode.Mode.class);
    SQLiteMode.Mode sqliteMode = ConfigurationRegistry.get(SQLiteMode.Mode.class);
    ResourcesMode.Mode resourcesMode = ConfigurationRegistry.get(ResourcesMode.Mode.class);
    return graphicsMode == GraphicsMode.Mode.NATIVE
        || sqliteMode == SQLiteMode.Mode.NATIVE
        || resourcesMode == ResourcesMode.Mode.NATIVE;
  }

  // TODO move/replace this with packageManager
  @VisibleForTesting
  static void registerBroadcastReceivers(
      Application application, AndroidManifest androidManifest, LoadedApk loadedApk) {
    for (BroadcastReceiverData receiver : androidManifest.getBroadcastReceivers()) {
      IntentFilter filter = new IntentFilter();
      for (String action : receiver.getActions()) {
        filter.addAction(action);
      }
      String receiverClassName = receiver.getName();
      if (loadedApk != null && RuntimeEnvironment.getApiLevel() >= P) {
        if (RuntimeEnvironment.getApiLevel() >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
          // In Robolectric, we simulate server in the client part, and we need to inject
          // receiver exported flags based on the definition in the AndroidManifest.xml
          // to avoid receiver exported flags checking reporting error for system's
          // registration of static receivers in AndroidManifest.xml as Robolectric reuses
          // common APIs to simulate server's behavior and behave for client APIs.
          application.registerReceiver(
              newBroadcastReceiverFromP(receiverClassName, loadedApk),
              filter,
              receiver.isExported() ? Context.RECEIVER_EXPORTED : Context.RECEIVER_NOT_EXPORTED);
        } else {
          application.registerReceiver(
              newBroadcastReceiverFromP(receiverClassName, loadedApk), filter);
        }
      } else {
        application.registerReceiver((BroadcastReceiver) newInstanceOf(receiverClassName), filter);
      }
    }
  }

  @ForType(RuntimeEnvironment.class)
  interface RuntimeEnvironmentReflector {
    @Static
    @Accessor("apiLevel")
    void setApiLevel(int apiLevel);
  }

  @ForType(Application.class)
  interface ApplicationReflector {
    @Constructor
    Application newInstance();
  }

  @ForType(AppCompatCallbacks.class)
  interface AppCompatCallbacksReflector {
    @Static
    void install(long[] loggableChanges);

    @Static
    void install(long[] loggableChanges, long[] loggableChanges2);
  }
}
