package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static java.util.Objects.requireNonNull;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.credentials.ClearCredentialStateRequest;
import android.credentials.CreateCredentialException;
import android.credentials.CreateCredentialRequest;
import android.credentials.CreateCredentialResponse;
import android.credentials.CredentialManager;
import android.credentials.GetCredentialException;
import android.credentials.GetCredentialRequest;
import android.credentials.GetCredentialResponse;
import android.credentials.IClearCredentialStateCallback;
import android.credentials.ICreateCredentialCallback;
import android.credentials.IGetCredentialCallback;
import android.credentials.IPrepareGetCredentialCallback;
import android.credentials.PrepareGetCredentialResponse;
import android.credentials.PrepareGetCredentialResponseInternal;
import android.os.CancellationSignal;
import android.os.ICancellationSignal;
import android.os.OutcomeReceiver;
import android.os.RemoteException;
import java.util.HashSet;
import java.util.concurrent.Executor;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Resetter;

/**
 * Sets the answers {@link CredentialManager} gives.
 *
 * <p>The framework's own {@link CredentialManager} runs, over a stand-in for the system's
 * credential service. By default the service answers each request at once, as a device with no
 * credential provider does: {@code getCredential} with {@link
 * GetCredentialException#TYPE_NO_CREDENTIAL}, {@code prepareGetCredential} with a response that has
 * no results, {@code createCredential} with {@link
 * CreateCredentialException#TYPE_NO_CREATE_OPTIONS}, and {@code clearCredentialState} with success.
 * On a device other answers come from a credential provider and the user's choice, which an app
 * cannot set through Android APIs, so a test sets them here.
 */
@Implements(value = CredentialManager.class, minSdk = UPSIDE_DOWN_CAKE)
public class ShadowCredentialManager {

  private static final Object lock = new Object();

  private static GetCredentialResponse getCredentialResponse;
  private static GetCredentialException getCredentialException;
  private static CreateCredentialResponse createCredentialResponse;
  private static CreateCredentialException createCredentialException;

  @Resetter
  public static void reset() {
    synchronized (lock) {
      getCredentialResponse = null;
      getCredentialException = null;
      createCredentialResponse = null;
      createCredentialException = null;
    }
  }

  /**
   * Answers a prepared request as {@code getCredential} answers any other. The framework would
   * start the system's credential selector here, which Robolectric does not have.
   */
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
    if (cancellationSignal != null && cancellationSignal.isCanceled()) {
      return;
    }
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
   * Sets the type and message of the exception {@code getCredential} answers with, {@link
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
   * Sets the type and message of the exception {@code createCredential} answers with; {@link
   * CreateCredentialException#TYPE_NO_CREATE_OPTIONS} by default. Clears a response set with {@link
   * #setCreateCredentialResponse}.
   */
  public static void setCreateCredentialException(CreateCredentialException exception) {
    synchronized (lock) {
      createCredentialException = exception;
      createCredentialResponse = null;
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
   * Delegate for {@link android.credentials.ICredentialManager}, the system's credential service.
   */
  static class ServiceDelegate {

    public ICancellationSignal executeGetCredential(
        GetCredentialRequest request, IGetCredentialCallback callback, String callingPackage)
        throws RemoteException {
      GetCredentialResponse response;
      GetCredentialException exception;
      synchronized (lock) {
        response = getCredentialResponse;
        exception = getCredentialExceptionOrDefault();
      }
      if (response != null) {
        callback.onResponse(response);
      } else {
        callback.onError(exception.getType(), exception.getMessage());
      }
      return null;
    }

    public ICancellationSignal executePrepareGetCredential(
        GetCredentialRequest request,
        IPrepareGetCredentialCallback prepareGetCredentialCallback,
        IGetCredentialCallback getCredentialCallback,
        String callingPackage)
        throws RemoteException {
      GetCredentialException exception;
      synchronized (lock) {
        exception = getCredentialException;
      }
      if (exception != null) {
        prepareGetCredentialCallback.onError(exception.getType(), exception.getMessage());
        return null;
      }
      boolean hasQueryApiPermission =
          RuntimeEnvironment.getApplication()
                  .checkSelfPermission(
                      Manifest.permission.CREDENTIAL_MANAGER_QUERY_CANDIDATE_CREDENTIALS)
              == PackageManager.PERMISSION_GRANTED;
      prepareGetCredentialCallback.onResponse(
          new PrepareGetCredentialResponseInternal(
              hasQueryApiPermission,
              /* credentialResultTypes= */ new HashSet<>(),
              /* hasAuthenticationResults= */ false,
              /* hasRemoteResults= */ false,
              /* pendingIntent= */ null));
      return null;
    }

    public ICancellationSignal executeCreateCredential(
        CreateCredentialRequest request, ICreateCredentialCallback callback, String callingPackage)
        throws RemoteException {
      CreateCredentialResponse response;
      CreateCredentialException exception;
      synchronized (lock) {
        response = createCredentialResponse;
        exception =
            createCredentialException != null
                ? createCredentialException
                : new CreateCredentialException(
                    CreateCredentialException.TYPE_NO_CREATE_OPTIONS,
                    "No create options available.");
      }
      if (response != null) {
        callback.onResponse(response);
      } else {
        callback.onError(exception.getType(), exception.getMessage());
      }
      return null;
    }

    public ICancellationSignal clearCredentialState(
        ClearCredentialStateRequest request,
        IClearCredentialStateCallback callback,
        String callingPackage)
        throws RemoteException {
      callback.onSuccess();
      return null;
    }
  }
}
