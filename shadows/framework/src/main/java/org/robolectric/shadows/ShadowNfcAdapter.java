package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.TIRAMISU;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.nfc.INfcAdapter;
import android.nfc.NdefMessage;
import android.nfc.NfcAdapter;
import android.nfc.NfcAntennaInfo;
import android.nfc.Tag;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.DeadObjectException;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;
import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.util.Map;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.annotation.Resetter;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.Static;

/** Shadow implementation of {@link NfcAdapter}. */
@Implements(NfcAdapter.class)
public class ShadowNfcAdapter {
  @RealObject NfcAdapter nfcAdapter;

  @GuardedBy("ShadowNfcAdapter.class")
  private static boolean hardwareExists = true;

  /** Whether {@link NfcAdapter} may still be without the NFC service that died. */
  @GuardedBy("ShadowNfcAdapter.class")
  private static boolean nfcServiceLost = false;

  @GuardedBy("this")
  private boolean enabled;

  @GuardedBy("this")
  private boolean secureNfcSupported;

  @GuardedBy("this")
  private boolean secureNfcEnabled;

  @GuardedBy("this")
  private Activity enabledActivity;

  @GuardedBy("this")
  private PendingIntent intent;

  @GuardedBy("this")
  private IntentFilter[] filters;

  @GuardedBy("this")
  private String[][] techLists;

  @GuardedBy("this")
  private Activity disabledActivity;

  @GuardedBy("this")
  private NdefMessage ndefPushMessage;

  @GuardedBy("this")
  private boolean ndefPushMessageSet;

  @GuardedBy("this")
  private NfcAdapter.CreateNdefMessageCallback ndefPushMessageCallback;

  @GuardedBy("this")
  private NfcAdapter.OnNdefPushCompleteCallback onNdefPushCompleteCallback;

  @GuardedBy("this")
  private NfcAdapter.ReaderCallback readerCallback;

  @GuardedBy("this")
  private Bundle readerModeExtras;

  @GuardedBy("this")
  private NfcAntennaInfo nfcAntennaInfo;

  @GuardedBy("this")
  private boolean isObserveModeSupported = false;

  @GuardedBy("this")
  private boolean isObserverModeEnabled = false;

  @Implementation(minSdk = VANILLA_ICE_CREAM)
  protected boolean setObserveModeEnabled(boolean enabled) {
    synchronized (this) {
      if (isObserveModeSupported) {
        isObserverModeEnabled = enabled;
        return true;
      }
    }
    return false;
  }

  @Implementation(minSdk = VANILLA_ICE_CREAM)
  protected boolean isObserveModeEnabled() {
    synchronized (this) {
      return isObserverModeEnabled;
    }
  }

  @Implementation(minSdk = VANILLA_ICE_CREAM)
  protected boolean isObserveModeSupported() {
    synchronized (this) {
      return isObserveModeSupported;
    }
  }

  /**
   * Sets the value returned by {@link #isObserveModeSupported()}.
   *
   * @param supported the value to return from {@link #isObserveModeSupported()}
   */
  public synchronized void setObserveModeSupported(boolean supported) {
    isObserveModeSupported = supported;
  }

  @Implementation
  protected static NfcAdapter getDefaultAdapter(Context context) {
    // The result of `getNfcAdapter` is cached, so need to check `hardwareExists` again here in case
    // its value was set after the value returned by `getNfcAdapter` got cached.
    synchronized (ShadowNfcAdapter.class) {
      if (!hardwareExists) {
        return null;
      }
    }
    return reflector(NfcAdapterReflector.class).getDefaultAdapter(context);
  }

  @Implementation
  protected static NfcAdapter getNfcAdapter(Context context) {
    synchronized (ShadowNfcAdapter.class) {
      if (!hardwareExists) {
        return null;
      }
    }
    return reflector(NfcAdapterReflector.class).getNfcAdapter(context);
  }

