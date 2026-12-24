package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.O;
import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.shadows.ShadowLooper.idleMainLooper;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertisingSet;
import android.bluetooth.le.AdvertisingSetCallback;
import android.bluetooth.le.AdvertisingSetParameters;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.os.ParcelUuid;
import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Unit tests for {@link ShadowAdvertisingSet} and the fake advertising set callbacks. */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = O)
public final class ShadowAdvertisingSetTest {

  private static final String ADDRESS = "00:11:22:33:AA:BB";
  private static final AdvertiseData ADVERTISE_DATA_1 =
      new AdvertiseData.Builder()
          .addServiceUuid(ParcelUuid.fromString("00000000-0000-0000-0000-0000000000A1"))
          .build();
  private static final AdvertiseData ADVERTISE_DATA_2 =
      new AdvertiseData.Builder()
          .addServiceUuid(ParcelUuid.fromString("00000000-0000-0000-0000-0000000000A2"))
          .build();

  private BluetoothAdapter adapter;
  private BluetoothLeAdvertiser advertiser;

  @Before
  public void setUp() {
    adapter = BluetoothAdapter.getDefaultAdapter();
    shadowOf(adapter).setState(BluetoothAdapter.STATE_ON);
    shadowOf(adapter).setAddress(ADDRESS);
    advertiser = adapter.getBluetoothLeAdvertiser();
  }

  @Test
  public void getLastAdvertisingData_neverSet_returnsNull() {
    AdvertisingSet advertisingSet = startAdvertisingSet().advertisingSet;

    assertThat(shadowOf(advertisingSet).getLastAdvertisingData()).isNull();
    assertThat(shadowOf(advertisingSet).getAdvertisingDataHistory()).isEmpty();
  }

  @Test
  public void setAdvertisingData_recordsDataAndReportsSuccess() {
    RecordingCallback callback = startAdvertisingSet();

    callback.advertisingSet.setAdvertisingData(ADVERTISE_DATA_1);
    idleMainLooper();

    assertThat(shadowOf(callback.advertisingSet).getLastAdvertisingData())
        .isEqualTo(ADVERTISE_DATA_1);
    assertThat(callback.advertisingDataSetStatuses)
        .containsExactly(AdvertisingSetCallback.ADVERTISE_SUCCESS);
  }

  @Test
  public void setAdvertisingData_calledTwice_recordsHistoryInOrder() {
    AdvertisingSet advertisingSet = startAdvertisingSet().advertisingSet;

    advertisingSet.setAdvertisingData(ADVERTISE_DATA_1);
    advertisingSet.setAdvertisingData(ADVERTISE_DATA_2);

    assertThat(shadowOf(advertisingSet).getLastAdvertisingData()).isEqualTo(ADVERTISE_DATA_2);
    assertThat(shadowOf(advertisingSet).getAdvertisingDataHistory())
        .containsExactly(ADVERTISE_DATA_1, ADVERTISE_DATA_2)
        .inOrder();
  }

  @Test
  public void getOwnAddress_reportsAdapterAddress() {
    RecordingCallback callback = startAdvertisingSet();

    callback.advertisingSet.getOwnAddress();
    idleMainLooper();

    assertThat(callback.ownAddresses).containsExactly(ADDRESS);
    assertThat(callback.ownAddressTypes).containsExactly(BluetoothDevice.ADDRESS_TYPE_PUBLIC);
  }

  @Test
  public void getOwnAddress_twoSets_reportsOnlyToRequestingSet() {
    RecordingCallback first = startAdvertisingSet();
    RecordingCallback second = startAdvertisingSet();

    second.advertisingSet.getOwnAddress();
    idleMainLooper();

    assertThat(first.ownAddresses).isEmpty();
    assertThat(second.ownAddresses).containsExactly(ADDRESS);
  }

  @Test
  public void getOwnAddress_afterStop_reportsNothing() {
    RecordingCallback callback = startAdvertisingSet();
    advertiser.stopAdvertisingSet(callback);
    idleMainLooper();

    callback.advertisingSet.getOwnAddress();
    idleMainLooper();

    assertThat(callback.ownAddresses).isEmpty();
  }

  private RecordingCallback startAdvertisingSet() {
    RecordingCallback callback = new RecordingCallback();
    advertiser.startAdvertisingSet(
        new AdvertisingSetParameters.Builder().setLegacyMode(true).build(),
        new AdvertiseData.Builder().build(),
        /* scanResponse= */ null,
        /* periodicParameters= */ null,
        /* periodicData= */ null,
        callback);
    idleMainLooper();
    assertThat(callback.advertisingSet).isNotNull();
    return callback;
  }

  private static final class RecordingCallback extends AdvertisingSetCallback {
    AdvertisingSet advertisingSet;
    final List<Integer> advertisingDataSetStatuses = new ArrayList<>();
    final List<String> ownAddresses = new ArrayList<>();
    final List<Integer> ownAddressTypes = new ArrayList<>();

    @Override
    public void onAdvertisingSetStarted(AdvertisingSet set, int txPower, int status) {
      advertisingSet = set;
    }

    @Override
    public void onAdvertisingDataSet(AdvertisingSet set, int status) {
      advertisingDataSetStatuses.add(status);
    }

    @Override
    public void onOwnAddressRead(AdvertisingSet set, int addressType, String address) {
      ownAddressTypes.add(addressType);
      ownAddresses.add(address);
    }
  }
}
