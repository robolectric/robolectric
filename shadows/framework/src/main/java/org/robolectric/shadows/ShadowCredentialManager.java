package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static java.util.Objects.requireNonNull;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.credentials.ClearCredentialStateException;
import android.credentials.ClearCredentialStateRequest;
import android.credentials.CreateCredentialException;
import android.credentials.CreateCredentialRequest;
import android.credentials.CreateCredentialResponse;
import android.credentials.CredentialManager;
import android.credentials.GetCredentialException;
import android.credentials.GetCredentialRequest;
import android.credentials.GetCredentialResponse;
import android.credentials.PrepareGetCredentialResponse;
import android.credentials.PrepareGetCredentialResponseInternal;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.Executor;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Resetter;
import org.robolectric.util.reflector.Constructor;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.WithType;

/**
 * Shadow for {@link CredentialManager}.
 *
 * <p>On a device the credential service answers every request through its {@link OutcomeReceiver}.
 * Robolectric has no such service, so without this shadow a request was never answered and code
 * waiting for it, such as an {@code androidx.credentials} sign-out, hung. Here each request is
 * answered at once on its executor as a device with no credential provider answers: {@code
 * getCredential} with {@link GetCredentialException#TYPE_NO_CREDENTIAL}, {@code
 * prepareGetCredential} with a response that has no results, {@code createCredential} with {@link
 * CreateCredentialException#TYPE_NO_CREATE_OPTIONS}, and {@code clearCredentialState} with success.
 * A test sets other answers and reads the requests made. As in the framework, a null request,
 * context, executor or callback throws {@link NullPointerException}.
 */
@Implements(value = CredentialManager.class, minSdk = UPSIDE_DOWN_CAKE)
public class ShadowCredentialManager {

  private static final Object lock = new Object();

  private static GetCredentialResponse getCredentialResponse;
  private static GetCredentialException getCredentialException;
  private static CreateCredentialResponse createCredentialResponse;
  private static CreateCredentialException createCredentialException;
  private static final List<GetCredentialRequest> getCredentialRequests = new ArrayList<>();
  private static final List<CreateCredentialRequest> createCredentialRequests = new ArrayList<>();
  private static final List<ClearCredentialStateRequest> clearCredentialStateRequests =
      new ArrayList<>();

  @Resetter
  public static void reset() {
    synchronized (lock) {
      getCredentialResponse = null;
      getCredentialException = null;
      createCredentialResponse = null;
      createCredentialException = null;
      getCredentialRequests.clear();
      createCredentialRequests.clear();
      clearCredentialStateRequests.clear();
    }
  }

  @Implementation
  protected void getCredential(
      Context context,
      GetCredentialRequest request,
      @Nullable CancellationSignal cancellationSignal,
      Executor executor,
      OutcomeReceiver<GetCredentialResponse, GetCredentialException> callback) {
    requireNonNull(request, "request must not be null");
    requireNonNull(context, "context must not be null");
    requireNonNull(executor, "executor must not be null");
    requireNonNull(callback, "callback must not be null");
    if (isCanceled(cancellationSignal)) {
      return;
    }
    synchronized (lock) {
      getCredentialRequests.add(request);
    }
    answerGetCredential(executor, callback);
  }

  @Implementation
  protected void getCredential(
      Context context,
      PrepareGetCredentialResponse.PendingGetCredentialHandle pendingGetCredentialHandle,
      @Nullable CancellationSignal cancellationSignal,
      Executor executor,
      OutcomeReceiver<GetCredentialResponse, GetCredentialException> callback) {
    requireNonNull(pendingGetCredentialHandle, "pendingGetCredentialHandle must not be null");
    requireNonNull(context, "context must not be null");
    requireNonNull(executor, "executor must not be null");
    requireNonNull(callback, "callback must not be null");
    if (isCanceled(cancellationSignal)) {
      return;
    }
    answerGetCredential(executor, callback);
  }

  /**
   * Answers, as a device with no credential provider does, with a response that has no credential,
   * authentication or remote results; whether its {@code hasCredentialResults} may be asked follows
   * the app's {@code CREDENTIAL_MANAGER_QUERY_CANDIDATE_CREDENTIALS} permission, as on a device. An
   * exception a test set with {@link #setGetCredentialException} fails it instead.
   */
  @Implementation
  protected void prepareGetCredential(
      GetCredentialRequest request,
      @Nullable CancellationSignal cancellationSignal,
      Executor executor,
      OutcomeReceiver<PrepareGetCredentialResponse, GetCredentialException> callback) {
    requireNonNull(request, "request must not be null");
    requireNonNull(executor, "executor must not be null");
    requireNonNull(callback, "callback must not be null");
    if (isCanceled(cancellationSignal)) {
      return;
    }
    GetCredentialException exception;
    synchronized (lock) {
      getCredentialRequests.add(request);
      exception = getCredentialException;
    }
    if (exception != null) {
      executor.execute(() -> callback.onError(exception));
    } else {
      PrepareGetCredentialResponse response = emptyPrepareGetCredentialResponse();
      executor.execute(() -> callback.onResult(response));
    }
  }

  private static PrepareGetCredentialResponse emptyPrepareGetCredentialResponse() {
    boolean hasQueryApiPermission =
        RuntimeEnvironment.getApplication()
                .checkSelfPermission(
                    Manifest.permission.CREDENTIAL_MANAGER_QUERY_CANDIDATE_CREDENTIALS)
            == PackageManager.PERMISSION_GRANTED;
    PrepareGetCredentialResponseInternal internal =
        new PrepareGetCredentialResponseInternal(
            hasQueryApiPermission,
            /* credentialResultTypes= */ new HashSet<>(),
            /* hasAuthenticationResults= */ false,
            /* hasRemoteResults= */ false,
            /* pendingIntent= */ null);
    // No transport: a prepared request's getCredential is answered by this shadow.
    return reflector(PrepareGetCredentialResponseReflector.class)
        .newPrepareGetCredentialResponse(internal, /* getCredentialTransport= */ null);
  }