  /** Factory method for creating a mock NfcAdapter.Tag */
  public static Tag createMockTag() {
    if (RuntimeEnvironment.getApiLevel() <= TIRAMISU) {
      return ReflectionHelpers.callStaticMethod(
          Tag.class,
          "createMockTag",
          ClassParameter.from(byte[].class, new byte[0]),
          ClassParameter.from(int[].class, new int[0]),
          ClassParameter.from(Bundle[].class, new Bundle[0]));

    } else {
      return ReflectionHelpers.callStaticMethod(
          Tag.class,
          "createMockTag",
          ClassParameter.from(byte[].class, new byte[0]),
          ClassParameter.from(int[].class, new int[0]),
          ClassParameter.from(Bundle[].class, new Bundle[0]),
          ClassParameter.from(long.class, 0));
    }
  }

  @Implementation
  protected void enableForegroundDispatch(
      Activity activity, PendingIntent intent, IntentFilter[] filters, String[][] techLists) {
    synchronized (this) {
      this.enabledActivity = activity;
      this.intent = intent;
      this.filters = filters;
      this.techLists = techLists;
    }
  }

  @Implementation
  protected void disableForegroundDispatch(Activity activity) {
    synchronized (this) {
      disabledActivity = activity;
    }
  }

  @Implementation
  protected void enableReaderMode(
      Activity activity, NfcAdapter.ReaderCallback callback, int flags, Bundle extras) {
    if (!RuntimeEnvironment.getApplication()
        .getPackageManager()
        .hasSystemFeature(PackageManager.FEATURE_NFC)) {
      throw new UnsupportedOperationException();
    }
    if (callback == null) {
      throw new NullPointerException("ReaderCallback is null");
    }
    if (hasLostNfcService()) {
      // NfcAdapter deals with the loss by itself, so it fails or recovers like on a device.
      reflector(NfcAdapterReflector.class, nfcAdapter)
          .enableReaderMode(activity, callback, flags, extras);
      if (hasLostNfcService()) {
        return;
      }
    }

    synchronized (this) {
      readerCallback = callback;
      readerModeExtras = extras;
    }
  }

  @Implementation
  protected void disableReaderMode(Activity activity) {
    if (!RuntimeEnvironment.getApplication()
        .getPackageManager()
        .hasSystemFeature(PackageManager.FEATURE_NFC)) {
      throw new UnsupportedOperationException();
    }
    if (hasLostNfcService()) {
      // NfcAdapter deals with the loss by itself, so it fails or recovers like on a device.
      reflector(NfcAdapterReflector.class, nfcAdapter).disableReaderMode(activity);
      if (hasLostNfcService()) {
        return;
      }
    }
    synchronized (this) {
      readerCallback = null;
      readerModeExtras = null;
    }
  }

  /** Returns true if NFC is in reader mode. */
  public synchronized boolean isInReaderMode() {
    return readerCallback != null;
  }

  /** Returns extras bundle passed to reader mode. */
  public synchronized Bundle getReaderModeExtras() {
    return readerModeExtras;
  }

  /** Dispatches the tag onto any registered readers. */
  public void dispatchTagDiscovered(Tag tag) {
    NfcAdapter.ReaderCallback callback;
    synchronized (this) {
      callback = readerCallback;
    }
    if (callback != null) {
      callback.onTagDiscovered(tag);
    }
  }

  /**
   * Mocks setting NDEF push message so that it could be verified in the test. Use {@link
   * #getNdefPushMessage()} to verify that message was set.
   */
  @Implementation
  protected void setNdefPushMessage(
      NdefMessage message, Activity activity, Activity... activities) {
    if (activity == null) {
      throw new NullPointerException("activity cannot be null");
    }
    for (Activity a : activities) {
      if (a == null) {
        throw new NullPointerException("activities cannot contain null");
      }
    }
    synchronized (this) {
      this.ndefPushMessage = message;
      this.ndefPushMessageSet = true;
    }
  }

  @Implementation
  protected void setNdefPushMessageCallback(
      NfcAdapter.CreateNdefMessageCallback callback, Activity activity, Activity... activities) {
    synchronized (this) {
      this.ndefPushMessageCallback = callback;
    }
  }

