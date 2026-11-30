package org.robolectric.integrationtests.androidx

import android.app.Activity
import android.credentials.Credential as PlatformCredential
import android.credentials.GetCredentialException as PlatformGetCredentialException
import android.credentials.GetCredentialResponse as PlatformGetCredentialResponse
import android.os.Build.VERSION_CODES.BAKLAVA
import android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPasswordOption
import androidx.credentials.PasswordCredential
import androidx.credentials.exceptions.CreateCredentialNoCreateOptionException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowCredentialManager

/** Tests that androidx.credentials, which uses the platform's CredentialManager on U+, works. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [UPSIDE_DOWN_CAKE, BAKLAVA])
class CredentialManagerTest {
  private val activity = Robolectric.setupActivity(Activity::class.java)
  private val credentialManager = CredentialManager.create(activity)
  private val getPassword = GetCredentialRequest(listOf(GetPasswordOption()))

  @Test
  fun clearCredentialState_completes() = runTest {
    credentialManager.clearCredentialState(ClearCredentialStateRequest())
  }

  @Test
  fun getCredential_byDefault_throwsNoCredential() = runTest {
    try {
      credentialManager.getCredential(activity, getPassword)
      fail("Expected NoCredentialException")
    } catch (expected: NoCredentialException) {}
  }

  @Test
  fun getCredential_userCancelled_throwsCancellation() = runTest {
    ShadowCredentialManager.setGetCredentialException(
      PlatformGetCredentialException(
        PlatformGetCredentialException.TYPE_USER_CANCELED,
        "cancelled",
      ),
    )

    try {
      credentialManager.getCredential(activity, getPassword)
      fail("Expected GetCredentialCancellationException")
    } catch (expected: GetCredentialCancellationException) {}
  }

  @Test
  fun getCredential_withResponse_returnsThePassword() = runTest {
    val saved = PasswordCredential("id", "password")
    ShadowCredentialManager.setGetCredentialResponse(
      PlatformGetCredentialResponse(PlatformCredential(saved.type, saved.data)),
    )

    val credential = credentialManager.getCredential(activity, getPassword).credential

    assertThat(credential).isInstanceOf(PasswordCredential::class.java)
    assertThat((credential as PasswordCredential).id).isEqualTo("id")
    assertThat(credential.password).isEqualTo("password")
  }

  @Test
  fun createCredential_byDefault_throwsNoCreateOption() = runTest {
    try {
      credentialManager.createCredential(activity, CreatePasswordRequest("id", "password"))
      fail("Expected CreateCredentialNoCreateOptionException")
    } catch (expected: CreateCredentialNoCreateOptionException) {}
  }
}