  @Implementation
  protected void createCredential(
      Context context,
      CreateCredentialRequest request,
      @Nullable CancellationSignal cancellationSignal,
      Executor executor,
      OutcomeReceiver<CreateCredentialResponse, CreateCredentialException> callback) {
    requireNonNull(request, "request must not be null");
    requireNonNull(context, "context must not be null");
    requireNonNull(executor, "executor must not be null");
    requireNonNull(callback, "callback must not be null");
    if (isCanceled(cancellationSignal)) {
      return;
    }
    CreateCredentialResponse response;
    CreateCredentialException exception;
    synchronized (lock) {
      createCredentialRequests.add(request);
      response = createCredentialResponse;
      exception =
          createCredentialException != null
              ? createCredentialException
              : new CreateCredentialException(
                  CreateCredentialException.TYPE_NO_CREATE_OPTIONS, "No create options available.");
    }
    if (response != null) {
      executor.execute(() -> callback.onResult(response));
    } else {
      executor.execute(() -> callback.onError(exception));
    }
  }

  @Implementation
  protected void clearCredentialState(
      ClearCredentialStateRequest request,
      @Nullable CancellationSignal cancellationSignal,
      Executor executor,
      OutcomeReceiver<Void, ClearCredentialStateException> callback) {
    requireNonNull(request, "request must not be null");
    requireNonNull(executor, "executor must not be null");
    requireNonNull(callback, "callback must not be null");
    if (isCanceled(cancellationSignal)) {
      return;
    }
    synchronized (lock) {
      clearCredentialStateRequests.add(request);
    }
    executor.execute(() -> callback.onResult(null));
  }

  /**
   * Sets the response {@code getCredential} answers with, in place of an error. Clears an exception
   * set with {@link #setGetCredentialException}.
   */
  public static void setGetCredentialResponse(GetCredentialResponse response) {
    synchronized (lock) {
      getCredentialResponse = response;
      getCredentialException = null;
    }
  }

  /**
   * Sets the exception {@code getCredential} answers with, {@link
   * GetCredentialException#TYPE_NO_CREDENTIAL} by default, and makes {@code prepareGetCredential}
   * fail with it too, where by default it succeeds. Clears a response set with {@link
   * #setGetCredentialResponse}.
   */
  public static void setGetCredentialException(GetCredentialException exception) {
    synchronized (lock) {
      getCredentialException = exception;
      getCredentialResponse = null;
    }
  }

  /**
   * Sets the response {@code createCredential} answers with, in place of an error. Clears an
   * exception set with {@link #setCreateCredentialException}.
   */
  public static void setCreateCredentialResponse(CreateCredentialResponse response) {
    synchronized (lock) {
      createCredentialResponse = response;
      createCredentialException = null;
    }
  }

  /**
   * Sets the exception {@code createCredential} answers with; {@link
   * CreateCredentialException#TYPE_NO_CREATE_OPTIONS} by default. Clears a response set with {@link
   * #setCreateCredentialResponse}.
   */
  public static void setCreateCredentialException(CreateCredentialException exception) {
    synchronized (lock) {
      createCredentialException = exception;
      createCredentialResponse = null;
    }
  }

  /** The requests made with {@code getCredential} and {@code prepareGetCredential}, in order. */
  public static List<GetCredentialRequest> getGetCredentialRequests() {
    synchronized (lock) {
      return new ArrayList<>(getCredentialRequests);
    }
  }

  /** The requests made with {@code createCredential}, in order. */
  public static List<CreateCredentialRequest> getCreateCredentialRequests() {
    synchronized (lock) {
      return new ArrayList<>(createCredentialRequests);
    }
  }

  /** The requests made with {@code clearCredentialState}, in order. */
  public static List<ClearCredentialStateRequest> getClearCredentialStateRequests() {
    synchronized (lock) {
      return new ArrayList<>(clearCredentialStateRequests);
    }
  }

  private static void answerGetCredential(
      Executor executor, OutcomeReceiver<GetCredentialResponse, GetCredentialException> callback) {
    GetCredentialResponse response;
    GetCredentialException exception;
    synchronized (lock) {
      response = getCredentialResponse;
      exception = getCredentialExceptionOrDefault();
    }
    if (response != null) {
      executor.execute(() -> callback.onResult(response));
    } else {
      executor.execute(() -> callback.onError(exception));
    }
  }

  private static GetCredentialException getCredentialExceptionOrDefault() {
    synchronized (lock) {
      return getCredentialException != null
          ? getCredentialException
          : new GetCredentialException(
              GetCredentialException.TYPE_NO_CREDENTIAL, "No credentials available.");
    }
  }

  /**
   * As on a device, a request whose signal is already cancelled is dropped unanswered, and is not
   * recorded as made.
   */
  private static boolean isCanceled(@Nullable CancellationSignal cancellationSignal) {
    return cancellationSignal != null && cancellationSignal.isCanceled();
  }

  @ForType(PrepareGetCredentialResponse.class)
  private interface PrepareGetCredentialResponseReflector {
    @Constructor
    PrepareGetCredentialResponse newPrepareGetCredentialResponse(
        PrepareGetCredentialResponseInternal responseInternal,
        @WithType("android.credentials.CredentialManager$GetCredentialTransportPendingUseCase")
            Object getCredentialTransport);
  }
}