  /**
   * Sets callback that should be used on successful Android Beam (TM).
   *
   * <p>The last registered callback is recalled and can be fetched using {@link
   * #getOnNdefPushCompleteCallback}.
   */
  @Implementation
  protected void setOnNdefPushCompleteCallback(
      NfcAdapter.OnNdefPushCompleteCallback callback, Activity activity, Activity... activities) {
    if (activity == null) {
      throw new NullPointerException("activity cannot be null");
    }
    for (Activity a : activities) {
      if (a == null) {
        throw new NullPointerException("activities cannot contain null");
      }
    }
    synchronized (this) {
      this.onNdefPushCompleteCallback = callback;
    }
  }

  @Implementation
  protected boolean isEnabled() {
    if (hasLostNfcService()) {
      // NfcAdapter deals with the loss by itself, so it fails or recovers like on a device.
      boolean enabledWithoutService = reflector(NfcAdapterReflector.class, nfcAdapter).isEnabled();
      if (hasLostNfcService()) {
        return enabledWithoutService;
      }
    }
    synchronized (this) {
      return enabled;
    }
  }

  @Implementation
  protected boolean enable() {
    synchronized (this) {
      enabled = true;
    }
    return true;
  }

  @Implementation
  protected boolean disable() {
    synchronized (this) {
      enabled = false;
    }
    return true;
  }

  @Implementation(minSdk = Build.VERSION_CODES.Q)
  protected boolean isSecureNfcSupported() {
    synchronized (this) {
      return secureNfcSupported;
    }
  }

  @Implementation(minSdk = Build.VERSION_CODES.Q)
  protected boolean isSecureNfcEnabled() {
    synchronized (this) {
      return secureNfcEnabled;
    }
  }

  @Implementation(minSdk = Build.VERSION_CODES.Q)
  protected boolean enableSecureNfc(boolean enableSecureNfc) {
    synchronized (this) {
      this.secureNfcEnabled = enableSecureNfc;
    }
    return true;
  }

  // TODO: use NfcAntennaInfo when minimum supported compile SDK is >= android U
  @Implementation(minSdk = UPSIDE_DOWN_CAKE)
  protected @ClassName("android.nfc.NfcAntennaInfo") Object getNfcAntennaInfo() {
    if (hasLostNfcService()) {
      // NfcAdapter deals with the loss by itself, so it fails or recovers like on a device.
      Object antennaInfoWithoutService =
          reflector(NfcAdapterReflector.class, nfcAdapter).getNfcAntennaInfo();
      if (hasLostNfcService()) {
        return antennaInfoWithoutService;
      }
    }
    synchronized (this) {
      return nfcAntennaInfo;
    }
  }

  /**
   * Modifies the behavior of {@link #getNfcAdapter(Context)} to return {@code null}, to simulate
   * absence of NFC hardware.
   */
  public static synchronized void setNfcHardwareExists(boolean hardwareExists) {
    ShadowNfcAdapter.hardwareExists = hardwareExists;
  }

  /** Simulates the NFC service having died, or having come back. */
  public static synchronized void setNfcServiceDead(boolean nfcServiceDead) {
    ShadowServiceManager.setServiceAvailability(Context.NFC_SERVICE, !nfcServiceDead);
    if (!nfcServiceDead) {
      return;
    }
    nfcServiceLost = true;
    NfcAdapterReflector nfcAdapterReflector = reflector(NfcAdapterReflector.class);
    if (nfcAdapterReflector.getService() != null) {
      // NfcAdapter keeps its service interface, whose calls now fail.
      nfcAdapterReflector.setService(INfcAdapter.Stub.asInterface(new DeadNfcBinder()));
    }
  }

  /** Returns whether {@link NfcAdapter} is still without the NFC service that died. */
  private static synchronized boolean hasLostNfcService() {
    if (nfcServiceLost) {
      INfcAdapter service = reflector(NfcAdapterReflector.class).getService();
      nfcServiceLost = service == null || isDead(service);
    }
    return nfcServiceLost;
  }

  private static boolean isDead(INfcAdapter service) {
    return service.asBinder() instanceof DeadNfcBinder;
  }

