package org.robolectric.android.internal;

import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.O;
import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.R;
import static android.os.Build.VERSION_CODES.S;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static com.google.common.truth.Truth.assertThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertThrows;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.annotation.ConscryptMode.Mode.OFF;
import static org.robolectric.annotation.ConscryptMode.Mode.ON;
import static org.robolectric.annotation.LooperMode.Mode.LEGACY;

import android.app.Activity;
import android.app.AppComponentFactory;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.LocaleList;
import android.os.Process;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import androidx.test.core.app.ApplicationProvider;
import com.google.common.collect.ImmutableList;
import com.google.common.truth.Correspondence;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Provider;
import java.security.Security;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nullable;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import org.bouncycastle.crypto.PBEParametersGenerator;
import org.bouncycastle.crypto.digests.SHA1Digest;
import org.bouncycastle.crypto.generators.PKCS12ParametersGenerator;
import org.bouncycastle.crypto.macs.HMac;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.BootstrapDeferringRobolectricTestRunner;
import org.robolectric.BootstrapDeferringRobolectricTestRunner.BootstrapWrapperI;
import org.robolectric.BootstrapDeferringRobolectricTestRunner.RoboInject;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.DeviceConfig;
import org.robolectric.android.DeviceConfig.ScreenSize;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.experimental.LazyApplication;
import org.robolectric.annotation.experimental.LazyApplication.LazyLoad;
import org.robolectric.internal.ClassTracker;
import org.robolectric.internal.ShadowProvider;
import org.robolectric.junit.rules.SetSystemPropertyRule;
import org.robolectric.manifest.AndroidManifest;
import org.robolectric.pluginapi.TestEnvironmentLifecyclePlugin;
import org.robolectric.plugins.HierarchicalConfigurationStrategy.ConfigurationImpl;
import org.robolectric.plugins.StubSdk;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowInstrumentation;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowLog.LogItem;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowProcess;
import org.robolectric.shadows.testing.TestContentProvider1;
import org.robolectric.util.ReflectionHelpers;

@RunWith(BootstrapDeferringRobolectricTestRunner.class)
@LooperMode(LEGACY)
@Config(maxSdk = BAKLAVA)
public class AndroidTestEnvironmentTest {

  @Rule public SetSystemPropertyRule setSystemPropertyRule = new SetSystemPropertyRule();
  @Rule public TemporaryFolder temporaryFolder = new TemporaryFolder();

  @RoboInject BootstrapWrapperI bootstrapWrapper;

  @Test
  public void setUpApplicationState_configuresGlobalScheduler() {
    bootstrapWrapper.callSetUpApplicationState();

    assertThat(RuntimeEnvironment.getMasterScheduler())
        .isSameInstanceAs(ShadowLooper.getShadowMainLooper().getScheduler());
    assertThat(RuntimeEnvironment.getMasterScheduler())
        .isSameInstanceAs(Robolectric.getForegroundThreadScheduler());
  }

  @Test
  public void
      setUpApplicationState_setsBackgroundScheduler_toBeSameAsForeground_whenAdvancedScheduling() {
    setSystemPropertyRule.set("robolectric.scheduling.global", "true");

    bootstrapWrapper.callSetUpApplicationState();
    final ShadowApplication shadowApplication =
        Shadow.extract(ApplicationProvider.getApplicationContext());
    assertThat(shadowApplication.getBackgroundThreadScheduler())
        .isSameInstanceAs(Robolectric.getForegroundThreadScheduler());
    assertThat(RuntimeEnvironment.getMasterScheduler())
        .isSameInstanceAs(RuntimeEnvironment.getMasterScheduler());
  }

  @Test
  public void setUpApplicationState_setsBackgroundScheduler_toBeDifferentToForeground_byDefault() {
    bootstrapWrapper.callSetUpApplicationState();
    final ShadowApplication shadowApplication =
        Shadow.extract(ApplicationProvider.getApplicationContext());
    assertThat(shadowApplication.getBackgroundThreadScheduler())
        .isNotSameInstanceAs(Robolectric.getForegroundThreadScheduler());
  }

  @Test
  public void setUpApplicationState_setsMainThread() {
    RuntimeEnvironment.setMainThread(new Thread());
    assertThat(RuntimeEnvironment.isMainThread()).isFalse();
    bootstrapWrapper.callSetUpApplicationState();
    assertThat(RuntimeEnvironment.isMainThread()).isTrue();
  }

  @Test
  public void setUpApplicationState_setsMainThread_onAnotherThread() throws InterruptedException {
    final AtomicBoolean res = new AtomicBoolean();
    Thread t =
        new Thread(() -> {
          bootstrapWrapper.callSetUpApplicationState();
          res.set(RuntimeEnvironment.isMainThread());
        });
    t.start();
    t.join();
    assertThat(res.get()).isTrue();
    assertThat(RuntimeEnvironment.isMainThread()).isFalse();
  }

  @Test
  public void bksVersion1KeyStore_canBeLoaded() throws Exception {
    bootstrapWrapper.callSetUpApplicationState();
    char[] password = "changeit".toCharArray();

    KeyStore keyStore = KeyStore.getInstance("BKS");
    keyStore.load(new ByteArrayInputStream(emptyBksVersion1KeyStore(password)), password);

    assertThat(keyStore.size()).isEqualTo(0);
  }

