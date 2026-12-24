package org.robolectric.shadows;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.le.AdvertisingSetCallback;
import android.bluetooth.le.IAdvertisingSetCallback;
import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.RemoteException;
import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Tracks the advertising sets started through the fake Bluetooth advertising services, so that
 * later calls for an advertiser ID can be answered on that set's callback.
 *
 * <p>The state is static because, depending on the SDK, an advertising set and the advertiser that
 * started it can get the Bluetooth service from different fake instances.
 */
final class FakeAdvertisingSets {

  /** Returned by {@link #stop} when the callback doesn't belong to a started advertising set. */
  static final int UNKNOWN_ADVERTISER_ID = -1;

  @GuardedBy("FakeAdvertisingSets.class")
  private static final Map<Integer, IAdvertisingSetCallback> callbacks = new HashMap<>();

  private static final AtomicInteger nextAdvertiserId = new AtomicInteger();

  private FakeAdvertisingSets() {}

  static synchronized void reset() {
    callbacks.clear();
    nextAdvertiserId.set(0);
  }

  /** Registers a newly started advertising set and returns its advertiser ID. */
  static synchronized int start(IAdvertisingSetCallback callback) {
    int advertiserId = nextAdvertiserId.getAndIncrement();
    callbacks.put(advertiserId, callback);
    return advertiserId;
  }

  /**
   * Forgets the advertising set using {@code callback} and returns its advertiser ID, or {@link
   * #UNKNOWN_ADVERTISER_ID} if no started set uses it.
   */
  static synchronized int stop(IAdvertisingSetCallback callback) {
    for (Map.Entry<Integer, IAdvertisingSetCallback> entry : callbacks.entrySet()) {
      if (Objects.equals(entry.getValue(), callback)) {
        callbacks.remove(entry.getKey());
        return entry.getKey();
      }
    }
    return UNKNOWN_ADVERTISER_ID;
  }

  /** Returns the number of advertising sets that were started and not stopped yet. */
  static synchronized int getStartedCount() {
    return callbacks.size();
  }

  /** Reports that the advertising set was stopped, if it was started. */
  static void stopAndReport(IAdvertisingSetCallback callback) {
    int advertiserId = stop(callback);
    if (advertiserId == UNKNOWN_ADVERTISER_ID) {
      return;
    }
    try {
      callback.onAdvertisingSetStopped(advertiserId);
    } catch (RemoteException e) {
      throw new AssertionError(e);
    }
  }

  /** Reports that the advertising data was set, as the Bluetooth stack does. */
  static void setAdvertisingData(int advertiserId) {
    IAdvertisingSetCallback callback = getCallback(advertiserId);
    if (callback == null) {
      return;
    }
    try {
      callback.onAdvertisingDataSet(advertiserId, AdvertisingSetCallback.ADVERTISE_SUCCESS);
    } catch (RemoteException e) {
      throw new AssertionError(e);
    }
  }

  /**
   * Reports the advertising set's own address, using the address set with {@link
   * ShadowBluetoothAdapter#setAddress}.
   */
  static void getOwnAddress(int advertiserId) {
    IAdvertisingSetCallback callback = getCallback(advertiserId);
    if (callback == null) {
      return;
    }
    try {
      callback.onOwnAddressRead(
          advertiserId,
          BluetoothDevice.ADDRESS_TYPE_PUBLIC,
          BluetoothAdapter.getDefaultAdapter().getAddress());
    } catch (RemoteException e) {
      throw new AssertionError(e);
    }
  }

  /**
   * Returns a binder for {@code service}. On SDKs where onAdvertisingSetStarted takes the
   * advertising service's binder, the resulting AdvertisingSet sends its calls to {@code service}.
   */
  static IBinder createServiceBinder(IInterface service) {
    return new Binder() {
      @Override
      public IInterface queryLocalInterface(String descriptor) {
        return service;
      }
    };
  }

  private static synchronized IAdvertisingSetCallback getCallback(int advertiserId) {
    return callbacks.get(advertiserId);
  }
}
