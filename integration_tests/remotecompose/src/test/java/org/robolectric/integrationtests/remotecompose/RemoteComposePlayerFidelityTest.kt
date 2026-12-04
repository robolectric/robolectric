@file:Suppress("RestrictedApiAndroidX")
@file:OptIn(ExperimentalRemoteCreationComposeApi::class)

package org.robolectric.integrationtests.remotecompose

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.HardwareRenderer
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.hardware.Sensor
import android.hardware.SensorManager
import android.media.ImageReader
import android.os.Build.VERSION_CODES
import android.os.Bundle
import android.os.Looper.getMainLooper
import android.os.SystemClock
import android.view.View
import android.view.View.MeasureSpec
import android.view.Window
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import androidx.compose.remote.core.RemoteClock
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.operations.Theme
import androidx.compose.remote.core.operations.paint.PaintBundle
import androidx.compose.remote.creation.CreationDisplayInfo
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.RemotePath
import androidx.compose.remote.creation.compose.ExperimentalRemoteCreationComposeApi
import androidx.compose.remote.creation.compose.action.hostAction
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteCanvas
import androidx.compose.remote.creation.compose.layout.RemoteOffset
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteBlurEffect
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.remote.creation.compose.modifier.contentDescription
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.graphicsLayer
import androidx.compose.remote.creation.compose.modifier.semantics
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.text.RemoteFontFamily
import androidx.compose.remote.creation.compose.text.RemoteFontVariation
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.creation.profile.RcPlatformProfiles
import androidx.compose.remote.player.core.RemoteDocument
import androidx.compose.remote.player.core.platform.SettingsRetriever
import androidx.compose.remote.player.view.RemoteComposePlayer
import androidx.compose.remote.player.view.platform.SoundSupport
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.SensorBuilder
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSystem
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.shadows.ShadowUiAutomation