  /**
   * An empty BKS key store in the version 1 format, which Bouncy Castle no longer writes. It
   * differs from version 2 only in the length of the integrity check's key.
   */
  private static byte[] emptyBksVersion1KeyStore(char[] password) throws IOException {
    byte[] salt = new byte[20];
    int iterationCount = 1024;
    byte[] entries = {0}; // No entries, then the end marker.
    PKCS12ParametersGenerator generator = new PKCS12ParametersGenerator(new SHA1Digest());
    generator.init(PBEParametersGenerator.PKCS12PasswordToBytes(password), salt, iterationCount);
    HMac hMac = new HMac(new SHA1Digest());
    // Version 1 passes the key length in bytes where version 2 passes it in bits.
    hMac.init(generator.generateDerivedMacParameters(hMac.getMacSize()));
    hMac.update(entries, 0, entries.length);
    byte[] mac = new byte[hMac.getMacSize()];
    hMac.doFinal(mac, 0);

    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    DataOutputStream out = new DataOutputStream(bytes);
    out.writeInt(1);
    out.writeInt(salt.length);
    out.write(salt);
    out.writeInt(iterationCount);
    out.write(entries);
    out.write(mac);
    return bytes.toByteArray();
  }

  /**
   * Checks that crypto primitives that are available in an Android environment are also available
   * in Robolectric via {@link BouncyCastleProvider}.
   */
  @Test
  @ConscryptMode(ON)
  public void testWhenConscryptModeOn_ConscryptInstalled()
      throws CertificateException, NoSuchAlgorithmException {
    bootstrapWrapper.callSetUpApplicationState();
    CertificateFactory factory = CertificateFactory.getInstance("X.509");
    assertThat(factory.getProvider().getName()).isAnyOf("Conscrypt", "AndroidOpenSSL");

    MessageDigest digest = MessageDigest.getInstance("SHA256");
    assertThat(digest.getProvider().getName()).isAnyOf("Conscrypt", "AndroidOpenSSL");
  }

  @Test
  @ConscryptMode(ON)
  public void testWhenConscryptModeOn_BouncyCastleInstalled() throws GeneralSecurityException {
    bootstrapWrapper.callSetUpApplicationState();
    Cipher aesCipher = Cipher.getInstance("RSA/None/OAEPWithSHA-256AndMGF1Padding");
    assertThat(aesCipher.getProvider().getName()).isEqualTo(BouncyCastleProvider.PROVIDER_NAME);
  }

  @Test
  @ConscryptMode(ON)
  public void testWhenConscryptModeOn_BouncyCastlePreferredToJdkProviders()
      throws GeneralSecurityException {
    bootstrapWrapper.callSetUpApplicationState();
    assertThat(softwareProviderNames().get(1)).isEqualTo(BouncyCastleProvider.PROVIDER_NAME);

    // Conscrypt does not implement PBKDF2, and on Android Bouncy Castle provides it, not SunJCE.
    SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
    assertThat(factory.getProvider().getName()).isEqualTo(BouncyCastleProvider.PROVIDER_NAME);
  }

  @Test
  @ConscryptMode(OFF)
  public void testWhenConscryptModeOff_BouncyCastleIsLastProvider() {
    bootstrapWrapper.callSetUpApplicationState();
    List<String> providers = softwareProviderNames();
    assertThat(providers.get(providers.size() - 1)).isEqualTo(BouncyCastleProvider.PROVIDER_NAME);
  }

  @Test
  @Config(minSdk = S)
  public void testAndroidKeyStoreIsInstalledLikeOnAndroid() {
    bootstrapWrapper.callSetUpApplicationState();
    List<String> providers = new ArrayList<>();
    for (Provider provider : Security.getProviders()) {
      providers.add(provider.getName());
    }

    assertThat(providers.get(providers.size() - 1)).isEqualTo("AndroidKeyStore");
    assertThat(providers.get(providers.indexOf(BouncyCastleProvider.PROVIDER_NAME) - 1))
        .isEqualTo("AndroidKeyStoreBCWorkaround");
  }

  @Test
  @Config(minSdk = S)
  public void testAndroidKeyStoreProvidersAreLeftAloneWhenDisabled() {
    setSystemPropertyRule.set("robolectric.enableAndroidKeyStore", "false");
    // Replaces the one installed for this test, as a test installing its own would.
    Security.removeProvider("AndroidKeyStore");
    Security.removeProvider("AndroidKeyStoreBCWorkaround");
    Provider own = new Provider("AndroidKeyStore", "1.0", "Installed by the test") {};
    Security.addProvider(own);
    try {
      bootstrapWrapper.callSetUpApplicationState();

      assertThat(Security.getProvider("AndroidKeyStore")).isSameInstanceAs(own);
      assertThat(Security.getProvider("AndroidKeyStoreBCWorkaround")).isNull();
    } finally {
      Security.removeProvider("AndroidKeyStore");
    }
  }

  @Test
  public void testSecurityProvidersAreLeftAloneWhenDisabled() {
    setSystemPropertyRule.set("robolectric.installSecurityProviders", "false");
    Provider own = new Provider("OwnProvider", "1.0", "Installed by the test") {};
    Security.insertProviderAt(own, 1);
    HostnameVerifier previousVerifier = HttpsURLConnection.getDefaultHostnameVerifier();
    HostnameVerifier ownVerifier = (hostname, session) -> true;
    HttpsURLConnection.setDefaultHostnameVerifier(ownVerifier);
    try {
      List<Provider> before = Arrays.asList(Security.getProviders());

      bootstrapWrapper.callSetUpApplicationState();

      assertThat(Arrays.asList(Security.getProviders()))
          .containsExactlyElementsIn(before)
          .inOrder();
      assertThat(HttpsURLConnection.getDefaultHostnameVerifier()).isSameInstanceAs(ownVerifier);
    } finally {
      Security.removeProvider("OwnProvider");
      HttpsURLConnection.setDefaultHostnameVerifier(previousVerifier);
    }
  }

