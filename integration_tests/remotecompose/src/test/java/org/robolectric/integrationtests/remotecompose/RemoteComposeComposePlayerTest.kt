@file:Suppress("RestrictedApiAndroidX")
@file:OptIn(
  ExperimentalRemoteCreationComposeApi::class,
  ExperimentalRemotePlayerApi::class,
)

package org.robolectric.integrationtests.remotecompose

import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Build.VERSION_CODES
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RemoteClock
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.creation.compose.ExperimentalRemoteCreationComposeApi
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.text.RemoteFontFamily
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.player.compose.ExperimentalRemotePlayerApi
import androidx.compose.remote.player.compose.RemoteComposePlayerFlags
import androidx.compose.remote.player.compose.RemoteDocumentPlayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Integration tests for hosting AndroidX Remote Compose inside Jetpack Compose UI. */
@RunWith(AndroidJUnit4::class)
@Config(minSdk = VERSION_CODES.P)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RemoteComposeComposePlayerTest {

  @get:Rule val composeTestRule = createComposeRule()

  private val context: Context = ApplicationProvider.getApplicationContext()

  @Test
  fun remoteDocumentPlayer_inCompose_rendersCapturedDocumentPixels() = runTest {
    verifyRemoteDocumentPlayerRenders(embeddedPlayerEnabled = false)
  }

  @Test
  fun remoteDocumentPlayer_embeddedComposeMode_rendersCapturedDocumentPixels() = runTest {
    verifyRemoteDocumentPlayerRenders(embeddedPlayerEnabled = true)
  }

  private suspend fun verifyRemoteDocumentPlayerRenders(embeddedPlayerEnabled: Boolean) {
    val previousFlag = RemoteComposePlayerFlags.isEmbeddedPlayerEnabled
    RemoteComposePlayerFlags.isEmbeddedPlayerEnabled = embeddedPlayerEnabled
    try {
      val captured =
        captureSingleRemoteDocument(
          context = context,
          creationDisplayInfo = RemoteCreationDisplayInfo(200, 200, 160),
        ) {
          RemoteColumn(modifier = RemoteModifier.fillMaxSize().background(RemoteColor.Red)) {
            RemoteBox(modifier = RemoteModifier.size(100.rdp).background(RemoteColor.Blue))
            RemoteText(
              text = "Hello Remote".rs,
              color = RemoteColor.White,
              fontFamily = RemoteFontFamily.SansSerif,
              fontWeight = RemoteFontWeight.Bold,
            )
          }
        }

      val coreDoc = parseDocument(captured.bytes)
      composeTestRule.setContent {
        Box(modifier = Modifier.size(200.dp).testTag("player")) {
          RemoteDocumentPlayer(
            document = coreDoc,
            documentWidth = 200,
            documentHeight = 200,
            modifier = Modifier.size(200.dp),
          )
        }
      }
      composeTestRule.waitForIdle()

      val bitmap = composeTestRule.onNodeWithTag("player").captureToImage().asAndroidBitmap()
      val topLeft = bitmap.getPixel(50, 50)
      assertThat(AndroidColor.blue(topLeft)).isGreaterThan(200)
      assertThat(AndroidColor.red(topLeft)).isLessThan(50)
      val rightSide = bitmap.getPixel(150, 50)
      assertThat(AndroidColor.red(rightSide)).isGreaterThan(200)
      assertThat(AndroidColor.blue(rightSide)).isLessThan(50)
    } finally {
      RemoteComposePlayerFlags.isEmbeddedPlayerEnabled = previousFlag
    }
  }

  private fun parseDocument(bytes: ByteArray): CoreDocument {
    val buffer = RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(bytes))
    return CoreDocument(RemoteClock.SYSTEM).apply { initFromBuffer(buffer) }
  }
}
