package org.robolectric.shadows;

import android.os.Build;
import com.google.common.net.InetAddresses;
import java.net.InetAddress;
import libcore.net.InetAddressUtils;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/** Shadow InetAddressUtils class that doesn't use native Libcore function. */
@Implements(value = InetAddressUtils.class, minSdk = Build.VERSION_CODES.Q, isInAndroidSdk = false)
public class ShadowInetAddressUtils {
  @Implementation
  protected static InetAddress parseNumericAddressNoThrow(String address) {
    // InetAddress.getByName would look up anything that is not an address as a host name.
    if (address == null) {
      return null;
    }
    try {
      return InetAddresses.forString(address);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