  @Test
  @Config(maxSdk = R)
  public void testAndroidKeyStoreIsNotInstalledBeforeS() {
    // Security providers are global to the JVM, so one installed for an S+ test can still be there.
    Security.addProvider(new Provider("AndroidKeyStore", "1.0", "Left over") {});

    bootstrapWrapper.callSetUpApplicationState();

    assertThat(Security.getProvider("AndroidKeyStore")).isNull();
    assertThat(Security.getProvider("AndroidKeyStoreBCWorkaround")).isNull();
  }

  /** Returns the names of the installed providers, without the AndroidKeyStore ones. */
  private static List<String> softwareProviderNames() {
    List<String> names = new ArrayList<>();
    for (Provider provider : Security.getProviders()) {
      if (!provider.getName().startsWith("AndroidKeyStore")) {
        names.add(provider.getName());
      }
    }
    return names;
  }

  @Test
  public void setUpApplicationState_installsBouncyCastleProvider() {
    bootstrapWrapper.callSetUpApplicationState();
    assertThat(Security.getProvider(BouncyCastleProvider.PROVIDER_NAME))
        .isInstanceOf(BouncyCastleProvider.class);
  }

  @Test
  @ConscryptMode(OFF)
  public void testWhenConscryptModeOff_ConscryptNotInstalled()
      throws CertificateException, NoSuchAlgorithmException {
    bootstrapWrapper.callSetUpApplicationState();
    CertificateFactory factory = CertificateFactory.getInstance("X.509");
    assertThat(factory.getProvider().getName()).isNoneOf("Conscrypt", "AndroidOpenSSL");

    MessageDigest digest = MessageDigest.getInstance("SHA256");
    assertThat(digest.getProvider().getName()).isNoneOf("Conscrypt", "AndroidOpenSSL");
  }

  @Test
  @ConscryptMode(OFF)
  public void testWhenConscryptModeOff_removesConscryptLeftByEarlierTest() throws Exception {
    // A Conscrypt provider left installed by an earlier test with Conscrypt on, whatever name its
    // build registers it under.
    Provider leftover =
        Class.forName("org.conscrypt.OpenSSLProvider")
            .asSubclass(Provider.class)
            .getConstructor()
            .newInstance();
    Security.insertProviderAt(leftover, 1);

    bootstrapWrapper.callSetUpApplicationState();

    assertThat(Security.getProvider(leftover.getName())).isNull();
  }

  @Test
  @ConscryptMode(OFF)
  public void testWhenConscryptModeOff_BouncyCastleInstalled() throws GeneralSecurityException {
    bootstrapWrapper.callSetUpApplicationState();
    MessageDigest digest = MessageDigest.getInstance("SHA256", BouncyCastleProvider.PROVIDER_NAME);
    assertThat(digest.getProvider().getName()).isEqualTo(BouncyCastleProvider.PROVIDER_NAME);

    Cipher aesCipher =
        Cipher.getInstance("AES/CBC/PKCS7Padding", BouncyCastleProvider.PROVIDER_NAME);
    assertThat(aesCipher.getProvider().getName()).isEqualTo(BouncyCastleProvider.PROVIDER_NAME);
  }

  @Test
  public void setUpApplicationState_setsVersionQualifierFromSdkWithOtherQualifiers() {
    String givenQualifiers = "large-land";
    ConfigurationImpl config = new ConfigurationImpl();
    config.put(Config.class, new Config.Builder().setQualifiers(givenQualifiers).build());
    config.put(LooperMode.Mode.class, LEGACY);
    bootstrapWrapper.changeConfig(config);

    bootstrapWrapper.callSetUpApplicationState();

    String optsForO = RuntimeEnvironment.getApiLevel() >= O ? "nowidecg-lowdr-" : "";
    assertThat(RuntimeEnvironment.getQualifiers())
        .contains(
            "large-notlong-notround-"
                + optsForO
                + "land-notnight-mdpi-finger-keyssoft"
                + "-nokeys-navhidden-nonav");
  }

  @Test
  public void setUpApplicationState_shouldCreateStorageDirs() {
    bootstrapWrapper.callSetUpApplicationState();
    ApplicationInfo applicationInfo =
        ApplicationProvider.getApplicationContext().getApplicationInfo();

    assertThat(applicationInfo.sourceDir).isNotNull();
    assertThat(new File(applicationInfo.sourceDir).exists()).isTrue();

    assertThat(applicationInfo.publicSourceDir).isNotNull();
    assertThat(new File(applicationInfo.publicSourceDir).exists()).isTrue();

    assertThat(applicationInfo.dataDir).isNotNull();
    assertThat(new File(applicationInfo.dataDir).isDirectory()).isTrue();
  }

  @Test
  public void setUpApplicationState_shouldCreateStorageDirs_Nplus() {
    bootstrapWrapper.callSetUpApplicationState();
    ApplicationInfo applicationInfo =
        ApplicationProvider.getApplicationContext().getApplicationInfo();

    assertThat(applicationInfo.credentialProtectedDataDir).isNotNull();
    assertThat(new File(applicationInfo.credentialProtectedDataDir).isDirectory()).isTrue();

    assertThat(applicationInfo.deviceProtectedDataDir).isNotNull();
    assertThat(new File(applicationInfo.deviceProtectedDataDir).isDirectory()).isTrue();
  }

