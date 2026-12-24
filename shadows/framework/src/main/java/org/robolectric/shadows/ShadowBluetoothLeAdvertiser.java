package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.O;

import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.AdvertisingSetCallback;
import android.bluetooth.le.AdvertisingSetParameters;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.bluetooth.le.PeriodicAdvertisingParameters;
import java.util.Map;
import org.robolectric.annotation.Filter;
import org.robolectric.annotation.Filter.Order;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.ReflectorObject;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.ForType;

/** Shadow implementation of {@link BluetoothLeAdvertiser}. */
@Implements(value = BluetoothLeAdvertiser.class, minSdk = O)
public class ShadowBluetoothLeAdvertiser {
  @ReflectorObject protected BluetoothLeAdvertiserReflector bluetoothLeAdvertiserReflector;

  private AdvertiseData lastAdvertiseData;

  /** Returns the count of current ongoing Bluetooth LE advertising requests. */
  public int getAdvertisementRequestCount() {
    return bluetoothLeAdvertiserReflector.getLegacyAdvertisers().size();
  }

  /**
   * Returns the count of current ongoing Bluetooth LE advertising set requests, including the ones
   * backing {@link BluetoothLeAdvertiser#startAdvertising} calls.
   *
   * <p>The count is kept by the fake Bluetooth stack, which counts an advertising set from the time
   * it is started until it is stopped. It doesn't depend on the internal state of {@link
   * BluetoothLeAdvertiser}, and it is shared by all the advertisers, which in practice all come
   * from the default {@link android.bluetooth.BluetoothAdapter}.
   */
  public int getAdvertisingSetRequestCount() {
    return FakeAdvertisingSets.getStartedCount();
  }

  @Filter(order = Order.AFTER)
  protected void startAdvertising(
      AdvertiseSettings settings, AdvertiseData advertiseData, AdvertiseCallback callback) {
    this.lastAdvertiseData = advertiseData;
  }

  @Filter(order = Order.AFTER)
  protected void startAdvertisingSet(
      AdvertisingSetParameters parameters,
      AdvertiseData advertiseData,
      AdvertiseData scanResponse,
      PeriodicAdvertisingParameters periodicParameters,
      AdvertiseData periodicData,
      AdvertisingSetCallback callback) {
    this.lastAdvertiseData = advertiseData;
  }

  public AdvertiseData getLastAdvertisingData() {
    return lastAdvertiseData;
  }

  @ForType(BluetoothLeAdvertiser.class)
  private interface BluetoothLeAdvertiserReflector {
    @Accessor("mLegacyAdvertisers")
    Map<AdvertiseCallback, AdvertisingSetCallback> getLegacyAdvertisers();
  }
}
