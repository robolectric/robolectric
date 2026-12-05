package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static com.google.common.truth.Truth.assertThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertThrows;

import android.content.Context;
import android.os.CancellationSignal;
import android.os.IProfilingService;
import android.os.ProfilingFrameworkInitializer;
import android.os.ProfilingManager;
import android.os.ProfilingResult;
import android.os.ProfilingServiceManager;
import android.os.ProfilingTrigger;
import android.os.ServiceManager;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.google.common.collect.ImmutableList;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * Unit tests for {@link ShadowProfilingManager} and {@link ShadowProfilingFrameworkInitializer}.
 */
@RunWith(AndroidJUnit4.class)
@Config(minSdk = VANILLA_ICE_CREAM)
public final class ShadowProfilingManagerTest {

  private Context context;
  private ProfilingManager profilingManager;

  @Before
  public void setUp() {
    context = ApplicationProvider.getApplicationContext();
    profilingManager = context.getSystemService(ProfilingManager.class);
  }

  @Test
  public void getSystemService_returnsProfilingManager() {
    assertThat(profilingManager).isNotNull();
  }

  @Test
  public void getProfilingServiceManager_cachesInstanceUntilReset() {
    ProfilingServiceManager instance1 = ProfilingFrameworkInitializer.getProfilingServiceManager();
    ProfilingServiceManager instance2 = ProfilingFrameworkInitializer.getProfilingServiceManager();

    assertThat(instance1).isNotNull();
    assertThat(instance2).isSameInstanceAs(instance1);

    ShadowProfilingFrameworkInitializer.reset();

    assertThat(ProfilingFrameworkInitializer.getProfilingServiceManager())
        .isNotSameInstanceAs(instance1);
  }

  @Test
  public void requestProfiling_completeNextRequest_deliversToPerRequestAndGeneralListeners()
      throws Exception {
    byte[] expectedBytes = "manual-heap-dump".getBytes(UTF_8);
    List<ProfilingResult> generalResults = new ArrayList<>();
    List<ProfilingResult> perRequestResults = new ArrayList<>();
    profilingManager.registerForAllProfilingResults(Runnable::run, generalResults::add);
    profilingManager.requestProfiling(
        ProfilingManager.PROFILING_TYPE_SYSTEM_TRACE,
        /* parameters= */ null,
        "manual-tag",
        /* cancellationSignal= */ null,
        Runnable::run,
        perRequestResults::add);

    boolean completed = ShadowProfilingManager.completeNextRequest(expectedBytes);

    assertThat(completed).isTrue();
    assertThat(perRequestResults).hasSize(1);
    assertThat(generalResults).hasSize(1);
    ProfilingResult perRequest = perRequestResults.get(0);
    assertThat(perRequest.getErrorCode()).isEqualTo(ProfilingResult.ERROR_NONE);
    assertThat(perRequest.getTag()).isEqualTo("manual-tag");
    assertThat(perRequest.getResultFilePath()).isNotNull();
    assertThat(Files.readAllBytes(new File(perRequest.getResultFilePath()).toPath()))
        .isEqualTo(expectedBytes);
    assertThat(generalResults.get(0).getResultFilePath()).isEqualTo(perRequest.getResultFilePath());
    assertThat(ShadowProfilingManager.completeNextRequest()).isFalse();
  }

  @Test
  public void requestProfiling_completeNextRequest_defaultBytes_deliversNonEmptyTraceFile() {
    List<ProfilingResult> perRequestResults = new ArrayList<>();
    profilingManager.requestProfiling(
        ProfilingManager.PROFILING_TYPE_SYSTEM_TRACE,
        /* parameters= */ null,
        "default-bytes-tag",
        /* cancellationSignal= */ null,
        Runnable::run,
        perRequestResults::add);

    boolean completed = ShadowProfilingManager.completeNextRequest();

    assertThat(completed).isTrue();
    assertThat(perRequestResults).hasSize(1);
    ProfilingResult result = perRequestResults.get(0);
    assertThat(result.getErrorCode()).isEqualTo(ProfilingResult.ERROR_NONE);
    assertThat(result.getResultFilePath()).isNotNull();
    File resultFile = new File(result.getResultFilePath());
    assertThat(resultFile.exists()).isTrue();
    assertThat(resultFile.length()).isGreaterThan(0L);
  }