  @Test
  @Config(application = ProviderRecordingApplication.class)
  @LazyApplication(LazyLoad.OFF)
  public void setUpApplicationState_installContentProviders_installsThemBeforeOnCreate() {
    checkInstallsContentProvidersBeforeOnCreate();
  }

  @Test
  @Config(application = ProviderRecordingApplication.class)
  @LazyApplication(LazyLoad.ON)
  public void
      setUpApplicationState_installContentProviders_lazyApplication_installsThemBeforeOnCreate() {
    checkInstallsContentProvidersBeforeOnCreate();
  }

  private void checkInstallsContentProvidersBeforeOnCreate() {
    ProviderRecordingApplication.providersAtOnCreate = null;
    bootstrapWrapper.setInstallContentProviders(true);
    try {
      bootstrapWrapper.callSetUpApplicationState();
    } finally {
      bootstrapWrapper.setInstallContentProviders(false);
    }
    // Creates the application if it is lazy, after the setting was turned off again.
    Application application = RuntimeEnvironment.getApplication();

    Map<String, ContentProvider> providers = ProviderRecordingApplication.providersAtOnCreate;
    assertThat(providers.keySet())
        .containsAtLeast(
            "org.robolectric.authority1",
            "org.robolectric.authority2",
            "org.robolectric.authority3",
            "org.robolectric.authority4");
    TestContentProvider1 provider =
        (TestContentProvider1) providers.get("org.robolectric.authority1");
    assertThat(provider.transcript).containsExactly("onCreate");
    assertThat(provider.getContext()).isSameInstanceAs(application);
    assertThat(providers.get("org.robolectric.authority4"))
        .isSameInstanceAs(providers.get("org.robolectric.authority3"));
  }

  @Test
  @Config(application = ProviderRecordingApplication.class)
  @LazyApplication(LazyLoad.OFF)
  public void setUpApplicationState_doesNotInstallContentProvidersByDefault() {
    checkDoesNotInstallContentProvidersByDefault();
  }

  @Test
  @Config(application = ProviderRecordingApplication.class)
  @LazyApplication(LazyLoad.ON)
  public void setUpApplicationState_lazyApplication_doesNotInstallContentProvidersByDefault() {
    checkDoesNotInstallContentProvidersByDefault();
  }

  private void checkDoesNotInstallContentProvidersByDefault() {
    ProviderRecordingApplication.providersAtOnCreate = null;
    bootstrapWrapper.callSetUpApplicationState();
    RuntimeEnvironment.getApplication();

    assertThat(ProviderRecordingApplication.providersAtOnCreate)
        .doesNotContainKey("org.robolectric.authority1");
  }

  /** Records the content providers that are registered when {@link #onCreate} runs. */
  public static class ProviderRecordingApplication extends Application {
    static Map<String, ContentProvider> providersAtOnCreate;

    @Override
    public void onCreate() {
      super.onCreate();
      Map<String, ContentProvider> providers =
          ReflectionHelpers.getStaticField(ShadowContentResolver.class, "providers");
      providersAtOnCreate = new HashMap<>(providers);
    }
  }

  @Test
  @Config(application = BroadcastReceiverLifecycleApplication.class)
  @LazyApplication(LazyLoad.OFF)
  public void setUpApplicationState_registersBroadcastReceiversAfterOnCreate() throws IOException {
    checkRegistersBroadcastReceiversAfterOnCreate(
        /* appComponentFactoryClassName= */ null, /* isLazy= */ false);
  }

  @Test
  @Config(application = BroadcastReceiverLifecycleApplication.class)
  @LazyApplication(LazyLoad.ON)
  public void setUpApplicationState_lazyApplication_registersBroadcastReceiversAfterOnCreate()
      throws IOException {
    checkRegistersBroadcastReceiversAfterOnCreate(
        /* appComponentFactoryClassName= */ null, /* isLazy= */ true);
  }

  @Test
  @Config(application = BroadcastReceiverLifecycleApplication.class, minSdk = P)
  public void setUpApplicationState_appComponentFactory_registersBroadcastReceiversAfterOnCreate()
      throws IOException {
    checkRegistersBroadcastReceiversAfterOnCreate(
        BroadcastReceiverLifecycleAppComponentFactory.class.getName(), /* isLazy= */ false);
  }

