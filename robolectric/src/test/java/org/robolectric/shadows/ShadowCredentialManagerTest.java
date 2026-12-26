package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.content.Context;
import android.credentials.ClearCredentialStateException;
import android.credentials.ClearCredentialStateRequest;
import android.credentials.CreateCredentialException;
import android.credentials.CreateCredentialRequest;
import android.credentials.CreateCredentialResponse;
import android.credentials.Credential;
import android.credentials.CredentialManager;
import android.credentials.CredentialOption;
import android.credentials.GetCredentialException;
import android.credentials.GetCredentialRequest;
import android.credentials.GetCredentialResponse;
import android.credentials.PrepareGetCredentialResponse;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

@RunWith(AndroidJUnit4.class)
@Config(minSdk = UPSIDE_DOWN_CAKE)
public class ShadowCredentialManagerTest {

  private Context context;
  private CredentialManager credentialManager;

  @Before
  public void setUp() {
    context = ApplicationProvider.getApplicationContext();
    credentialManager = context.getSystemService(CredentialManager.class);
  }

  @Test
  public void clearCredentialState_answersWithSuccess() {
    Receiver<Void, ClearCredentialStateException> receiver = new Receiver<>();

    credentialManager.clearCredentialState(
        new ClearCredentialStateRequest(new Bundle()), null, Runnable::run, receiver);

    assertThat(receiver.results).containsExactly((Void) null);
    assertThat(receiver.errors).isEmpty();
  }

  @Test
  public void getCredential_byDefault_answersNoCredential() {
    Receiver<GetCredentialResponse, GetCredentialException> receiver = new Receiver<>();

    credentialManager.getCredential(
        context, newGetCredentialRequest(), null, Runnable::run, receiver);

    assertThat(receiver.results).isEmpty();
    assertThat(receiver.errors).hasSize(1);
    assertThat(receiver.errors.get(0).getType())
        .isEqualTo(GetCredentialException.TYPE_NO_CREDENTIAL);
  }

  @Test
  public void getCredential_withResponse_answersWithIt() {
    GetCredentialResponse response =
        new GetCredentialResponse(new Credential("type", new Bundle()));
    ShadowCredentialManager.setGetCredentialResponse(response);
    Receiver<GetCredentialResponse, GetCredentialException> receiver = new Receiver<>();

    credentialManager.getCredential(
        context, newGetCredentialRequest(), null, Runnable::run, receiver);

    assertThat(receiver.results).containsExactly(response);
    assertThat(receiver.errors).isEmpty();
  }

  @Test
  public void getCredential_withException_answersWithIt() {
    GetCredentialException exception =
        new GetCredentialException(GetCredentialException.TYPE_USER_CANCELED, "cancelled");
    ShadowCredentialManager.setGetCredentialException(exception);
    Receiver<GetCredentialResponse, GetCredentialException> receiver = new Receiver<>();

    credentialManager.getCredential(
        context, newGetCredentialRequest(), null, Runnable::run, receiver);

    assertThat(receiver.errors).hasSize(1);
    assertThat(receiver.errors.get(0).getType())
        .isEqualTo(GetCredentialException.TYPE_USER_CANCELED);
    assertThat(receiver.errors.get(0)).hasMessageThat().isEqualTo("cancelled");
  }

  @Test
  public void alreadyCancelled_isNotAnswered() {
    CancellationSignal signal = new CancellationSignal();
    signal.cancel();
    Receiver<GetCredentialResponse, GetCredentialException> getReceiver = new Receiver<>();
    Receiver<PrepareGetCredentialResponse, GetCredentialException> prepareReceiver =
        new Receiver<>();
    Receiver<CreateCredentialResponse, CreateCredentialException> createReceiver = new Receiver<>();
    Receiver<Void, ClearCredentialStateException> clearReceiver = new Receiver<>();

    credentialManager.getCredential(
        context, newGetCredentialRequest(), signal, Runnable::run, getReceiver);
    credentialManager.prepareGetCredential(
        newGetCredentialRequest(), signal, Runnable::run, prepareReceiver);
    credentialManager.createCredential(
        context, newCreateCredentialRequest(), signal, Runnable::run, createReceiver);
    credentialManager.clearCredentialState(
        new ClearCredentialStateRequest(new Bundle()), signal, Runnable::run, clearReceiver);

    for (Receiver<?, ?> receiver :
        List.of(getReceiver, prepareReceiver, createReceiver, clearReceiver)) {
      assertThat(receiver.results).isEmpty();
      assertThat(receiver.errors).isEmpty();
    }
  }