  @Test
  public void requestProfiling_completeNextRequestWithError_deliversErrorCodeAndMessage() {
    List<ProfilingResult> perRequestResults = new ArrayList<>();
    profilingManager.requestProfiling(
        ProfilingManager.PROFILING_TYPE_SYSTEM_TRACE,
        /* parameters= */ null,
        "failing-tag",
        /* cancellationSignal= */ null,
        Runnable::run,
        perRequestResults::add);

    boolean completed =
        ShadowProfilingManager.completeNextRequestWithError(
            ProfilingResult.ERROR_FAILED_EXECUTING, "Trace daemon busy");

    assertThat(completed).isTrue();
    assertThat(perRequestResults).hasSize(1);
    ProfilingResult result = perRequestResults.get(0);
    assertThat(result.getErrorCode()).isEqualTo(ProfilingResult.ERROR_FAILED_EXECUTING);
    assertThat(result.getErrorMessage()).isEqualTo("Trace daemon busy");
    assertThat(result.getTag()).isEqualTo("failing-tag");
    assertErrorResultFilePath(result);
  }

  @Test
  public void requestProfiling_cancelledSignal_doesNotCompleteOrDeliver() {
    List<ProfilingResult> perRequestResults = new ArrayList<>();
    CancellationSignal cancellationSignal = new CancellationSignal();
    profilingManager.requestProfiling(
        ProfilingManager.PROFILING_TYPE_SYSTEM_TRACE,
        /* parameters= */ null,
        "cancelled-tag",
        cancellationSignal,
        Runnable::run,
        perRequestResults::add);

    cancellationSignal.cancel();

    assertThat(ShadowProfilingManager.completeNextRequest()).isFalse();
    assertThat(perRequestResults).isEmpty();
  }

  @Test
  public void unregisterForAllProfilingResults_requestProfiling_stopsDeliveryToGeneralListener() {
    List<ProfilingResult> generalResults = new ArrayList<>();
    List<ProfilingResult> perRequestResults = new ArrayList<>();
    Consumer<ProfilingResult> generalListener = generalResults::add;
    profilingManager.registerForAllProfilingResults(Runnable::run, generalListener);
    profilingManager.unregisterForAllProfilingResults(generalListener);
    profilingManager.requestProfiling(
        ProfilingManager.PROFILING_TYPE_SYSTEM_TRACE,
        /* parameters= */ null,
        "after-unregister-tag",
        /* cancellationSignal= */ null,
        Runnable::run,
        perRequestResults::add);

    boolean completed = ShadowProfilingManager.completeNextRequest();

    assertThat(completed).isTrue();
    assertThat(perRequestResults).hasSize(1);
    assertThat(generalResults).isEmpty();
  }

  @Test
  public void reset_clearsPendingRequestsAndCallbacks() {
    List<ProfilingResult> results = new ArrayList<>();
    profilingManager.registerForAllProfilingResults(Runnable::run, results::add);
    profilingManager.requestProfiling(
        ProfilingManager.PROFILING_TYPE_SYSTEM_TRACE,
        /* parameters= */ null,
        "pending-before-reset",
        /* cancellationSignal= */ null,
        Runnable::run,
        results::add);

    ShadowProfilingManager.reset();

    assertThat(ShadowProfilingManager.completeNextRequest()).isFalse();
    assertThat(results).isEmpty();
  }