  private void checkRegistersBroadcastReceiversAfterOnCreate(
      @Nullable String appComponentFactoryClassName, boolean isLazy) throws IOException {
    BroadcastReceiverLifecycleApplication.events = new ArrayList<>();
    BroadcastReceiverLifecycleApplication.initializedInOnCreate = null;
    BroadcastReceiverLifecycleApplication.hasLifecycleReceiverAtOnCreate = true;
    LifecycleRecordingReceiver.receivedIntents.clear();

    String action = "org.robolectric.ACTION_LIFECYCLE_TEST";
    String appFactoryAttr =
        appComponentFactoryClassName != null
            ? " android:appComponentFactory=\"" + appComponentFactoryClassName + "\""
            : "";
    String manifestXml =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
            + "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
            + "          package=\"org.robolectric\">\n"
            + "  <application"
            + appFactoryAttr
            + ">\n"
            + "    <receiver android:name=\""
            + LifecycleRecordingReceiver.class.getName()
            + "\" android:exported=\"false\">\n"
            + "      <intent-filter>\n"
            + "        <action android:name=\""
            + action
            + "\"/>\n"
            + "      </intent-filter>\n"
            + "    </receiver>\n"
            + "  </application>\n"
            + "</manifest>\n";
    Path manifestFile = temporaryFolder.newFile("receiver-lifecycle-manifest.xml").toPath();
    Files.writeString(manifestFile, manifestXml, UTF_8);
    AndroidManifest existingManifest = bootstrapWrapper.getAppManifest();
    bootstrapWrapper.changeAppManifest(
        new AndroidManifest(
            manifestFile,
            existingManifest.getResDirectory(),
            existingManifest.getAssetsDirectory(),
            ImmutableList.of(),
            existingManifest.getPackageName(),
            existingManifest.getApkFile(),
            ImmutableList.of()));

    bootstrapWrapper.callSetUpApplicationState();
    if (isLazy) {
      assertThat(BroadcastReceiverLifecycleApplication.events).isEmpty();
    }
    Application application = RuntimeEnvironment.getApplication();

    assertThat(BroadcastReceiverLifecycleApplication.hasLifecycleReceiverAtOnCreate).isFalse();
    if (appComponentFactoryClassName != null) {
      assertThat(BroadcastReceiverLifecycleApplication.events)
          .containsExactly(
              "application.onCreate",
              "appComponentFactory.instantiateReceiver:ready",
              "receiver.<init>:ready")
          .inOrder();
    } else {
      assertThat(BroadcastReceiverLifecycleApplication.events)
          .containsExactly("application.onCreate", "receiver.<init>:ready")
          .inOrder();
    }
    assertThat(hasRegisteredLifecycleReceiver(application)).isTrue();

    application.sendBroadcast(new Intent(action));
    ShadowLooper.shadowMainLooper().idle();
    assertThat(LifecycleRecordingReceiver.receivedIntents).hasSize(1);
    assertThat(LifecycleRecordingReceiver.receivedIntents.get(0).getAction()).isEqualTo(action);
  }

  private static boolean hasRegisteredLifecycleReceiver(Application application) {
    for (ShadowApplication.Wrapper wrapper : shadowOf(application).getRegisteredReceivers()) {
      if (wrapper.getBroadcastReceiver() instanceof LifecycleRecordingReceiver) {
        return true;
      }
    }
    return false;
  }

  /** Initializes shared state in {@link #onCreate} that manifest receivers read in their ctor. */
  public static class BroadcastReceiverLifecycleApplication extends Application {
    static List<String> events = new ArrayList<>();
    static AtomicReference<String> initializedInOnCreate;
    static boolean hasLifecycleReceiverAtOnCreate;

    @Override
    public void onCreate() {
      super.onCreate();
      hasLifecycleReceiverAtOnCreate = hasRegisteredLifecycleReceiver(this);
      initializedInOnCreate = new AtomicReference<>("ready");
      events.add("application.onCreate");
    }
  }

  /**
   * Manifest-declared receiver that depends on state initialized in {@link Application#onCreate}.
   */
  public static class LifecycleRecordingReceiver extends BroadcastReceiver {
    static final List<Intent> receivedIntents = new ArrayList<>();

    public LifecycleRecordingReceiver() {
      // Throws NullPointerException if instantiated before Application.onCreate().
      String state = BroadcastReceiverLifecycleApplication.initializedInOnCreate.get();
      BroadcastReceiverLifecycleApplication.events.add("receiver.<init>:" + state);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
      receivedIntents.add(intent);
    }
  }

  /** AppComponentFactory that depends on state initialized in {@link Application#onCreate}. */
  public static class BroadcastReceiverLifecycleAppComponentFactory extends AppComponentFactory {
    @Override
    public BroadcastReceiver instantiateReceiver(ClassLoader cl, String className, Intent intent)
        throws InstantiationException, IllegalAccessException, ClassNotFoundException {
      String state = BroadcastReceiverLifecycleApplication.initializedInOnCreate.get();
      BroadcastReceiverLifecycleApplication.events.add(
          "appComponentFactory.instantiateReceiver:" + state);
      return super.instantiateReceiver(cl, className, intent);
    }
  }

  @Test
  public void tearDownApplication_invokesOnTerminate() {
    List<String> events = new ArrayList<>();
    RuntimeEnvironment.application =
        new Application() {
          @Override
          public void onTerminate() {
            super.onTerminate();
            events.add("terminated");
          }
        };
    bootstrapWrapper.tearDownApplication();
    assertThat(events).containsExactly("terminated");
  }

  @Test
  public void tearDownApplication_detachesSystemResourceListener() {
    checkConfigurationListenerRemovedAfterFailedRecreation();
  }

  @Test
  public void tearDownApplication_detachesSystemResourceListener_legacyConfigurationChanges() {
    setSystemPropertyRule.set("robolectric.configurationChangeFix", "false");
    checkConfigurationListenerRemovedAfterFailedRecreation();
  }

  @Test
  @Config(minSdk = O)
  public void tearDownApplication_detachesActivityResourceListener() {
    setSystemPropertyRule.set("robolectric.createActivityContexts", "true");
    checkConfigurationListenerRemovedAfterFailedRecreation();
  }

