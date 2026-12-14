package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.bluetooth.IBluetoothGattServerCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertisingSetCallback;
import android.bluetooth.le.AdvertisingSetParameters;
import android.bluetooth.le.IAdvertisingSetCallback;
import android.bluetooth.le.PeriodicAdvertisingParameters;
import android.content.AttributionSource;
import android.os.IInterface;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.BluetoothGattProxyDelegate.IAdvertisingSetCallbackReflectorPostB;
import org.robolectric.shadows.BluetoothGattProxyDelegate.IAdvertisingSetCallbackReflectorV;
import org.robolectric.util.ReflectionHelpers;

/** Delegating proxy for the IBluetoothAdvertise system service */
@SuppressWarnings("unused") // methods called via reflection
class BluetoothAdvertiseProxyDelegate {

  private BluetoothAdvertiseProxyDelegate() {}

  /**
   * Creates a fake/stub implementation of the IBluetoothAdvertise system service for the current
   * API level.
   *
   * <p>It is recommended to cache the result
   */
  static /* IBluetoothAdvertise */ Object createBluetoothAdvertiseProxy() {
    try {
      return ReflectionHelpers.createDelegatingProxy(
          Class.forName("android.bluetooth.IBluetoothAdvertise"),
          new BluetoothAdvertiseProxyDelegate());
    } catch (ClassNotFoundException e) {
      throw new RuntimeException(e);
    }
  }

  public void startAdvertisingSet(
      AdvertisingSetParameters parameters,
      AdvertiseData advertiseData,
      AdvertiseData scanResponse,
      PeriodicAdvertisingParameters periodicParameters,
      AdvertiseData periodicData,
      int duration,
      int maxExtAdvEvents,
      int gattServerIf,
      IAdvertisingSetCallback callback,
      AttributionSource attributionSource) {

    int advertiserId = FakeAdvertisingSets.start(callback);
    if (RuntimeEnvironment.getApiLevel() >= CINNAMON_BUN) {
      reflector(IAdvertisingSetCallbackReflectorPostB.class, callback)
          .onAdvertisingSetStarted(
              advertiserId, parameters.getTxPowerLevel(), AdvertisingSetCallback.ADVERTISE_SUCCESS);
    } else {
      reflector(IAdvertisingSetCallbackReflectorV.class, callback)
          .onAdvertisingSetStarted(
              FakeAdvertisingSets.createServiceBinder((IInterface) createBluetoothAdvertiseProxy()),
              advertiserId,
              parameters.getTxPowerLevel(),
              AdvertisingSetCallback.ADVERTISE_SUCCESS);
    }
  }

  public void startAdvertisingSet(
      AdvertisingSetParameters parameters,
      AdvertiseData advertiseData,
      AdvertiseData scanResponse,
      PeriodicAdvertisingParameters periodicParameters,
      AdvertiseData periodicData,
      int duration,
      int maxExtAdvEvents,
      IBluetoothGattServerCallback gattServerCallback, // new in post-Baklava, ignored
      IAdvertisingSetCallback callback,
      AttributionSource attributionSource) {
    startAdvertisingSet(
        parameters,
        advertiseData,
        scanResponse,
        periodicParameters,
        periodicData,
        duration,
        maxExtAdvEvents,
        0,
        callback,
        attributionSource);
  }

  public void stopAdvertisingSet(
      IAdvertisingSetCallback callback, AttributionSource attributionSource) {
    FakeAdvertisingSets.stopAndReport(callback);
  }

  public void setAdvertisingData(
      int advertiserId, AdvertiseData data, AttributionSource attributionSource) {
    FakeAdvertisingSets.setAdvertisingData(advertiserId);
  }

  public void getOwnAddress(int advertiserId, AttributionSource attributionSource) {
    FakeAdvertisingSets.getOwnAddress(advertiserId);
  }
}