  @Test
  public void helperValidation_invalidArguments_throwsExpectedExceptions() {
    String packageName = context.getPackageName();

    assertThrows(
        NullPointerException.class,
        () ->
            ShadowProfilingManager.triggerProfilingResult(
                /* packageName= */ null, /* triggerType= */ 1, "tag", "data".getBytes(UTF_8)));
    assertThrows(
        NullPointerException.class,
        () ->
            ShadowProfilingManager.triggerProfilingResult(
                packageName, /* triggerType= */ 1, "tag", /* traceData= */ null));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            ShadowProfilingManager.triggerProfilingResult(
                packageName, /* triggerType= */ 1, "tag", new byte[0]));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            ShadowProfilingManager.triggerProfilingError(
                packageName, /* triggerType= */ 1, ProfilingResult.ERROR_NONE, "tag", "msg"));
    assertThrows(
        IllegalArgumentException.class,
        () -> ShadowProfilingManager.completeNextRequest(new byte[0]));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            ShadowProfilingManager.completeNextRequestWithError(ProfilingResult.ERROR_NONE, "msg"));
  }

  @Test
  @Config(minSdk = BAKLAVA)
  public void requestProfiling_completeNextRequest_setsTriggerTypeNone() {
    List<ProfilingResult> results = new ArrayList<>();
    profilingManager.requestProfiling(
        ProfilingManager.PROFILING_TYPE_SYSTEM_TRACE,
        /* parameters= */ null,
        "manual-tag",
        /* cancellationSignal= */ null,
        Runnable::run,
        results::add);

    boolean completed = ShadowProfilingManager.completeNextRequest();

    assertThat(completed).isTrue();
    assertThat(results).hasSize(1);
    assertThat(results.get(0).getTriggerType()).isEqualTo(ProfilingTrigger.TRIGGER_TYPE_NONE);
  }

  @Test
  @Config(minSdk = BAKLAVA)
  public void requestProfiling_completeNextRequestWithError_setsTriggerTypeNone() {
    List<ProfilingResult> results = new ArrayList<>();
    profilingManager.requestProfiling(
        ProfilingManager.PROFILING_TYPE_SYSTEM_TRACE,
        /* parameters= */ null,
        "error-tag",
        /* cancellationSignal= */ null,
        Runnable::run,
        results::add);

    boolean completed =
        ShadowProfilingManager.completeNextRequestWithError(
            ProfilingResult.ERROR_FAILED_EXECUTING, "Trace daemon busy");

    assertThat(completed).isTrue();
    assertThat(results).hasSize(1);
    assertThat(results.get(0).getTriggerType()).isEqualTo(ProfilingTrigger.TRIGGER_TYPE_NONE);
  }

  @Test
  @Config(minSdk = BAKLAVA)
  public void triggerProfilingResult_registeredTrigger_deliversResultWithTraceFile()
      throws Exception {
    byte[] expectedBytes = "proto-trace-payload".getBytes(UTF_8);
    List<ProfilingResult> results = new ArrayList<>();
    profilingManager.addProfilingTriggers(
        ImmutableList.of(
            new ProfilingTrigger.Builder(ProfilingTrigger.TRIGGER_TYPE_ANR).build(),
            new ProfilingTrigger.Builder(ProfilingTrigger.TRIGGER_TYPE_APP_FULLY_DRAWN).build()));
    profilingManager.registerForAllProfilingResults(Runnable::run, results::add);

    boolean delivered =
        ShadowProfilingManager.triggerProfilingResult(
            context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_ANR, "anr-tag", expectedBytes);

    assertThat(delivered).isTrue();
    assertThat(results).hasSize(1);
    ProfilingResult result = results.get(0);
    assertThat(result.getErrorCode()).isEqualTo(ProfilingResult.ERROR_NONE);
    assertThat(result.getTag()).isEqualTo("anr-tag");
    assertThat(result.getTriggerType()).isEqualTo(ProfilingTrigger.TRIGGER_TYPE_ANR);
    assertThat(result.getResultFilePath()).isNotNull();
    File resultFile = new File(result.getResultFilePath());
    assertThat(resultFile.exists()).isTrue();
    assertThat(Files.readAllBytes(resultFile.toPath())).isEqualTo(expectedBytes);
  }

  @Test
  @Config(minSdk = BAKLAVA)
  public void triggerProfilingResult_defaultBytes_deliversNonEmptyTraceFile() {
    List<ProfilingResult> results = new ArrayList<>();
    profilingManager.addProfilingTriggers(
        ImmutableList.of(
            new ProfilingTrigger.Builder(ProfilingTrigger.TRIGGER_TYPE_APP_FULLY_DRAWN).build()));
    profilingManager.registerForAllProfilingResults(Runnable::run, results::add);

    boolean delivered =
        ShadowProfilingManager.triggerProfilingResult(
            context.getPackageName(),
            ProfilingTrigger.TRIGGER_TYPE_APP_FULLY_DRAWN,
            "fully-drawn-tag");

    assertThat(delivered).isTrue();
    assertThat(results).hasSize(1);
    ProfilingResult result = results.get(0);
    assertThat(result.getErrorCode()).isEqualTo(ProfilingResult.ERROR_NONE);
    assertThat(result.getTriggerType()).isEqualTo(ProfilingTrigger.TRIGGER_TYPE_APP_FULLY_DRAWN);
    File resultFile = new File(result.getResultFilePath());
    assertThat(resultFile.exists()).isTrue();
    assertThat(resultFile.length()).isGreaterThan(0L);
  }

  @Test
  @Config(minSdk = BAKLAVA)
  public void triggerProfilingResult_unregisteredTrigger_returnsFalseAndDoesNotDeliver() {
    List<ProfilingResult> results = new ArrayList<>();
    profilingManager.addProfilingTriggers(
        ImmutableList.of(
            new ProfilingTrigger.Builder(ProfilingTrigger.TRIGGER_TYPE_APP_FULLY_DRAWN).build()));
    profilingManager.registerForAllProfilingResults(Runnable::run, results::add);

    boolean delivered =
        ShadowProfilingManager.triggerProfilingResult(
            context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_ANR, "ignored");

    assertThat(delivered).isFalse();
    assertThat(results).isEmpty();
  }

  @Test
  @Config(minSdk = BAKLAVA)
  public void triggerProfilingResult_noRegisteredCallback_returnsFalse() {
    profilingManager.addProfilingTriggers(
        ImmutableList.of(
            new ProfilingTrigger.Builder(ProfilingTrigger.TRIGGER_TYPE_APP_FULLY_DRAWN).build()));

    boolean delivered =
        ShadowProfilingManager.triggerProfilingResult(
            context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_APP_FULLY_DRAWN, "no-callback");

    assertThat(delivered).isFalse();
  }

  @Test
  @Config(minSdk = BAKLAVA)
  public void removeProfilingTriggersByType_stopsRemovedTypeWhilePreservingOtherTriggers() {
    List<ProfilingResult> results = new ArrayList<>();
    profilingManager.addProfilingTriggers(
        ImmutableList.of(
            new ProfilingTrigger.Builder(ProfilingTrigger.TRIGGER_TYPE_ANR).build(),
            new ProfilingTrigger.Builder(ProfilingTrigger.TRIGGER_TYPE_APP_FULLY_DRAWN).build()));
    profilingManager.registerForAllProfilingResults(Runnable::run, results::add);

    profilingManager.removeProfilingTriggersByType(new int[] {ProfilingTrigger.TRIGGER_TYPE_ANR});

    assertThat(
            ShadowProfilingManager.triggerProfilingResult(
                context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_ANR, "removed"))
        .isFalse();
    assertThat(
            ShadowProfilingManager.triggerProfilingResult(
                context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_APP_FULLY_DRAWN, "kept"))
        .isTrue();
    assertThat(results).hasSize(1);
    assertThat(results.get(0).getTriggerType())
        .isEqualTo(ProfilingTrigger.TRIGGER_TYPE_APP_FULLY_DRAWN);
  }

  @Test
  @Config(minSdk = BAKLAVA)
  public void clearProfilingTriggers_stopsDeliveryForAllTriggers() {
    List<ProfilingResult> results = new ArrayList<>();
    profilingManager.addProfilingTriggers(
        ImmutableList.of(
            new ProfilingTrigger.Builder(ProfilingTrigger.TRIGGER_TYPE_ANR).build(),
            new ProfilingTrigger.Builder(ProfilingTrigger.TRIGGER_TYPE_APP_FULLY_DRAWN).build()));
    profilingManager.registerForAllProfilingResults(Runnable::run, results::add);

    profilingManager.clearProfilingTriggers();

    assertThat(
            ShadowProfilingManager.triggerProfilingResult(
                context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_ANR, "cleared-1"))
        .isFalse();
    assertThat(
            ShadowProfilingManager.triggerProfilingResult(
                context.getPackageName(),
                ProfilingTrigger.TRIGGER_TYPE_APP_FULLY_DRAWN,
                "cleared-2"))
        .isFalse();
    assertThat(results).isEmpty();
  }

  @Test
  @Config(minSdk = BAKLAVA)
  public void triggerProfilingError_registeredTrigger_deliversErrorCodeAndMessage() {
    List<ProfilingResult> results = new ArrayList<>();
    profilingManager.addProfilingTriggers(
        ImmutableList.of(new ProfilingTrigger.Builder(ProfilingTrigger.TRIGGER_TYPE_ANR).build()));
    profilingManager.registerForAllProfilingResults(Runnable::run, results::add);

    boolean delivered =
        ShadowProfilingManager.triggerProfilingError(
            context.getPackageName(),
            ProfilingTrigger.TRIGGER_TYPE_ANR,
            ProfilingResult.ERROR_FAILED_RATE_LIMIT_PROCESS,
            "rate-limited",
            "Process rate limit exceeded");

    assertThat(delivered).isTrue();
    assertThat(results).hasSize(1);
    ProfilingResult result = results.get(0);
    assertThat(result.getErrorCode()).isEqualTo(ProfilingResult.ERROR_FAILED_RATE_LIMIT_PROCESS);
    assertThat(result.getErrorMessage()).isEqualTo("Process rate limit exceeded");
    assertThat(result.getTag()).isEqualTo("rate-limited");
    assertThat(result.getTriggerType()).isEqualTo(ProfilingTrigger.TRIGGER_TYPE_ANR);
    assertErrorResultFilePath(result);
  }

  @Test
  @Config(minSdk = BAKLAVA)
  public void unregisterForAllProfilingResults_stopsDeliveryToRemovedGeneralListener() {
    List<ProfilingResult> results = new ArrayList<>();
    Consumer<ProfilingResult> listener = results::add;
    profilingManager.addProfilingTriggers(
        ImmutableList.of(new ProfilingTrigger.Builder(ProfilingTrigger.TRIGGER_TYPE_ANR).build()));
    profilingManager.registerForAllProfilingResults(Runnable::run, listener);

    profilingManager.unregisterForAllProfilingResults(listener);

    assertThat(
            ShadowProfilingManager.triggerProfilingResult(
                context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_ANR, "after-unregister"))
        .isTrue();
    assertThat(results).isEmpty();
  }

  @Test
  @Config(minSdk = BAKLAVA)
  public void reset_clearsRegisteredTriggers() {
    List<ProfilingResult> results = new ArrayList<>();
    profilingManager.addProfilingTriggers(
        ImmutableList.of(new ProfilingTrigger.Builder(ProfilingTrigger.TRIGGER_TYPE_ANR).build()));
    profilingManager.registerForAllProfilingResults(Runnable::run, results::add);

    ShadowProfilingManager.reset();

    assertThat(
            ShadowProfilingManager.triggerProfilingResult(
                context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_ANR, "after-reset"))
        .isFalse();
    assertThat(results).isEmpty();
  }

  @Test
  @Config(minSdk = CINNAMON_BUN)
  public void addAllProfilingTriggers_enablesValidRequestTriggersAndRejectsInvalid() {
    List<ProfilingResult> results = new ArrayList<>();
    profilingManager.addAllProfilingTriggers();
    profilingManager.registerForAllProfilingResults(Runnable::run, results::add);

    boolean invalidDelivered =
        ShadowProfilingManager.triggerProfilingResult(
            context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_NONE, "invalid");
    boolean anomalyDelivered =
        ShadowProfilingManager.triggerProfilingResult(
            context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_ANOMALY, "anomaly");
    boolean oomDelivered =
        ShadowProfilingManager.triggerProfilingResult(
            context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_OOM, "oom");

    assertThat(invalidDelivered).isFalse();
    assertThat(anomalyDelivered).isTrue();
    assertThat(oomDelivered).isTrue();
    assertThat(results).hasSize(2);
    assertThat(results.get(0).getTriggerType()).isEqualTo(ProfilingTrigger.TRIGGER_TYPE_ANOMALY);
    assertThat(results.get(1).getTriggerType()).isEqualTo(ProfilingTrigger.TRIGGER_TYPE_OOM);
  }

  @Test
  @Config(minSdk = CINNAMON_BUN)
  public void addAllProfilingTriggers_remainsActiveAfterRemoveProfilingTriggersByType() {
    List<ProfilingResult> results = new ArrayList<>();
    profilingManager.addAllProfilingTriggers();
    profilingManager.registerForAllProfilingResults(Runnable::run, results::add);

    profilingManager.removeProfilingTriggersByType(
        new int[] {ProfilingTrigger.TRIGGER_TYPE_ANOMALY});

    assertThat(
            ShadowProfilingManager.triggerProfilingResult(
                context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_ANOMALY, "still-enabled"))
        .isTrue();
    assertThat(results).hasSize(1);
    assertThat(results.get(0).getTriggerType()).isEqualTo(ProfilingTrigger.TRIGGER_TYPE_ANOMALY);
  }

  @Test
  @Config(minSdk = CINNAMON_BUN)
  public void clearProfilingTriggers_clearsAddAllProfilingTriggers() {
    List<ProfilingResult> results = new ArrayList<>();
    profilingManager.addAllProfilingTriggers();
    profilingManager.registerForAllProfilingResults(Runnable::run, results::add);

    profilingManager.clearProfilingTriggers();

    assertThat(
            ShadowProfilingManager.triggerProfilingResult(
                context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_ANOMALY, "cleared-anomaly"))
        .isFalse();
    assertThat(
            ShadowProfilingManager.triggerProfilingResult(
                context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_OOM, "cleared-oom"))
        .isFalse();
    assertThat(results).isEmpty();
  }

  @Test
  @Config(minSdk = CINNAMON_BUN)
  public void isTriggerRegistered_reflectsRegisteredAndAllTriggerStates() throws Exception {
    IProfilingService service =
        IProfilingService.Stub.asInterface(ServiceManager.getService("profiling_service"));

    profilingManager.addProfilingTriggers(
        ImmutableList.of(new ProfilingTrigger.Builder(ProfilingTrigger.TRIGGER_TYPE_OOM).build()));

    assertThat(
            service.isTriggerRegistered(
                /* uid= */ 0, context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_OOM))
        .isTrue();
    assertThat(
            service.isTriggerRegistered(
                /* uid= */ 0, context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_ANOMALY))
        .isFalse();

    profilingManager.addAllProfilingTriggers();

    assertThat(
            service.isTriggerRegistered(
                /* uid= */ 0, context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_ANOMALY))
        .isTrue();
    assertThat(
            service.isTriggerRegistered(
                /* uid= */ 0, context.getPackageName(), ProfilingTrigger.TRIGGER_TYPE_NONE))
        .isFalse();
  }

  private void assertErrorResultFilePath(ProfilingResult result) {
    int apiLevel = RuntimeEnvironment.getApiLevel();
    if (apiLevel == BAKLAVA || apiLevel == CINNAMON_BUN) {
      // Android 16 and 17 ProfilingManager concatenate getAppFileDir() + resultFile without
      // checking for null on error results.
      assertThat(result.getResultFilePath()).isEqualTo(context.getFilesDir().getPath() + "null");
    } else {
      assertThat(result.getResultFilePath()).isNull();
    }
  }
}