  private void checkConfigurationListenerRemovedAfterFailedRecreation() {
    bootstrapWrapper.callSetUpApplicationState();
    RoboMonitoringInstrumentation instrumentation =
        (RoboMonitoringInstrumentation) ShadowInstrumentation.getInstrumentation();
    shadowOf(RuntimeEnvironment.getApplication().getPackageManager())
        .addActivityIfNotPresent(
            new ComponentName(RuntimeEnvironment.getApplication(), FailingAttachActivity.class));
    ActivityController<?> controller =
        instrumentation.startActivitySyncInternal(
            new Intent(RuntimeEnvironment.getApplication(), FailingAttachActivity.class));
    Resources retainedResources =
        Boolean.getBoolean("robolectric.createActivityContexts")
            ? RuntimeEnvironment.getApplication().getResources()
            : Resources.getSystem();
    FailingAttachActivity.failAttach = true;
    try {
      assertThrows(IllegalStateException.class, controller::recreate);
      bootstrapWrapper.tearDownApplication();
      bootstrapWrapper.resetState();
      bootstrapWrapper.callSetUpApplicationState();
      // Retained resources must not notify the previous instrumentation.
      retainedResources.updateConfiguration(
          Resources.getSystem().getConfiguration(), Resources.getSystem().getDisplayMetrics());

      assertThat(RuntimeEnvironment.getApplication().getBaseContext()).isNotNull();
    } finally {
      FailingAttachActivity.failAttach = false;
    }
  }

  @Test
  @Config(qualifiers = "b+fr+Cyrl+UK")
  public void localeIsSet() {
    bootstrapWrapper.callSetUpApplicationState();
    assertThat(Locale.getDefault().getLanguage()).isEqualTo("fr");
    assertThat(Locale.getDefault().getScript()).isEqualTo("Cyrl");
    assertThat(Locale.getDefault().getCountry()).isEqualTo("UK");
    assertThat(LocaleList.getDefault().toLanguageTags()).isEqualTo("fr-Cyrl-UK");
  }

  @Test
  @Config(qualifiers = "ja-rJP")
  public void localeIsSet_differentConfiguration() {
    bootstrapWrapper.callSetUpApplicationState();
    assertThat(Locale.getDefault()).isEqualTo(Locale.forLanguageTag("ja-JP"));
    assertThat(LocaleList.getDefault().toLanguageTags()).isEqualTo("ja-JP");
  }

  @Test
  @Config(qualifiers = "w123dp-h456dp")
  public void whenNotPrefixedWithPlus_setQualifiers_shouldNotBeBasedOnPreviousConfig() {
    bootstrapWrapper.callSetUpApplicationState();
    RuntimeEnvironment.setQualifiers("land");
    assertThat(RuntimeEnvironment.getQualifiers()).contains("w470dp-h320dp");
    assertThat(RuntimeEnvironment.getQualifiers()).contains("-land-");
  }

  @Test
  @Config(qualifiers = "w100dp-h125dp")
  public void whenDimensAndSizeSpecified_setQualifiers_should() {
    bootstrapWrapper.callSetUpApplicationState();
    RuntimeEnvironment.setQualifiers("+xlarge");
    Configuration configuration = Resources.getSystem().getConfiguration();
    assertThat(configuration.screenWidthDp).isEqualTo(ScreenSize.xlarge.width);
    assertThat(configuration.screenHeightDp).isEqualTo(ScreenSize.xlarge.height);
    assertThat(DeviceConfig.getScreenSize(configuration)).isEqualTo(ScreenSize.xlarge);
  }

  @Test
  @Config(qualifiers = "w123dp-h456dp")
  public void whenPrefixedWithPlus_setQualifiers_shouldBeBasedOnPreviousConfig() {
    bootstrapWrapper.callSetUpApplicationState();
    RuntimeEnvironment.setQualifiers("+w124dp");
    assertThat(RuntimeEnvironment.getQualifiers()).contains("w124dp-h456dp");
  }

  @Test
  @Config(fontScale = 1.3f)
  public void setFontScale_updatesFontScale() {
    bootstrapWrapper.callSetUpApplicationState();

    Context context = ApplicationProvider.getApplicationContext();
    DisplayMetrics displayMetrics = context.getResources().getDisplayMetrics();
    assertThat(context.getResources().getConfiguration().fontScale).isEqualTo(1.3f);
    assertThat(displayMetrics.scaledDensity).isEqualTo(displayMetrics.density * 1.3f);
  }

  @Test
  @Config(fontScale = 1.3f)
  public void setFontScale_updatesSystemFontScale() {
    bootstrapWrapper.callSetUpApplicationState();
    // Trigger application creation to run installAndCreateApplication
    ApplicationProvider.getApplicationContext();

    DisplayMetrics displayMetrics = Resources.getSystem().getDisplayMetrics();
    assertThat(Resources.getSystem().getConfiguration().fontScale).isEqualTo(1.3f);
    assertThat(displayMetrics.scaledDensity).isEqualTo(displayMetrics.density * 1.3f);
  }

  @Test
  public void fontScaleNotSet_stillSetToDefault() {
    bootstrapWrapper.callSetUpApplicationState();

    Context context = ApplicationProvider.getApplicationContext();
    DisplayMetrics displayMetrics = context.getResources().getDisplayMetrics();
    assertThat(context.getResources().getConfiguration().fontScale).isEqualTo(1.0f);
    assertThat(displayMetrics.scaledDensity).isEqualTo(displayMetrics.density);
  }

