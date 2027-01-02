package org.robolectric.integrationtests.sdkcompat

import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Context.VIBRATOR_SERVICE
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.DnsResolver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Vibrator
import android.speech.SpeechRecognizer
import android.view.PixelCopy
import com.google.common.truth.Truth.assertThat
import java.net.InetAddress
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric.buildActivity
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.integrationtests.sdkcompat.MainActivity.CreationSource
import org.robolectric.shadows.ShadowApplication
import org.robolectric.shadows.ShadowDisplay
import org.robolectric.shadows.ShadowDnsResolver
import org.robolectric.testapp.TestActivity

@RunWith(RobolectricTestRunner::class)
class NormalCompatibilityTest {
  private val application = RuntimeEnvironment.getApplication()

  @Test
  fun `Environment SDK is 29`() {
    assertThat(Build.VERSION.SDK_INT).isEqualTo(Build.VERSION_CODES.Q)
  }

  @Test
  fun `Retrieve ShadowApplication from Application succeed`() {
    val shadowApplication: ShadowApplication = Shadows.shadowOf(application)
    assertThat(shadowApplication).isNotNull()
  }

  @Test
  fun `Initialize LocationManager succeed`() {
    val locationManager = application.getSystemService(Context.LOCATION_SERVICE)
    assertThat(locationManager).isNotNull()
  }

  @Test
  fun `Initialize AppOpsManager succeed`() {
    val appOpsManager = application.getSystemService(Context.APP_OPS_SERVICE)
    assertThat(appOpsManager).isNotNull()
  }

  @Test
  fun `Initialize Activity and its shadow succeed`() {
    buildActivity(TestActivity::class.java).use { controller ->
      val activity = controller.setup().get()
      Shadows.shadowOf(activity)
    }
  }

  // These shadows reference framework types newer than this module's SDK. Such a type named in a
  // field or method descriptor is resolved while the shadow is wired up, which would make the
  // whole shadow unloadable here. See https://github.com/robolectric/robolectric/issues/11520
  @Test
  fun `Initialize WifiManager succeed`() {
    val wifiManager = application.getSystemService(Context.WIFI_SERVICE)
    assertThat(wifiManager).isNotNull()
  }

  @Test
  fun `Initialize NsdManager succeed`() {
    val nsdManager = application.getSystemService(Context.NSD_SERVICE)
    assertThat(nsdManager).isNotNull()
  }

  @Test
  fun `DnsResolver query succeeds`() {
    val address = InetAddress.getByAddress(byteArrayOf(192.toByte(), 0, 2, 1))
    ShadowDnsResolver.setAnswer("example.com", listOf(address))
    val answers = mutableListOf<InetAddress>()

    DnsResolver.getInstance()
      .query(
        null,
        "example.com",
        DnsResolver.FLAG_EMPTY,
        { it.run() },
        null,
        object : DnsResolver.Callback<List<InetAddress>> {
          override fun onAnswer(answer: List<InetAddress>, rcode: Int) {
            answers.addAll(answer)
          }

          override fun onError(error: DnsResolver.DnsException) = throw error
        },
      )
    Shadows.shadowOf(Looper.getMainLooper()).idle()

    assertThat(answers).containsExactly(address)
  }

  @Test
  fun `Retrieve remote BluetoothDevice succeed`() {
    val device = BluetoothAdapter.getDefaultAdapter().getRemoteDevice("00:11:22:33:AA:BB")
    assertThat(device).isNotNull()
  }

  @Test
  fun `Initialize TelephonyManager succeed`() {
    val telephonyManager = application.getSystemService(Context.TELEPHONY_SERVICE)
    assertThat(telephonyManager).isNotNull()
  }

  @Test
  fun `Create speech recognizer succeed`() {
    assertThat(SpeechRecognizer.createSpeechRecognizer(application)).isNotNull()
  }

  @Test
  fun `Get default Vibrator succeed`() {
    assertThat(application.getSystemService(VIBRATOR_SERVICE) as Vibrator).isNotNull()
  }

  @Test
  fun `PixelCopy request`() {
    buildActivity(TestActivity::class.java).use { controller ->
      val testActivity = controller.setup().get()
      val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
      val listener = PixelCopy.OnPixelCopyFinishedListener {}
      val srcRect = Rect(0, 0, 100, 100)
      PixelCopy.request(
        testActivity.window,
        srcRect,
        bitmap,
        listener,
        Handler(Looper.getMainLooper()),
      )
    }
  }

  @Test
  fun `TestApp created correctly using AppComponentFactory`() {
    val testApp = RuntimeEnvironment.getApplication()
    check(testApp is TestApp)
    assertThat(testApp.instantiatedWithAppFactory).isTrue()
  }

  @Test
  fun `MainActivity created correctly using AppComponentFactory`() {
    buildActivity(MainActivity::class.java).use { controller ->
      val activity = controller.setup().get()
      assertThat(activity.creationSource).isEqualTo(CreationSource.CUSTOM_CONSTRUCTOR)
    }
  }

  @Test
  @Config(maxSdk = 27)
  fun `MainActivity created correctly using default constructor on api lower than 28`() {
    buildActivity(MainActivity::class.java).use { controller ->
      val activity = controller.setup().get()
      assertThat(activity.creationSource).isEqualTo(CreationSource.DEFAULT_CONSTRUCTOR)
    }
  }

  @Test
  fun `Retrieve PackageInstaller succeed`() {
    val packageInstaller = application.packageManager.packageInstaller
    assertThat(packageInstaller).isNotNull()
  }

  @Test
  fun `Retrieve default Display and its shadow succeed`() {
    val display = ShadowDisplay.getDefaultDisplay()
    val shadowDisplay = Shadows.shadowOf(display)
    shadowDisplay.setName("test")
    assertThat(display.name).isEqualTo("test")
  }
}