/** Playback fidelity tests for AndroidX {@link RemoteComposePlayer} under native graphics. */
@RunWith(AndroidJUnit4::class)
@Config(minSdk = VERSION_CODES.P)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RemoteComposePlayerFidelityTest {

  private val context: Context = ApplicationProvider.getApplicationContext()

  class NoTitleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
      super.onCreate(savedInstanceState)
      requestWindowFeature(Window.FEATURE_NO_TITLE)
    }
  }

  private val robolectricClock =
    object : RemoteClock {
      override fun millis(): Long = SystemClock.uptimeMillis()

      override fun nanoTime(): Long = ShadowSystem.nanoTime()

      override fun getZoneId(): String = RemoteClock.SYSTEM.zoneId

      override fun snapshot(timeMillis: Long?): RemoteClock.TimeSnapshot =
        RemoteClock.SYSTEM.snapshot(timeMillis ?: millis())
    }

  @Test
  @Config(minSdk = VERSION_CODES.S)
  fun hardwareScreenshot_rendersGraphicsLayerBlurAndElevation() = runTest {
    val captured =
      captureSingleRemoteDocument(
        context = context,
        creationDisplayInfo = RemoteCreationDisplayInfo(200, 200, 160),
      ) {
        RemoteBox(modifier = RemoteModifier.fillMaxSize().background(RemoteColor.White)) {
          RemoteBox(
            modifier =
              RemoteModifier.size(100.rdp)
                .graphicsLayer(
                  shadowElevation = 8f.rf,
                  renderEffect = RemoteBlurEffect(12f, 12f),
                )
                .background(RemoteColor.White),
            contentAlignment = RemoteAlignment.Center,
          ) {
            RemoteBox(modifier = RemoteModifier.size(40.rdp).background(RemoteColor.Red))
          }
        }
      }

    Robolectric.buildActivity(NoTitleActivity::class.java).setup().use { controller ->
      val activity = controller.get()
      val player = RemoteComposePlayer(activity)
      player.setDocument(captured.bytes)
      activity.setContentView(player, FrameLayout.LayoutParams(200, 200))
      shadowOf(getMainLooper()).idle()

      val loc = IntArray(2)
      player.getLocationOnScreen(loc)
      val screenshot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
      assertThat(screenshot).isNotNull()

      val center = screenshot!!.getPixel(loc[0] + 50, loc[1] + 50)
      assertThat(AndroidColor.red(center)).isGreaterThan(180)
      assertThat(AndroidColor.green(center)).isLessThan(120)

      // Blurred red halo just outside the inner 40x40 square.
      val blurHalo = screenshot.getPixel(loc[0] + 72, loc[1] + 50)
      assertThat(AndroidColor.red(blurHalo)).isGreaterThan(AndroidColor.green(blurHalo) + 10)
      assertThat(AndroidColor.green(blurHalo)).isGreaterThan(80)

      // Gray elevation drop shadow just outside the 100x100 layer.
      val shadowEdge = screenshot.getPixel(loc[0] + 102, loc[1] + 50)
      assertThat(AndroidColor.red(shadowEdge)).isLessThan(252)
      assertThat(AndroidColor.red(shadowEdge)).isEqualTo(AndroidColor.green(shadowEdge))

      val outside = screenshot.getPixel(loc[0] + 180, loc[1] + 180)
      assertThat(AndroidColor.red(outside)).isGreaterThan(240)
      assertThat(AndroidColor.green(outside)).isGreaterThan(240)
      assertThat(AndroidColor.blue(outside)).isGreaterThan(240)
    }
  }

  @Test
  @Config(minSdk = VERSION_CODES.TIRAMISU)
  fun runtimeShader_inRemoteComposePlayer_respectsShaderControlAndRendersAgsl() {
    val shaderSource =
      """
      uniform float u_red;
      vec4 main(vec2 fragcoord) {
        return vec4(u_red, 0.0, 0.0, 1.0);
      }
      """
        .trimIndent()

    val writer =
      RemoteComposeWriter(
        CreationDisplayInfo(200, 200, 160),
        "shader-test",
        RcPlatformProfiles.ANDROIDX,
      )
    val shaderId = writer.createShader(shaderSource).setFloatUniform("u_red", 1f).commit()
    writer.buffer.addPaint(
      PaintBundle().apply {
        setColor(AndroidColor.BLUE)
        setShader(shaderId)
      },
    )
    writer.drawRect(0f, 0f, 200f, 200f)
    val docBytes = writer.buffer.buffer.cloneBytes()

    Robolectric.buildActivity(NoTitleActivity::class.java).setup().use { controller ->
      val activity = controller.get()

      val untrustedPlayer = RemoteComposePlayer(activity)
      untrustedPlayer.setDocument(docBytes)
      val untrustedBitmap = renderViewHardware(untrustedPlayer, 200, 200)
      assertThat(AndroidColor.blue(untrustedBitmap.getPixel(100, 100))).isGreaterThan(200)
      assertThat(AndroidColor.red(untrustedBitmap.getPixel(100, 100))).isLessThan(50)

      val trustedPlayer = RemoteComposePlayer(activity)
      trustedPlayer.setShaderControl { true }
      trustedPlayer.setDocument(docBytes)
      val trustedBitmap = renderViewHardware(trustedPlayer, 200, 200)
      assertThat(AndroidColor.red(trustedBitmap.getPixel(100, 100))).isGreaterThan(200)
      assertThat(AndroidColor.blue(trustedBitmap.getPixel(100, 100))).isLessThan(50)
    }
  }

  @Test
  fun remoteCanvas_pathDrawing_rendersExactShapePixels() = runTest {
    val captured =
      captureSingleRemoteDocument(
        context = context,
        creationDisplayInfo = RemoteCreationDisplayInfo(200, 200, 160),
      ) {
        RemoteCanvas(modifier = RemoteModifier.fillMaxSize()) {
          val bgPaint = RemotePaint { color = RemoteColor.White }
          drawRect(
            paint = bgPaint,
            topLeft = RemoteOffset(0f.rf, 0f.rf),
            size = RemoteSize(200f.rf, 200f.rf),
          )
          val path =
            RemotePath().apply {
              moveTo(20f, 20f)
              lineTo(180f, 20f)
              lineTo(180f, 180f)
              lineTo(20f, 180f)
              close()
            }
          drawPath(path = path, paint = RemotePaint { color = RemoteColor.Green })
        }
      }

    Robolectric.buildActivity(NoTitleActivity::class.java).setup().use { controller ->
      val player = RemoteComposePlayer(controller.get())
      player.setDocument(captured.bytes)
      val bitmap = renderView(player, 200, 200)

      assertThat(AndroidColor.green(bitmap.getPixel(100, 100))).isGreaterThan(200)
      assertThat(AndroidColor.red(bitmap.getPixel(100, 100))).isLessThan(50)
      assertThat(bitmap.getPixel(5, 5)).isEqualTo(AndroidColor.WHITE)
    }
  }

  @Test
  @Config(minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  fun pathTweening_exercisesPathIteratorAndRendersInterpolatedShape() {
    val path1 =
      Path().apply {
        moveTo(0f, 0f)
        lineTo(40f, 0f)
        lineTo(40f, 200f)
        lineTo(0f, 200f)
        close()
      }
    val path2 =
      Path().apply {
        moveTo(160f, 0f)
        lineTo(200f, 0f)
        lineTo(200f, 200f)
        lineTo(160f, 200f)
        close()
      }

    val writer =
      RemoteComposeWriter(
        CreationDisplayInfo(200, 200, 160),
        "tween-path-test",
        RcPlatformProfiles.ANDROIDX,
      )
    writer.buffer.addPaint(PaintBundle().apply { setColor(AndroidColor.WHITE) })
    writer.drawRect(0f, 0f, 200f, 200f)
    writer.buffer.addPaint(PaintBundle().apply { setColor(AndroidColor.BLUE) })
    writer.drawTweenPath(path1, path2, 0.5f, 0f, 1f)
    val docBytes = writer.buffer.buffer.cloneBytes()

    Robolectric.buildActivity(NoTitleActivity::class.java).setup().use { controller ->
      val player = RemoteComposePlayer(controller.get())
      player.setDocument(docBytes)
      val bitmap = renderView(player, 200, 200)

      assertThat(bitmap.getPixel(100, 100)).isEqualTo(AndroidColor.BLUE)
      assertThat(bitmap.getPixel(20, 100)).isEqualTo(AndroidColor.WHITE)
      assertThat(bitmap.getPixel(180, 100)).isEqualTo(AndroidColor.WHITE)
    }
  }

  @Test
  fun fontWeightsAndVariationSettings_renderDistinctGlyphWeights() = runTest {
    suspend fun captureTextWithWeight(weight: RemoteFontWeight, axisWeight: Float): ByteArray =
      captureSingleRemoteDocument(
          context = context,
          creationDisplayInfo = RemoteCreationDisplayInfo(200, 100, 160),
        ) {
          RemoteBox(
            modifier = RemoteModifier.fillMaxSize().background(RemoteColor.White),
            contentAlignment = RemoteAlignment.Center,
          ) {
            RemoteText(
              text = "MMMM".rs,
              color = RemoteColor.Black,
              fontSize = 32.rsp,
              fontFamily = RemoteFontFamily.SansSerif,
              fontWeight = weight,
              fontVariationSettings =
                RemoteFontVariation.Settings(RemoteFontVariation.weight(axisWeight.rf)),
            )
          }
        }
        .bytes

    val thinBytes = captureTextWithWeight(RemoteFontWeight.Thin, 100f)
    val boldBytes = captureTextWithWeight(RemoteFontWeight.Black, 900f)

    Robolectric.buildActivity(NoTitleActivity::class.java).setup().use { controller ->
      val activity = controller.get()
      val thinBitmap =
        renderView(RemoteComposePlayer(activity).apply { setDocument(thinBytes) }, 200, 100)
      val boldBitmap =
        renderView(RemoteComposePlayer(activity).apply { setDocument(boldBytes) }, 200, 100)

      fun countDarkPixels(bmp: Bitmap): Int {
        var count = 0
        for (y in 0 until bmp.height) {
          for (x in 0 until bmp.width) {
            if (AndroidColor.red(bmp.getPixel(x, y)) < 128) count++
          }
        }
        return count
      }

      val thinInk = countDarkPixels(thinBitmap)
      assertThat(thinInk).isGreaterThan(0)
      assertThat(countDarkPixels(boldBitmap)).isGreaterThan(thinInk)
    }
  }

  @Test
  @Config(minSdk = VERSION_CODES.TIRAMISU)
  fun themedDocument_switchesColorsOnNightModeChange() {
    val writer =
      RemoteComposeWriter(
        CreationDisplayInfo(200, 200, 160),
        "theme-test",
        RcPlatformProfiles.ANDROIDX,
      )
    writer.setTheme(Theme.LIGHT)
    writer.buffer.addPaint(PaintBundle().apply { setColor(AndroidColor.WHITE) })
    writer.drawRect(0f, 0f, 200f, 200f)
    writer.setTheme(Theme.DARK)
    writer.buffer.addPaint(PaintBundle().apply { setColor(AndroidColor.BLACK) })
    writer.drawRect(0f, 0f, 200f, 200f)
    val docBytes = writer.buffer.buffer.cloneBytes()

    Robolectric.buildActivity(NoTitleActivity::class.java).setup().use { controller ->
      val player = RemoteComposePlayer(controller.get())
      player.setDocument(docBytes)

      assertThat(renderView(player, 200, 200).getPixel(100, 100)).isEqualTo(AndroidColor.WHITE)

      RuntimeEnvironment.setQualifiers("+night")
      assertThat(renderView(player, 200, 200).getPixel(100, 100)).isEqualTo(AndroidColor.BLACK)
    }
  }

  @Test
  fun continuousAnimation_advancesDeterministicallyAndRespectsAnimationScale() {
    val docBytes = buildAnimatedBarDocument(RcPlatformProfiles.ANDROIDX)

    Robolectric.buildActivity(NoTitleActivity::class.java).setup().use { controller ->
      val activity = controller.get()
      val player = RemoteComposePlayer(activity)
      // Sync RemoteClock to Robolectric's virtual clock so uninstrumented AndroidX code shares
      // the same timebase as ShadowSystemClock and ShadowChoreographer.
      player.setDocument(RemoteDocument(ByteArrayInputStream(docBytes), robolectricClock))
      activity.setContentView(player, FrameLayout.LayoutParams(200, 200))
      shadowOf(getMainLooper()).idle()

      val frame0 = renderView(player, 200, 200)
      assertThat(frame0.getPixel(20, 100)).isEqualTo(AndroidColor.RED)
      assertThat(frame0.getPixel(120, 100)).isEqualTo(AndroidColor.WHITE)

      ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
      shadowOf(getMainLooper()).idle()

      val frame1 = renderView(player, 200, 200)
      assertThat(frame1.getPixel(20, 100)).isEqualTo(AndroidColor.WHITE)
      assertThat(frame1.getPixel(120, 100)).isEqualTo(AndroidColor.RED)
    }

    assertThat(SettingsRetriever.animationsEnabled(context)).isTrue()
    ShadowUiAutomation.setAnimationScaleCompat(0f)
    try {
      assertThat(SettingsRetriever.animationsEnabled(context)).isFalse()
    } finally {
      ShadowUiAutomation.setAnimationScaleCompat(1f)
    }
  }

  @Test
  @Config(minSdk = VERSION_CODES.UPSIDE_DOWN_CAKE)
  fun hostActionClick_andVirtualAccessibilityTree_workEndToEnd() = runTest {
    val captured =
      captureSingleRemoteDocument(
        context = context,
        creationDisplayInfo = RemoteCreationDisplayInfo(200, 200, 160),
      ) {
        RemoteBox(
          modifier =
            RemoteModifier.fillMaxSize()
              .background(RemoteColor.White)
              .semantics { contentDescription = "Increment Button".rs }
              .clickable(hostAction(42, "step-1".rs)),
        ) {
          RemoteText(text = "Tap Me".rs)
        }
      }

    val actionClicks = AtomicInteger(0)
    val lastMetadata = AtomicReference<String>()

    Robolectric.buildActivity(NoTitleActivity::class.java).setup().use { controller ->
      val activity = controller.get()
      val player = RemoteComposePlayer(activity)
      player.setDocument(captured.bytes)
      player.addIdActionListener { id, metadata ->
        if (id == 42) {
          actionClicks.incrementAndGet()
          lastMetadata.set(metadata)
        }
      }
      activity.setContentView(player, FrameLayout.LayoutParams(200, 200))
      shadowOf(getMainLooper()).idle()
      renderView(player, 200, 200)

      dispatchClick(player, 100f, 100f)
      assertThat(actionClicks.get()).isEqualTo(1)
      assertThat(lastMetadata.get()).isEqualTo("step-1")

      val root = InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow
      assertThat(root).isNotNull()
      val targetNode = findNodeByContentDescription(root!!, "Increment Button")
      assertThat(targetNode).isNotNull()
      assertThat(targetNode!!.performAction(AccessibilityNodeInfo.ACTION_CLICK)).isTrue()
      assertThat(actionClicks.get()).isEqualTo(2)
    }
  }

  @Test
  fun sensorSoundAndHapticSupport_workWithRobolectricShadows() {
    SoundSupport().init(context)
    val wrapper =
      object : ContextWrapper(context) {
        override fun getApplicationContext(): Context = this
      }
    assertThat(RemoteComposePlayer(wrapper)).isNotNull()

    val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    val lightSensor = SensorBuilder.newBuilder().setType(Sensor.TYPE_LIGHT).build()
    shadowOf(sensorManager).addSensor(lightSensor)

    val writer =
      RemoteComposeWriter(
        CreationDisplayInfo(200, 200, 160),
        "sensor-haptic-test",
        RcPlatformProfiles.ANDROIDX,
      )
    writer.buffer.addPaint(PaintBundle().apply { setColor(AndroidColor.WHITE) })
    writer.drawRect(0f, 0f, 200f, 200f)
    writer.buffer.addPaint(PaintBundle().apply { setColor(AndroidColor.RED) })
    writer.drawRect(0f, 0f, RemoteContext.FLOAT_LIGHT, 200f)
    writer.performHaptic(1)
    val docBytes = writer.buffer.buffer.cloneBytes()

    Robolectric.buildActivity(NoTitleActivity::class.java).setup().use { controller ->
      val activity = controller.get()
      val player = RemoteComposePlayer(activity)
      player.setDocument(docBytes)
      activity.setContentView(player, FrameLayout.LayoutParams(200, 200))
      shadowOf(getMainLooper()).idle()

      assertThat(shadowOf(sensorManager).listeners).isNotEmpty()
      shadowOf(sensorManager)
        .sendSensorEventToListeners(
          SensorEventBuilder.newBuilder(lightSensor, floatArrayOf(150f)).build(),
        )
      shadowOf(getMainLooper()).idle()

      val bitmap = renderView(player, 200, 200)
      assertThat(bitmap.getPixel(100, 100)).isEqualTo(AndroidColor.RED)
      assertThat(bitmap.getPixel(180, 100)).isEqualTo(AndroidColor.WHITE)
    }
  }

  private fun renderViewHardware(view: View, width: Int, height: Int): Bitmap {
    view.measure(
      MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
      MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
    )
    view.layout(0, 0, width, height)
    ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 1).use { imageReader ->
      val renderNode = RenderNode("RemoteComposeHardwareRender")
      renderNode.setPosition(0, 0, width, height)
      val canvas = renderNode.beginRecording()
      view.draw(canvas)
      renderNode.endRecording()
      val renderer = HardwareRenderer()
      val surface = imageReader.surface
      renderer.setSurface(surface)
      renderer.setContentRoot(renderNode)
      renderer.createRenderRequest().syncAndDraw()
      try {
        imageReader.acquireNextImage().use { image ->
          val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
          bitmap.copyPixelsFromBuffer(image.planes[0].buffer)
          return bitmap
        }
      } finally {
        renderer.destroy()
        surface.release()
      }
    }
  }
}