  public synchronized void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public synchronized void setSecureNfcSupported(boolean secureNfcSupported) {
    this.secureNfcSupported = secureNfcSupported;
  }

  public synchronized Activity getEnabledActivity() {
    return enabledActivity;
  }

  public synchronized PendingIntent getIntent() {
    return intent;
  }

  public synchronized IntentFilter[] getFilters() {
    return filters;
  }

  public synchronized String[][] getTechLists() {
    return techLists;
  }

  public synchronized Activity getDisabledActivity() {
    return disabledActivity;
  }

  /** Returns last registered callback, or {@code null} if none was set. */
  public synchronized NfcAdapter.CreateNdefMessageCallback getNdefPushMessageCallback() {
    return ndefPushMessageCallback;
  }

  public synchronized NfcAdapter.OnNdefPushCompleteCallback getOnNdefPushCompleteCallback() {
    return onNdefPushCompleteCallback;
  }

  /** Returns last set NDEF message, or throws {@code IllegalStateException} if it was never set. */
  public synchronized NdefMessage getNdefPushMessage() {
    if (!ndefPushMessageSet) {
      throw new IllegalStateException();
    }
    return ndefPushMessage;
  }

  // TODO: use NfcAntennaInfo when minimum supported compile SDK is >= android U
  public synchronized void setNfcAntennaInfo(Object /* NfcAntennaInfo */ nfcAntennaInfo) {
    this.nfcAntennaInfo = (NfcAntennaInfo) nfcAntennaInfo;
  }

  @Resetter
  public static synchronized void reset() {
    hardwareExists = true;
    nfcServiceLost = false;
    NfcAdapterReflector nfcAdapterReflector = reflector(NfcAdapterReflector.class);
    // NfcAdapter starts every test without a service interface, as in a new process.
    nfcAdapterReflector.setService(null);
    nfcAdapterReflector.setIsInitialized(false);
    Map<Context, NfcAdapter> adapters = nfcAdapterReflector.getNfcAdapters();
    if (adapters != null) {
      adapters.clear();
    }
    if (RuntimeEnvironment.getApiLevel() >= Build.VERSION_CODES.Q) {
      nfcAdapterReflector.setHasNfcFeature(false);
      if (RuntimeEnvironment.getApiLevel() <= TIRAMISU) {
        nfcAdapterReflector.setHasBeamFeature(false);
      }
    }
  }

  /** The binder of the NFC service after the process of the service died. */
  private static final class DeadNfcBinder extends Binder {
    @Override
    public IInterface queryLocalInterface(String descriptor) {
      // The service ran in another process.
      return null;
    }

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
        throws RemoteException {
      throw new DeadObjectException();
    }
  }

  @ForType(NfcAdapter.class)
  interface NfcAdapterReflector {
    @Static
    @Accessor("sIsInitialized")
    void setIsInitialized(boolean isInitialized);

    @Static
    @Accessor("sHasNfcFeature")
    void setHasNfcFeature(boolean hasNfcFeature);

    @Static
    @Accessor("sHasBeamFeature")
    void setHasBeamFeature(boolean hasBeamFeature);

    @Static
    @Accessor("sNfcAdapters")
    Map<Context, NfcAdapter> getNfcAdapters();

    @Direct
    @Static
    NfcAdapter getNfcAdapter(Context context);

    @Direct
    @Static
    NfcAdapter getDefaultAdapter(Context context);

    @Static
    @Accessor("sService")
    INfcAdapter getService();

    @Static
    @Accessor("sService")
    void setService(INfcAdapter service);

    @Direct
    boolean isEnabled();

    @Direct
    void enableReaderMode(
        Activity activity, NfcAdapter.ReaderCallback callback, int flags, Bundle extras);

    @Direct
    void disableReaderMode(Activity activity);

    @Direct
    @ClassName("android.nfc.NfcAntennaInfo")
    Object getNfcAntennaInfo();
  }

  @ForType(Tag.class)
  interface TagReflector {
    Tag createMockTag(byte[] id, int[] techList, Bundle[] techListExtras, long cookie);
  }
}
