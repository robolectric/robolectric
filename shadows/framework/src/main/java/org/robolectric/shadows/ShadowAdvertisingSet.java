package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.O;

import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertisingSet;
import com.google.common.collect.Iterables;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nullable;
import org.robolectric.annotation.Filter;
import org.robolectric.annotation.Filter.Order;
import org.robolectric.annotation.Implements;

/**
 * Records the data set on an {@link AdvertisingSet} after it was started, so tests can check what
 * an app is advertising.
 */
@Implements(value = AdvertisingSet.class, minSdk = O)
public class ShadowAdvertisingSet {

  private final List<AdvertiseData> advertisingDataHistory = new ArrayList<>();

  @Filter(order = Order.AFTER)
  protected void setAdvertisingData(AdvertiseData advertiseData) {
    advertisingDataHistory.add(advertiseData);
  }

  /**
   * Returns the data passed to the most recent {@link AdvertisingSet#setAdvertisingData} call, or
   * {@code null} if it has not been called.
   */
  @Nullable
  public AdvertiseData getLastAdvertisingData() {
    return Iterables.getLast(advertisingDataHistory, /* defaultValue= */ null);
  }

  /**
   * Returns the data passed to every {@link AdvertisingSet#setAdvertisingData} call, oldest first.
   */
  public List<AdvertiseData> getAdvertisingDataHistory() {
    return Collections.unmodifiableList(new ArrayList<>(advertisingDataHistory));
  }
}
