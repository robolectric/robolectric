package android.content;

import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static org.junit.Assert.assertThrows;

import android.annotation.SuppressLint;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

/**
 * Which receivers registered without {@link Context#RECEIVER_EXPORTED} or {@link
 * Context#RECEIVER_NOT_EXPORTED} an app targeting U+ may register.
 */
@SuppressLint("UnspecifiedRegisterReceiverFlag")
@SdkSuppress(minSdkVersion = UPSIDE_DOWN_CAKE)
@Config(minSdk = UPSIDE_DOWN_CAKE)
@RunWith(AndroidJUnit4.class)
public final class ReceiverExportFlagTest {
  private static final String VALIDATE_FLAGS = "robolectric.validateReceiverExportFlags";

  private final Context context = ApplicationProvider.getApplicationContext();
  private final BroadcastReceiver receiver =
      new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {}
      };
  private String originalValidateFlags;

  @Before
  public void setUp() {
    // Robolectric only checks the flags when asked to.
    originalValidateFlags = System.getProperty(VALIDATE_FLAGS);
    System.setProperty(VALIDATE_FLAGS, "true");
  }

  @After
  public void tearDown() {
    if (originalValidateFlags == null) {
      System.clearProperty(VALIDATE_FLAGS);
    } else {
      System.setProperty(VALIDATE_FLAGS, originalValidateFlags);
    }
  }

  @Test
  public void registerReceiver_protectedBroadcastsOnly_needsNoFlag() {
    IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
    filter.addAction(Intent.ACTION_BATTERY_CHANGED);

    context.registerReceiver(receiver, filter);

    context.unregisterReceiver(receiver);
  }

  @Test
  public void registerReceiver_protectedAndOtherBroadcasts_throws() {
    IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
    filter.addAction("org.robolectric.CUSTOM_ACTION");

    assertThrows(SecurityException.class, () -> context.registerReceiver(receiver, filter));
  }

  @Test
  public void registerReceiver_noActions_needsNoFlag() {
    context.registerReceiver(receiver, new IntentFilter());

    context.unregisterReceiver(receiver);
  }
}
