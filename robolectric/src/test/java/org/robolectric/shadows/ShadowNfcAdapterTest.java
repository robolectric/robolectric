package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static android.os.Build.VERSION_CODES.R;
import static android.os.Build.VERSION_CODES.S;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.reflector.Reflector.reflector;
import static org.robolectric.versioning.VersionCalculator.POST_CINNAMON_BUN;

import android.app.Activity;
import android.app.Application;
import android.content.pm.PackageManager;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.nfc.NfcAntennaInfo;
import android.nfc.NfcManager;
import android.nfc.Tag;
import android.nfc.cardemulation.CardEmulation;
import android.os.Build;
import android.os.Bundle;
import android.os.DeadObjectException;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.Collections;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.reflector.ForType;

@RunWith(AndroidJUnit4.class)
public class ShadowNfcAdapterTest {

  private final Application context = RuntimeEnvironment.getApplication();

  @Before
  public void setUp() throws Exception {
    shadowOf(context.getPackageManager())
        .setSystemFeature(PackageManager.FEATURE_NFC, /* supported= */ true);
  }

  @Test
  public void setNdefPushMessageCallback_shouldUseCallback() {
    final NfcAdapter.CreateNdefMessageCallback callback =
        mock(NfcAdapter.CreateNdefMessageCallback.class);
    final Activity activity = Robolectric.setupActivity(Activity.class);
    final NfcAdapter adapter = NfcAdapter.getDefaultAdapter(activity);

    adapter.setNdefPushMessageCallback(callback, activity);
    assertThat(shadowOf(adapter).getNdefPushMessageCallback()).isSameInstanceAs(callback);
  }

  @Test
  public void setOnNdefPushCompleteCallback_shouldUseCallback() {
    final NfcAdapter.OnNdefPushCompleteCallback callback =
        mock(NfcAdapter.OnNdefPushCompleteCallback.class);
    final Activity activity = Robolectric.setupActivity(Activity.class);
    final NfcAdapter adapter = NfcAdapter.getDefaultAdapter(activity);

    adapter.setOnNdefPushCompleteCallback(callback, activity);
    assertThat(shadowOf(adapter).getOnNdefPushCompleteCallback()).isSameInstanceAs(callback);
  }

  @Test
  public void setOnNdefPushCompleteCallback_throwsOnNullActivity() {
    final NfcAdapter.OnNdefPushCompleteCallback callback =
        mock(NfcAdapter.OnNdefPushCompleteCallback.class);
    final Activity activity = Robolectric.setupActivity(Activity.class);
    final Activity nullActivity = null;
    final NfcAdapter adapter = NfcAdapter.getDefaultAdapter(activity);

    NullPointerException exception =
        assertThrows(
            NullPointerException.class,
            () -> adapter.setOnNdefPushCompleteCallback(callback, nullActivity));
    assertThat(exception).hasMessageThat().contains("activity cannot be null");
  }

  @Test
  public void setOnNdefPushCompleteCallback_throwsOnNullInActivities() {
    final NfcAdapter.OnNdefPushCompleteCallback callback =
        mock(NfcAdapter.OnNdefPushCompleteCallback.class);
    final Activity activity = Robolectric.setupActivity(Activity.class);
    final Activity nullActivity = null;
    final NfcAdapter adapter = NfcAdapter.getDefaultAdapter(activity);

    NullPointerException exception =
        assertThrows(
            NullPointerException.class,
            () -> adapter.setOnNdefPushCompleteCallback(callback, activity, nullActivity));
    assertThat(exception).hasMessageThat().contains("activities cannot contain null");
  }

  @Test
  public void isEnabled_shouldReturnEnabledState() {
    final NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    assertThat(adapter.isEnabled()).isFalse();

    shadowOf(adapter).setEnabled(true);
    assertThat(adapter.isEnabled()).isTrue();

    shadowOf(adapter).setEnabled(false);
    assertThat(adapter.isEnabled()).isFalse();
  }

  @Test
  @Config(maxSdk = VANILLA_ICE_CREAM)
  public void isEnabled_nfcServiceDead_returnsFalse() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    shadowOf(adapter).setEnabled(true);