  @Test
  @Config(application = CrashReportingApplication.class)
  public void uncaughtException_crashReporterFromOnCreateReportsItAndDefaultHandlerLogsIt()
      throws InterruptedException {
    System.setProperty("robolectric.installDefaultUncaughtExceptionHandler", "true");
    try {
      bootstrapWrapper.callSetUpApplicationState();
    } finally {
      System.clearProperty("robolectric.installDefaultUncaughtExceptionHandler");
    }
    CrashReportingApplication application = ApplicationProvider.getApplicationContext();
    RuntimeException crash = new RuntimeException("boom");

    Thread worker =
        new Thread(
            () -> {
              throw crash;
            },
            "worker");
    worker.start();
    worker.join();

    assertThat(application.reportedCrashes).containsExactly(crash);
    assertThat(ShadowLog.getLogsForTag("AndroidRuntime"))
        .comparingElementsUsing(
            Correspondence.<LogItem, String>transforming(item -> item.msg, "has message"))
        .contains("FATAL EXCEPTION: worker");
  }

  @Test
  public void setUpApplicationState_doesNotInstallAnUncaughtExceptionHandlerByDefault() {
    Thread.UncaughtExceptionHandler original = Thread.getDefaultUncaughtExceptionHandler();
    Thread.UncaughtExceptionHandler previous = (thread, throwable) -> {};
    Thread.setDefaultUncaughtExceptionHandler(previous);
    try {
      bootstrapWrapper.callSetUpApplicationState();

      assertThat(Thread.getDefaultUncaughtExceptionHandler()).isSameInstanceAs(previous);
    } finally {
      Thread.setDefaultUncaughtExceptionHandler(original);
    }
  }

  @Test
  public void resetState_restoresThePreviousUncaughtExceptionHandler() {
    Thread.UncaughtExceptionHandler original = Thread.getDefaultUncaughtExceptionHandler();
    Thread.UncaughtExceptionHandler previous = (thread, throwable) -> {};
    Thread.setDefaultUncaughtExceptionHandler(previous);
    System.setProperty("robolectric.installDefaultUncaughtExceptionHandler", "true");
    try {
      bootstrapWrapper.callSetUpApplicationState();
      // A crash reporter that the app installs in front of the default handler.
      Thread.UncaughtExceptionHandler installed = Thread.getDefaultUncaughtExceptionHandler();
      Thread.setDefaultUncaughtExceptionHandler(installed::uncaughtException);

      bootstrapWrapper.resetState();

      assertThat(Thread.getDefaultUncaughtExceptionHandler()).isSameInstanceAs(previous);
    } finally {
      System.clearProperty("robolectric.installDefaultUncaughtExceptionHandler");
      Thread.setDefaultUncaughtExceptionHandler(original);
    }
  }

  /**
   * Wraps the default uncaught exception handler in {@link #onCreate}, as crash reporters do, and
   * passes each crash on to it.
   */
  public static class CrashReportingApplication extends Application {
    final List<Throwable> reportedCrashes = new CopyOnWriteArrayList<>();