  @Test
  public void prepareGetCredential_byDefault_succeedsWithNoResults() {
    shadowOf((Application) context)
        .grantPermissions(Manifest.permission.CREDENTIAL_MANAGER_QUERY_CANDIDATE_CREDENTIALS);
    Receiver<PrepareGetCredentialResponse, GetCredentialException> receiver = new Receiver<>();

    credentialManager.prepareGetCredential(
        newGetCredentialRequest(), null, Runnable::run, receiver);

    assertThat(receiver.errors).isEmpty();
    assertThat(receiver.results).hasSize(1);
    PrepareGetCredentialResponse response = receiver.results.get(0);
    assertThat(response.hasAuthenticationResults()).isFalse();
    assertThat(response.hasRemoteResults()).isFalse();
    assertThat(response.getPendingGetCredentialHandle()).isNotNull();
  }

  @Test
  public void prepareGetCredential_withoutQueryPermission_hasResultsChecksThrow() {
    Receiver<PrepareGetCredentialResponse, GetCredentialException> receiver = new Receiver<>();
    credentialManager.prepareGetCredential(
        newGetCredentialRequest(), null, Runnable::run, receiver);

    // As on a device, the has* checks need CREDENTIAL_MANAGER_QUERY_CANDIDATE_CREDENTIALS.
    assertThrows(
        SecurityException.class, () -> receiver.results.get(0).hasCredentialResults("type"));
    assertThrows(SecurityException.class, () -> receiver.results.get(0).hasRemoteResults());
  }

  @Test
  public void prepareGetCredential_withQueryPermission_hasNoCredentialResults() {
    shadowOf((Application) context)
        .grantPermissions(Manifest.permission.CREDENTIAL_MANAGER_QUERY_CANDIDATE_CREDENTIALS);
    Receiver<PrepareGetCredentialResponse, GetCredentialException> receiver = new Receiver<>();

    credentialManager.prepareGetCredential(
        newGetCredentialRequest(), null, Runnable::run, receiver);

    assertThat(receiver.results.get(0).hasCredentialResults("type")).isFalse();
  }

  @Test
  public void prepareGetCredential_withException_answersWithIt() {
    GetCredentialException exception =
        new GetCredentialException(GetCredentialException.TYPE_NO_CREDENTIAL, "none");
    ShadowCredentialManager.setGetCredentialException(exception);
    Receiver<PrepareGetCredentialResponse, GetCredentialException> receiver = new Receiver<>();

    credentialManager.prepareGetCredential(
        newGetCredentialRequest(), null, Runnable::run, receiver);

    assertThat(receiver.errors).hasSize(1);
    assertThat(receiver.errors.get(0).getType())
        .isEqualTo(GetCredentialException.TYPE_NO_CREDENTIAL);
    assertThat(receiver.errors.get(0)).hasMessageThat().isEqualTo("none");
  }

  @Test
  public void getCredential_withPreparedHandle_answersNoCredential() {
    Receiver<PrepareGetCredentialResponse, GetCredentialException> prepared = new Receiver<>();
    credentialManager.prepareGetCredential(
        newGetCredentialRequest(), null, Runnable::run, prepared);
    Receiver<GetCredentialResponse, GetCredentialException> receiver = new Receiver<>();

    credentialManager.getCredential(
        context,
        prepared.results.get(0).getPendingGetCredentialHandle(),
        null,
        Runnable::run,
        receiver);

    assertThat(receiver.errors.get(0).getType())
        .isEqualTo(GetCredentialException.TYPE_NO_CREDENTIAL);
  }

