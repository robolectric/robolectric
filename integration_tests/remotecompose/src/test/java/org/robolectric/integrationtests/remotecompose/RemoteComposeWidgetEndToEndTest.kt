@file:Suppress("RestrictedApiAndroidX")
@file:OptIn(ExperimentalRemoteCreationComposeApi::class)

package org.robolectric.integrationtests.remotecompose

import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Build.VERSION_CODES
import android.os.Looper.getMainLooper
import android.os.Parcel
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.compose.ExperimentalRemoteCreationComposeApi
import androidx.compose.remote.creation.compose.action.PendingIntentAction
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.RemoteWriterEvents
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.remote.creation.compose.modifier.contentDescription
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.semantics
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.widgets.AbstractRCWidget
import androidx.compose.remote.creation.compose.widgets.RemoteComposeWidget
import androidx.compose.remote.creation.compose.widgets.onClick
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.creation.profile.RcPlatformProfiles
import androidx.compose.runtime.Composable
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock

/** End-to-end tests for AndroidX Remote Compose widgets hosted via platform AppWidget APIs. */
@RunWith(AndroidJUnit4::class)
@Config(minSdk = VERSION_CODES.BAKLAVA)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RemoteComposeWidgetEndToEndTest {

  private val application: Application = ApplicationProvider.getApplicationContext()

  private val widgetsV6WithCallbackProfile =
    Profile(
      6,
      RcPlatformProfiles.WIDGETS_V7.operationsProfiles,
      AndroidxRcPlatformServices(),
    ) { displayInfo, profile, writerCallback ->
      RemoteComposeWriterAndroid(displayInfo, null, profile, writerCallback)
    }

  class CounterRemoteWidget : RemoteComposeWidget() {
    companion object {
      var counter: Int = 0
    }

    @RemoteComposable
    @Composable
    override fun Content(context: Context, widgetId: Int) {
      val bg = if (counter == 0) RemoteColor.Red else RemoteColor.Blue
      RemoteBox(
        modifier =
          RemoteModifier.fillMaxSize()
            .background(bg)
            .semantics { contentDescription = "Counter $counter".rs }
            .onClick { counter++ },
      ) {
        RemoteText(text = "Count: $counter".rs)
      }
    }
  }

  @Test
  fun remoteComposeWidget_fullUpdateClickAndReRenderLoop_withoutCustomShadow() {
    CounterRemoteWidget.counter = 0
    val widget = CounterRemoteWidget()
    application.registerReceiver(
      widget,
      IntentFilter(AbstractRCWidget.ACTION),
      Context.RECEIVER_NOT_EXPORTED,
    )

    Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
      val activity = controller.get()
      val host = AppWidgetHost(activity, 200)
      val widgetId = host.allocateAppWidgetId()
      val appWidgetManager = AppWidgetManager.getInstance(application)
      appWidgetManager.bindAppWidgetIdIfAllowed(
        widgetId,
        ComponentName(application, CounterRemoteWidget::class.java),
      )

      val hostView = host.createView(activity, widgetId, null)
      host.startListening()
      activity.setContentView(hostView, FrameLayout.LayoutParams(200, 200))
      shadowOf(getMainLooper()).idle()

      widget.onUpdate(application, appWidgetManager, intArrayOf(widgetId))
      shadowOf(getMainLooper()).idle()

      assertThat(hostView.childCount).isEqualTo(1)
      assertThat(hostView.getChildAt(0).javaClass.name)
        .isEqualTo("com.android.internal.widget.remotecompose.player.RemoteComposePlayer")
      val initialBitmap = renderView(hostView, 200, 200)
      assertThat(Color.red(initialBitmap.getPixel(100, 100))).isGreaterThan(200)
      assertThat(Color.blue(initialBitmap.getPixel(100, 100))).isLessThan(50)

      dispatchClick(hostView, 100f, 100f)
      shadowOf(getMainLooper()).idle()

      assertThat(CounterRemoteWidget.counter).isEqualTo(1)
      val updatedBitmap = renderView(hostView, 200, 200)
      assertThat(Color.blue(updatedBitmap.getPixel(100, 100))).isGreaterThan(200)
      assertThat(Color.red(updatedBitmap.getPixel(100, 100))).isLessThan(50)
    }
  }

  @Test
  fun captureSingleRemoteDocument_withPendingIntentAction_parcelAndClickInHostView() = runTest {
    val action = "org.robolectric.integrationtests.remotecompose.WIDGET_ACTION"
    val receivedIntent = registerCaptureReceiver(action)
    val pendingIntent =
      PendingIntent.getBroadcast(
        application,
        7,
        Intent(action).setPackage(application.packageName).putExtra("source", "remote-compose"),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
      )

    val captured =
      captureSingleRemoteDocument(
        context = application,
        creationDisplayInfo = RemoteCreationDisplayInfo(200, 200, 160),
        profile = widgetsV6WithCallbackProfile,
        writerEvents = RemoteWriterEvents(),
      ) {
        RemoteColumn(
          modifier =
            RemoteModifier.fillMaxSize()
              .background(RemoteColor.Green)
              .clickable(PendingIntentAction({ pendingIntent })),
        ) {
          RemoteText(text = "Tap Widget".rs)
        }
      }

    assertThat(captured.bytes).isNotEmpty()
    assertThat(captured.pendingIntents.size).isEqualTo(1)

    val originalRemoteViews =
      RemoteViews(RemoteViews.DrawInstructions.Builder(listOf(captured.bytes)).build())
    captured.pendingIntents.forEach { key, value ->
      originalRemoteViews.setOnClickPendingIntent(PendingIntentAction.FIRST_ACTION_ID + key, value)
    }

    val unparceled = parcelRoundTrip(originalRemoteViews)
    Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
      val activity = controller.get()
      val hostView = AppWidgetHostView(activity)
      activity.setContentView(hostView, FrameLayout.LayoutParams(200, 200))
      hostView.updateAppWidget(unparceled)
      shadowOf(getMainLooper()).idle()

      val bitmap = renderView(hostView, 200, 200)
      assertThat(Color.green(bitmap.getPixel(100, 100))).isGreaterThan(200)

      dispatchClick(hostView, 100f, 100f)
      shadowOf(getMainLooper()).idle()

      assertThat(receivedIntent.get()).isNotNull()
      assertThat(receivedIntent.get().action).isEqualTo(action)
      assertThat(receivedIntent.get().getStringExtra("source")).isEqualTo("remote-compose")
    }
  }

  @Test
  fun platformRemoteComposePlayer_exposesSemanticNodesAndPerformsAccessibilityClick() = runTest {
    val action = "org.robolectric.integrationtests.remotecompose.A11Y_WIDGET_CLICK"
    val receivedIntent = registerCaptureReceiver(action)
    val pendingIntent =
      PendingIntent.getBroadcast(
        application,
        11,
        Intent(action).setPackage(application.packageName),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
      )

    val captured =
      captureSingleRemoteDocument(
        context = application,
        creationDisplayInfo = RemoteCreationDisplayInfo(200, 200, 160),
        profile = widgetsV6WithCallbackProfile,
        writerEvents = RemoteWriterEvents(),
      ) {
        RemoteBox(
          modifier =
            RemoteModifier.fillMaxSize()
              .background(RemoteColor.White)
              .semantics { contentDescription = "Weather Widget".rs }
              .clickable(PendingIntentAction({ pendingIntent })),
        ) {
          RemoteText(text = "72 Degrees".rs)
        }
      }

    val remoteViews =
      RemoteViews(RemoteViews.DrawInstructions.Builder(listOf(captured.bytes)).build())
    captured.pendingIntents.forEach { key, value ->
      remoteViews.setOnClickPendingIntent(PendingIntentAction.FIRST_ACTION_ID + key, value)
    }

    Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
      val activity = controller.get()
      val hostView = AppWidgetHostView(activity)
      activity.setContentView(hostView, FrameLayout.LayoutParams(200, 200))
      hostView.updateAppWidget(remoteViews)
      shadowOf(getMainLooper()).idle()
      renderView(hostView, 200, 200)

      val root = InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow
      assertThat(root).isNotNull()
      val targetNode = findNodeByContentDescription(root!!, "Weather Widget")
      assertThat(targetNode).isNotNull()
      assertThat(targetNode!!.performAction(AccessibilityNodeInfo.ACTION_CLICK)).isTrue()
      shadowOf(getMainLooper()).idle()

      assertThat(receivedIntent.get()).isNotNull()
      assertThat(receivedIntent.get().action).isEqualTo(action)
    }
  }

  @Test
  fun platformRemoteComposePlayer_continuousAnimation_advancesWithSystemClock() {
    val docBytes = buildAnimatedBarDocument(RcPlatformProfiles.WIDGETS_V6)
    val remoteViews = RemoteViews(RemoteViews.DrawInstructions.Builder(listOf(docBytes)).build())

    Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
      val activity = controller.get()
      val hostView = AppWidgetHostView(activity)
      activity.setContentView(hostView, FrameLayout.LayoutParams(200, 200))
      hostView.updateAppWidget(remoteViews)
      shadowOf(getMainLooper()).idle()

      val frame0 = renderView(hostView, 200, 200)
      assertThat(frame0.getPixel(20, 100)).isEqualTo(Color.RED)
      assertThat(frame0.getPixel(120, 100)).isEqualTo(Color.WHITE)

      ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
      shadowOf(getMainLooper()).idle()

      val frame1 = renderView(hostView, 200, 200)
      assertThat(frame1.getPixel(20, 100)).isEqualTo(Color.WHITE)
      assertThat(frame1.getPixel(120, 100)).isEqualTo(Color.RED)
    }
  }

  private fun registerCaptureReceiver(action: String): AtomicReference<Intent> {
    val receivedIntent = AtomicReference<Intent>()
    application.registerReceiver(
      object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
          receivedIntent.set(intent)
        }
      },
      IntentFilter(action),
      Context.RECEIVER_NOT_EXPORTED,
    )
    return receivedIntent
  }

  private fun parcelRoundTrip(remoteViews: RemoteViews): RemoteViews {
    val parcel = Parcel.obtain()
    return try {
      remoteViews.writeToParcel(parcel, 0)
      parcel.setDataPosition(0)
      RemoteViews.CREATOR.createFromParcel(parcel)
    } finally {
      parcel.recycle()
    }
  }
}