    @Override
    public void onCreate() {
      super.onCreate();
      Thread.UncaughtExceptionHandler defaultHandler = Thread.getDefaultUncaughtExceptionHandler();
      Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
        reportedCrashes.add(throwable);
        defaultHandler.uncaughtException(thread, throwable);
      });
    }
  }

  @LazyApplication(LazyLoad.ON)
  @Test
  public void resetState_doesNotLoadApplication() {
    RuntimeEnvironment.application = null;
    assertThat(RuntimeEnvironment.application).isNull();
    bootstrapWrapper.resetState();
    assertThat(RuntimeEnvironment.application).isNull();
  }

  @LazyApplication(LazyLoad.ON)
  @Test
  public void tearDownApplication_doesNotLoadApplication() {
    bootstrapWrapper.callSetUpApplicationState();
    RuntimeEnvironment.application = null;
    bootstrapWrapper.tearDownApplication();
    assertThat(RuntimeEnvironment.application).isNull();
  }

  @LazyApplication(LazyLoad.ON)
  @Test
  @Config(qualifiers = "w480dp-h640dp-land-hdpi")
  public void systemResources_getDisplayMetrics_correctValues() {
    bootstrapWrapper.callSetUpApplicationState();
    DisplayMetrics displayMetrics = Resources.getSystem().getDisplayMetrics();
    assertThat(displayMetrics.densityDpi).isEqualTo(DisplayMetrics.DENSITY_HIGH);
    assertThat(RuntimeEnvironment.getQualifiers()).contains("w640dp-h480dp");
    assertThat(RuntimeEnvironment.getQualifiers()).contains("land");
  }

  @Test
  public void
      thisTestNameHasMoreThan255Characters1234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890123456789012345678901234567890() {
    bootstrapWrapper.callSetUpApplicationState();
    ApplicationInfo applicationInfo =
        ApplicationProvider.getApplicationContext().getApplicationInfo();
    assertThat(applicationInfo.dataDir).isNotNull();
    assertThat(new File(applicationInfo.dataDir).isDirectory()).isTrue();
  }

  @Test
  public void testResetterFails_reportsFailureAndContinues() {
    // bootstrapWrapper is not used in this test, but calling `callSetUpApplicationState` is
    // required to avoid exceptions in the test teardown.
    bootstrapWrapper.callSetUpApplicationState();

    WorkingShadowProvider workingShadowProvider = new WorkingShadowProvider();
    ShadowProvider[] shadowProviders = new ShadowProvider[2];
    shadowProviders[0] = new ThrowingShadowProvider();
    shadowProviders[1] = workingShadowProvider;

    TestEnvironmentLifecyclePlugin[] telpArray = new TestEnvironmentLifecyclePlugin[0];
    AndroidTestEnvironment androidTestEnvironment =
        new AndroidTestEnvironment(
            new StubSdk(RuntimeEnvironment.getApiLevel(), true),
            new StubSdk(RuntimeEnvironment.getApiLevel(), true),
            shadowProviders,
            telpArray);
    RuntimeException e = assertThrows(RuntimeException.class, androidTestEnvironment::resetState);
    assertThat(e).hasMessageThat().contains("Reset failed");
    assertThat(workingShadowProvider.wasReset).isTrue();
  }

  @Config(minSdk = Q)
  @Test
  public void fakeMediaProvider_closesSQLiteDatabase() {
    setSystemPropertyRule.set("robolectric.fake.media.provider", "true");
    bootstrapWrapper.callSetUpApplicationState();
    final Context context = ApplicationProvider.getApplicationContext();

    assertThat(getExternalImageCount(context)).isEqualTo(0);
    bootstrapWrapper.resetState();
    assertThat(getExternalImageCount(context)).isEqualTo(-1);
  }

  @Config(minSdk = Q)
  @Test
  public void fakeMediaProvider_isExportedAcrossProcessUidChanges() throws Exception {
    bootstrapWrapper.callSetUpApplicationState();
    Context context = ApplicationProvider.getApplicationContext();
    ContentResolver resolver = context.getContentResolver();
    ShadowProcess.setUid(Process.myUid() + 1);
    try {
      ContentValues values = new ContentValues();
      values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
      values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/test");
      values.put(MediaStore.Images.Media.IS_PENDING, 1);
      Uri imageUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
      assertThat(imageUri).isNotNull();
      try (OutputStream outputStream = resolver.openOutputStream(imageUri)) {
        assertThat(outputStream).isNotNull();
      }
    } finally {
      ShadowProcess.reset();
    }
  }

  @Config(minSdk = VANILLA_ICE_CREAM)
  @Test
  public void clears_configurationSystemProperties() {
    Map<String, String> originalProperties = new HashMap<>();
    String[] propertiesToCheck = {
      "use_base_native_hostruntime",
      "core_native_classes",
      "graphics_native_classes",
      "method_binding_format"
    };
    for (String property : propertiesToCheck) {
      originalProperties.put(property, System.getProperty(property));
    }
    bootstrapWrapper.callSetUpApplicationState();
    for (String property : propertiesToCheck) {
      assertThat(System.getProperty(property)).isEqualTo(originalProperties.get(property));
    }
  }

  private int getExternalImageCount(Context context) {
    ContentResolver contentResolver = context.getContentResolver();
    Uri queryUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
    String[] projection = {MediaStore.Images.Media._ID};
    try (Cursor cursor = contentResolver.query(queryUri, projection, null, null, null)) {
      if (cursor == null) {
        return -1;
      }
      return cursor.getCount();
    }
  }

  public static class FailingAttachActivity extends Activity {
    static boolean failAttach;

    @Override
    protected void attachBaseContext(Context base) {
      if (failAttach) {
        throw new IllegalStateException("Activity attachment failed");
      }
      super.attachBaseContext(base);
    }
  }

  private static class ThrowingShadowProvider implements ShadowProvider {
    @Override
    public void reset(ClassTracker classTracker) {
      throw new RuntimeException("Reset failed");
    }

    @Override
    public String[] getProvidedPackageNames() {
      return null;
    }

    @Override
    public Collection<Entry<String, String>> getShadows() {
      return new ArrayList<>();
    }
  }

  private static class WorkingShadowProvider implements ShadowProvider {
    public boolean wasReset = false;

    @Override
    public void reset(ClassTracker classTracker) {
      wasReset = true;
    }

    @Override
    public String[] getProvidedPackageNames() {
      return null;
    }

    @Override
    public Collection<Entry<String, String>> getShadows() {
      return new ArrayList<>();
    }
  }

  @Test
  public void setUpApplicationState_manifestFromApkOnly_keepsApksTargetSdkVersion() {
    AndroidManifest manifest = bootstrapWrapper.getAppManifest();
    int apkTargetSdkVersion = manifest.getTargetSdkVersion();
    bootstrapWrapper.changeAppManifest(
        new AndroidManifest(
            /* androidManifestFile= */ null,
            /* resDirectory= */ null,
            /* assetsDirectory= */ null,
            ImmutableList.of(),
            manifest.getPackageName(),
            manifest.getApkFile(),
            ImmutableList.of()));

    bootstrapWrapper.callSetUpApplicationState();

    // Without a manifest file to read, the AndroidManifest itself would report its default.
    Application application = RuntimeEnvironment.getApplication();
    assertThat(application.getApplicationInfo().targetSdkVersion).isEqualTo(apkTargetSdkVersion);
  }

  @Test
  public void setUpApplicationState_noManifestFileOrApk_targetsDefaultSdk() {
    AndroidManifest manifest = bootstrapWrapper.getAppManifest();
    bootstrapWrapper.changeAppManifest(
        new AndroidManifest(
            /* androidManifestFile= */ null,
            /* resDirectory= */ null,
            /* assetsDirectory= */ null,
            ImmutableList.of(),
            manifest.getPackageName(),
            /* apkFile= */ null,
            ImmutableList.of()));

    bootstrapWrapper.callSetUpApplicationState();

    assertThat(RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion)
        .isEqualTo(24);
  }
}