  @Test
  public void getCredential_withPreparedHandle_answersWithTheResponseSet() {
    GetCredentialResponse response =
        new GetCredentialResponse(new Credential("type", new Bundle()));
    ShadowCredentialManager.setGetCredentialResponse(response);
    Receiver<PrepareGetCredentialResponse, GetCredentialException> prepared = new Receiver<>();
    credentialManager.prepareGetCredential(
        newGetCredentialRequest(), null, Runnable::run, prepared);
    Receiver<GetCredentialResponse, GetCredentialException> receiver = new Receiver<>();

    credentialManager.getCredential(
        context,
        prepared.results.get(0).getPendingGetCredentialHandle(),
        null,
        Runnable::run,
        receiver);

    assertThat(receiver.results).containsExactly(response);
  }

  @Test
  public void createCredential_withException_answersWithIt() {
    ShadowCredentialManager.setCreateCredentialException(
        new CreateCredentialException(CreateCredentialException.TYPE_USER_CANCELED, "cancelled"));
    Receiver<CreateCredentialResponse, CreateCredentialException> receiver = new Receiver<>();

    credentialManager.createCredential(
        context, newCreateCredentialRequest(), null, Runnable::run, receiver);

    assertThat(receiver.errors).hasSize(1);
    assertThat(receiver.errors.get(0).getType())
        .isEqualTo(CreateCredentialException.TYPE_USER_CANCELED);
    assertThat(receiver.errors.get(0)).hasMessageThat().isEqualTo("cancelled");
  }

  @Test
  public void nullExecutorOrCallback_throws() {
    Receiver<GetCredentialResponse, GetCredentialException> receiver = new Receiver<>();

    assertThrows(
        NullPointerException.class,
        () ->
            credentialManager.getCredential(
                context, newGetCredentialRequest(), null, null, receiver));
    assertThrows(
        NullPointerException.class,
        () ->
            credentialManager.clearCredentialState(
                new ClearCredentialStateRequest(new Bundle()), null, Runnable::run, null));
  }

  @Test
  public void createCredential_byDefault_answersNoCreateOptions() {
    Receiver<CreateCredentialResponse, CreateCredentialException> receiver = new Receiver<>();

    credentialManager.createCredential(
        context, newCreateCredentialRequest(), null, Runnable::run, receiver);

    assertThat(receiver.errors).hasSize(1);
    assertThat(receiver.errors.get(0).getType())
        .isEqualTo(CreateCredentialException.TYPE_NO_CREATE_OPTIONS);
  }

  @Test
  public void createCredential_withResponse_answersWithIt() {
    CreateCredentialResponse response = new CreateCredentialResponse(new Bundle());
    ShadowCredentialManager.setCreateCredentialResponse(response);
    Receiver<CreateCredentialResponse, CreateCredentialException> receiver = new Receiver<>();

    credentialManager.createCredential(
        context, newCreateCredentialRequest(), null, Runnable::run, receiver);

    assertThat(receiver.results).containsExactly(response);
  }

  private static GetCredentialRequest newGetCredentialRequest() {
    return new GetCredentialRequest.Builder(new Bundle())
        .addCredentialOption(
            new CredentialOption.Builder("type", new Bundle(), new Bundle()).build())
        .build();
  }

  private static CreateCredentialRequest newCreateCredentialRequest() {
    return new CreateCredentialRequest.Builder("type", new Bundle(), new Bundle()).build();
  }

  private static class Receiver<R, E extends Throwable> implements OutcomeReceiver<R, E> {
    final List<R> results = new ArrayList<>();
    final List<E> errors = new ArrayList<>();

    @Override
    public void onResult(R result) {
      results.add(result);
    }

    @Override
    public void onError(E error) {
      errors.add(error);
    }
  }
}