    ShadowNfcAdapter.setNfcServiceDead(true);

    assertThat(adapter.isEnabled()).isFalse();
  }

  // Only these releases rethrow the failure of the dead service. The others return false.
  @Test
  @Config(minSdk = BAKLAVA, maxSdk = CINNAMON_BUN)
  public void isEnabled_nfcServiceDead_throwsDeadObjectException() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);

    ShadowNfcAdapter.setNfcServiceDead(true);

    RuntimeException exception = assertThrows(RuntimeException.class, adapter::isEnabled);
    assertThat(exception).hasCauseThat().isInstanceOf(DeadObjectException.class);
  }

  @Test
  @Config(minSdk = POST_CINNAMON_BUN)
  public void isEnabled_nfcServiceDeadPostCinnamonBun_returnsFalse() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    shadowOf(adapter).setEnabled(true);

    ShadowNfcAdapter.setNfcServiceDead(true);

    assertThat(adapter.isEnabled()).isFalse();
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE, maxSdk = VANILLA_ICE_CREAM)
  public void isEnabled_nfcServiceDeadAndAdapterSetUpFailed_throwsNullPointerException() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    ShadowNfcAdapter.setNfcServiceDead(true);

    failToSetUpNfcAdapter();

    assertThrows(NullPointerException.class, adapter::isEnabled);
  }

  @Test
  public void isEnabled_nfcServiceBackAlive_returnsEnabledState() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    shadowOf(adapter).setEnabled(true);
    ShadowNfcAdapter.setNfcServiceDead(true);

    ShadowNfcAdapter.setNfcServiceDead(false);

    assertThat(adapter.isEnabled()).isTrue();
  }

  // Only these releases rethrow the failure of the dead service.
  @Test
  @Config(minSdk = BAKLAVA, maxSdk = CINNAMON_BUN)
  public void cardEmulationGetInstance_nfcServiceDead_throwsDeadObjectException() {
    shadowOf(context.getPackageManager())
        .setSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION, /* supported= */ true);
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);

    ShadowNfcAdapter.setNfcServiceDead(true);

    RuntimeException exception =
        assertThrows(RuntimeException.class, () -> CardEmulation.getInstance(adapter));
    assertThat(exception).hasCauseThat().isInstanceOf(DeadObjectException.class);
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE, maxSdk = VANILLA_ICE_CREAM)
  public void cardEmulationGetInstance_nfcServiceBackAfterAdapterSetUpFailed_throwsNpe() {
    shadowOf(context.getPackageManager())
        .setSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION, /* supported= */ true);
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    ShadowNfcAdapter.setNfcServiceDead(true);
    failToSetUpNfcAdapter();

    ShadowNfcAdapter.setNfcServiceDead(false);

    assertThrows(NullPointerException.class, () -> CardEmulation.getInstance(adapter));
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.Q)
  public void isSecureNfcSupported_shouldReturnSupportedState() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    assertThat(adapter.isSecureNfcSupported()).isFalse();

    shadowOf(adapter).setSecureNfcSupported(true);
    assertThat(adapter.isSecureNfcSupported()).isTrue();

    shadowOf(adapter).setSecureNfcSupported(false);
    assertThat(adapter.isSecureNfcSupported()).isFalse();
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.Q)
  public void isSecureNfcEnabled_shouldReturnEnabledState() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    assertThat(adapter.isSecureNfcEnabled()).isFalse();

    adapter.enableSecureNfc(true);
    assertThat(adapter.isSecureNfcEnabled()).isTrue();

    adapter.enableSecureNfc(false);
    assertThat(adapter.isSecureNfcEnabled()).isFalse();
  }

  @Test
  public void getNfcAdapter_returnsNonNull() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);

    assertThat(adapter).isNotNull();

    // This is checked twice to prevent a regression where attempting to acquire the
    // `getDefaultAdapter` twice in a test would cause a `null` value to be returned on UDC+.
    NfcAdapter adapterAgain = NfcAdapter.getDefaultAdapter(context);

    assertThat(adapterAgain).isNotNull();
  }

  @Test
  public void getNfcAdapter_hardwareExists_returnsNonNull() {
    ShadowNfcAdapter.setNfcHardwareExists(true);

    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);

    assertThat(adapter).isNotNull();
  }

  @Test
  public void getNfcAdapter_hardwareDoesNotExist_returnsNull() {
    ShadowNfcAdapter.setNfcHardwareExists(false);

    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);

    assertThat(adapter).isNull();
  }

  @Test
  public void getNfcAdapter_nfcServiceDead_returnsNull() {
    ShadowNfcAdapter.setNfcServiceDead(true);

    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);

    assertThat(adapter).isNull();
  }

  @Test
  @Config(maxSdk = R)
  public void getNfcAdapter_nfcServiceDeadAfterAdapterSetUp_returnsAdapter() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    ShadowNfcAdapter.setNfcServiceDead(true);

    NfcAdapter adapterAgain = NfcAdapter.getDefaultAdapter(context);

    assertThat(adapterAgain).isSameInstanceAs(adapter);
  }

  @Test
  @Config(minSdk = S)
  public void getNfcAdapter_nfcServiceDeadAfterAdapterSetUp_returnsNull() {
    NfcAdapter unused = NfcAdapter.getDefaultAdapter(context);
    ShadowNfcAdapter.setNfcServiceDead(true);

    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);

    assertThat(adapter).isNull();
  }

  // Before V, a context that looks up its adapter while the NFC service is dead can stay without
  // one.
  @Test
  @Config(minSdk = VANILLA_ICE_CREAM)
  public void getNfcAdapter_nfcServiceBackAlive_returnsNonNull() {
    ShadowNfcAdapter.setNfcServiceDead(true);
    NfcAdapter unused = NfcAdapter.getDefaultAdapter(context);

    ShadowNfcAdapter.setNfcServiceDead(false);

    assertThat(NfcAdapter.getDefaultAdapter(context)).isNotNull();
  }

  @Test
  public void reset_clearsNfcService() {
    NfcAdapter unused = NfcAdapter.getDefaultAdapter(context);

    ShadowNfcAdapter.reset();

    // As in a new process, so that setNfcServiceDead doesn't depend on the tests that ran before.
    Object nfcService = ReflectionHelpers.getStaticField(NfcAdapter.class, "sService");
    assertThat(nfcService).isNull();
  }

  @Test
  public void setNdefPushMessage_setsNullMessage() {
    final Activity activity = Robolectric.setupActivity(Activity.class);
    final NfcAdapter adapter = NfcAdapter.getDefaultAdapter(activity);

    adapter.setNdefPushMessage(null, activity);

    assertThat(shadowOf(adapter).getNdefPushMessage()).isNull();
  }

  @Test
  public void setNdefPushMessage_setsNonNullMessage() {
    final Activity activity = Robolectric.setupActivity(Activity.class);
    final NfcAdapter adapter = NfcAdapter.getDefaultAdapter(activity);
    final NdefMessage message =
        new NdefMessage(new NdefRecord[] {new NdefRecord(NdefRecord.TNF_EMPTY, null, null, null)});

    adapter.setNdefPushMessage(message, activity);

    assertThat(shadowOf(adapter).getNdefPushMessage()).isSameInstanceAs(message);
  }

  @Test
  public void getNdefPushMessage_messageNotSet_throwsIllegalStateException() {
    final Activity activity = Robolectric.setupActivity(Activity.class);
    final NfcAdapter adapter = NfcAdapter.getDefaultAdapter(activity);

    assertThrows(IllegalStateException.class, () -> shadowOf(adapter).getNdefPushMessage());
  }

  @Test
  public void isInReaderMode_beforeEnableReaderMode_shouldReturnFalse() {
    final Activity activity = Robolectric.setupActivity(Activity.class);

    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(activity);
    assertThat(shadowOf(adapter).isInReaderMode()).isFalse();
  }

  @Test
  public void isInReaderMode_afterEnableReaderMode_shouldReturnTrue() {
    final Activity activity = Robolectric.setupActivity(Activity.class);
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(activity);
    NfcAdapter.ReaderCallback callback = mock(NfcAdapter.ReaderCallback.class);
    adapter.enableReaderMode(
        activity,
        callback,
        NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
        /* extras= */ null);

    assertThat(shadowOf(adapter).isInReaderMode()).isTrue();
  }

  @Test
  public void isInReaderMode_afterDisableReaderMode_shouldReturnFalse() {
    final Activity activity = Robolectric.setupActivity(Activity.class);
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(activity);
    NfcAdapter.ReaderCallback callback = mock(NfcAdapter.ReaderCallback.class);
    adapter.enableReaderMode(
        activity,
        callback,
        NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
        /* extras= */ null);
    adapter.disableReaderMode(activity);

    assertThat(shadowOf(adapter).isInReaderMode()).isFalse();
  }

  @Test
  public void getReaderModeExtras_beforeEnableReaderMode_shouldReturnNull() {
    final Activity activity = Robolectric.setupActivity(Activity.class);
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(activity);

    assertThat(shadowOf(adapter).getReaderModeExtras()).isNull();
  }

  @Test
  public void getReaderModeExtras_afterEnableReaderMode_shouldReturnExtras() {
    final Activity activity = Robolectric.setupActivity(Activity.class);
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(activity);
    NfcAdapter.ReaderCallback callback = mock(NfcAdapter.ReaderCallback.class);
    Bundle extras = new Bundle();
    extras.putByteArray("test", new byte[] {0x01, 0x02});
    adapter.enableReaderMode(
        activity,
        callback,
        NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
        extras);

    assertThat(shadowOf(adapter).getReaderModeExtras()).isEqualTo(extras);
  }

  @Test
  public void getReaderModeExtras_afterDisableReaderMode_shouldReturnNull() {
    final Activity activity = Robolectric.setupActivity(Activity.class);
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(activity);
    NfcAdapter.ReaderCallback callback = mock(NfcAdapter.ReaderCallback.class);
    Bundle extras = new Bundle();
    extras.putByteArray("test", new byte[] {0x01, 0x02});
    adapter.enableReaderMode(
        activity,
        callback,
        NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
        extras);
    adapter.disableReaderMode(activity);

    assertThat(shadowOf(adapter).getReaderModeExtras()).isNull();
  }

  @Test
  @Config(minSdk = BAKLAVA, maxSdk = CINNAMON_BUN)
  public void enableReaderMode_nfcServiceDead_throwsDeadObjectException() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    Activity activity = Robolectric.setupActivity(Activity.class);
    NfcAdapter.ReaderCallback callback = mock(NfcAdapter.ReaderCallback.class);

    ShadowNfcAdapter.setNfcServiceDead(true);

    RuntimeException exception =
        assertThrows(
            RuntimeException.class,
            () -> adapter.enableReaderMode(activity, callback, NfcAdapter.FLAG_READER_NFC_A, null));
    assertThat(exception).hasCauseThat().isInstanceOf(DeadObjectException.class);
    assertThat(shadowOf(adapter).isInReaderMode()).isFalse();
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE, maxSdk = VANILLA_ICE_CREAM)
  public void enableReaderMode_nfcServiceDeadAndAdapterSetUpFailed_throwsNullPointerException() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    Activity activity = Robolectric.setupActivity(Activity.class);
    NfcAdapter.ReaderCallback callback = mock(NfcAdapter.ReaderCallback.class);
    ShadowNfcAdapter.setNfcServiceDead(true);

    failToSetUpNfcAdapter();

    assertThrows(
        NullPointerException.class,
        () -> adapter.enableReaderMode(activity, callback, NfcAdapter.FLAG_READER_NFC_A, null));
  }

  @Test
  public void enableReaderMode_nfcServiceBackAlive_enablesReaderMode() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    Activity activity = Robolectric.setupActivity(Activity.class);
    NfcAdapter.ReaderCallback callback = mock(NfcAdapter.ReaderCallback.class);
    ShadowNfcAdapter.setNfcServiceDead(true);

    ShadowNfcAdapter.setNfcServiceDead(false);
    adapter.enableReaderMode(activity, callback, NfcAdapter.FLAG_READER_NFC_A, null);

    assertThat(shadowOf(adapter).isInReaderMode()).isTrue();
  }

  @Test
  @Config(minSdk = BAKLAVA, maxSdk = CINNAMON_BUN)
  public void disableReaderMode_nfcServiceDead_throwsDeadObjectException() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    Activity activity = Robolectric.setupActivity(Activity.class);
    NfcAdapter.ReaderCallback callback = mock(NfcAdapter.ReaderCallback.class);
    adapter.enableReaderMode(activity, callback, NfcAdapter.FLAG_READER_NFC_A, null);

    ShadowNfcAdapter.setNfcServiceDead(true);

    RuntimeException exception =
        assertThrows(RuntimeException.class, () -> adapter.disableReaderMode(activity));
    assertThat(exception).hasCauseThat().isInstanceOf(DeadObjectException.class);
    assertThat(shadowOf(adapter).isInReaderMode()).isTrue();
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE, maxSdk = VANILLA_ICE_CREAM)
  public void disableReaderMode_nfcServiceDeadAndAdapterSetUpFailed_throwsNullPointerException() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    Activity activity = Robolectric.setupActivity(Activity.class);
    NfcAdapter.ReaderCallback callback = mock(NfcAdapter.ReaderCallback.class);
    adapter.enableReaderMode(activity, callback, NfcAdapter.FLAG_READER_NFC_A, null);
    ShadowNfcAdapter.setNfcServiceDead(true);

    failToSetUpNfcAdapter();

    assertThrows(NullPointerException.class, () -> adapter.disableReaderMode(activity));
  }

  @Test
  public void disableReaderMode_nfcServiceBackAlive_disablesReaderMode() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    Activity activity = Robolectric.setupActivity(Activity.class);
    NfcAdapter.ReaderCallback callback = mock(NfcAdapter.ReaderCallback.class);
    adapter.enableReaderMode(activity, callback, NfcAdapter.FLAG_READER_NFC_A, null);
    ShadowNfcAdapter.setNfcServiceDead(true);

    ShadowNfcAdapter.setNfcServiceDead(false);
    adapter.disableReaderMode(activity);

    assertThat(shadowOf(adapter).isInReaderMode()).isFalse();
  }

  @Test
  public void dispatchTagDiscovered_shouldDispatchTagToCallback() {
    final Activity activity = Robolectric.setupActivity(Activity.class);
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(activity);
    NfcAdapter.ReaderCallback callback = mock(NfcAdapter.ReaderCallback.class);
    adapter.enableReaderMode(
        activity,
        callback,
        NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
        /* extras= */ null);
    Tag tag = ShadowNfcAdapter.createMockTag();
    shadowOf(adapter).dispatchTagDiscovered(tag);

    verify(callback).onTagDiscovered(same(tag));
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
  public void getNfcAntennaInfo_noneSet_returnsNull() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);

    assertThat(adapter.getNfcAntennaInfo()).isNull();
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
  public void getNfcAntennaInfo_returnsSetInfo() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    NfcAntennaInfo info = new NfcAntennaInfo(0, 0, false, Collections.emptyList());
    shadowOf(adapter).setNfcAntennaInfo(info);

    assertThat(adapter.getNfcAntennaInfo()).isEqualTo(info);
  }

  @Test
  @Config(minSdk = BAKLAVA, maxSdk = CINNAMON_BUN)
  public void getNfcAntennaInfo_nfcServiceDead_throwsDeadObjectException() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    NfcAntennaInfo info = new NfcAntennaInfo(0, 0, false, Collections.emptyList());
    shadowOf(adapter).setNfcAntennaInfo(info);

    ShadowNfcAdapter.setNfcServiceDead(true);

    RuntimeException exception = assertThrows(RuntimeException.class, adapter::getNfcAntennaInfo);
    assertThat(exception).hasCauseThat().isInstanceOf(DeadObjectException.class);
  }

  @Test
  @Config(minSdk = POST_CINNAMON_BUN)
  public void getNfcAntennaInfo_nfcServiceDeadPostCinnamonBun_returnsNull() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    NfcAntennaInfo info = new NfcAntennaInfo(0, 0, false, Collections.emptyList());
    shadowOf(adapter).setNfcAntennaInfo(info);

    ShadowNfcAdapter.setNfcServiceDead(true);

    assertThat(adapter.getNfcAntennaInfo()).isNull();
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE, maxSdk = VANILLA_ICE_CREAM)
  public void getNfcAntennaInfo_nfcServiceDeadAndAdapterSetUpFailed_throwsNullPointerException() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    ShadowNfcAdapter.setNfcServiceDead(true);

    failToSetUpNfcAdapter();

    assertThrows(NullPointerException.class, adapter::getNfcAntennaInfo);
  }

  @Test
  @Config(minSdk = UPSIDE_DOWN_CAKE)
  public void getNfcAntennaInfo_nfcServiceBackAlive_returnsSetInfo() {
    NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    NfcAntennaInfo info = new NfcAntennaInfo(0, 0, false, Collections.emptyList());
    shadowOf(adapter).setNfcAntennaInfo(info);
    ShadowNfcAdapter.setNfcServiceDead(true);

    ShadowNfcAdapter.setNfcServiceDead(false);

    assertThat(adapter.getNfcAntennaInfo()).isEqualTo(info);
  }

  @Test
  @Config(minSdk = VANILLA_ICE_CREAM)
  public void isObserveModeSupported_shouldReturnSupportedState() {
    final NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    final NfcAdapterVReflector adapterReflector = reflector(NfcAdapterVReflector.class, adapter);
    assertThat(adapterReflector.isObserveModeSupported()).isFalse();

    shadowOf(adapter).setObserveModeSupported(true);
    assertThat(adapterReflector.isObserveModeSupported()).isTrue();

    shadowOf(adapter).setObserveModeSupported(false);
    assertThat(adapterReflector.isObserveModeSupported()).isFalse();
  }

  @Test
  @Config(minSdk = VANILLA_ICE_CREAM)
  public void isObserveModeEnabled_shouldReturnEnabledState() {
    final NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    final NfcAdapterVReflector adapterReflector = reflector(NfcAdapterVReflector.class, adapter);
    shadowOf(adapter).setObserveModeSupported(true);
    assertThat(adapterReflector.isObserveModeEnabled()).isFalse();

    adapterReflector.setObserveModeEnabled(true);
    assertThat(adapterReflector.isObserveModeEnabled()).isTrue();

    adapterReflector.setObserveModeEnabled(false);
    assertThat(adapterReflector.isObserveModeEnabled()).isFalse();
  }

  @Test
  @Config(minSdk = VANILLA_ICE_CREAM)
  public void setObserveModeEnabled_notSupported_doesNothing() {
    final NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
    final NfcAdapterVReflector adapterReflector = reflector(NfcAdapterVReflector.class, adapter);
    shadowOf(adapter).setObserveModeSupported(false);
    assertThat(adapterReflector.isObserveModeEnabled()).isFalse();

    adapterReflector.setObserveModeEnabled(true);
    assertThat(adapterReflector.isObserveModeEnabled()).isFalse();
  }

  /**
   * Makes {@link NfcAdapter} drop its service interface, as it does from U when it fails to set
   * itself up again while the NFC service is dead.
   */
  private void failToSetUpNfcAdapter() {
    // Without the NFC service, NfcAdapter forgets that it was set up.
    assertThat(NfcAdapter.getDefaultAdapter(context)).isNull();
    // A context that has no NfcManager yet makes NfcAdapter set itself up again.
    NfcManager nfcManager =
        context.createDeviceProtectedStorageContext().getSystemService(NfcManager.class);
    assertThat(nfcManager.getDefaultAdapter()).isNull();
  }

  // TODO: delete when this test compiles against V sdk
  @ForType(NfcAdapter.class)
  interface NfcAdapterVReflector {
    boolean isObserveModeSupported();

    boolean isObserveModeEnabled();

    void setObserveModeEnabled(boolean enabled);
  }
}
