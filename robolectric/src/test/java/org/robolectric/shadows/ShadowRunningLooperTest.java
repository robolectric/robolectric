package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.robolectric.Shadows.shadowOf;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestName;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadow.api.Shadow;

@RunWith(AndroidJUnit4.class)
@LooperMode(LooperMode.Mode.RUNNING)
@Config(minSdk = UPSIDE_DOWN_CAKE)
public class ShadowRunningLooperTest {

  private static final long POST_DELAYED_TIME = 10;
  private static final Duration IDLE_DURATION = Duration.ofMillis(20);
  private static final long PAUSE_WAIT_TIMEOUT_MS = 20;

  // testName is used when creating background threads. Makes it
  // easier to debug exceptions on background threads when you
  // know what test they are associated with.
  @Rule public TestName testName = new TestName();
  private ExecutorService backgroundExecutor;

  // for tests that need to run on a Looper thread
  private Looper looper;
  private ExecutorService looperExecutor;

  @Before
  public void createHandlerThread() {
    backgroundExecutor =
        Executors.newSingleThreadExecutor(r -> new Thread(r, "bg-" + testName.getMethodName()));
    looper = Looper.getMainLooper();
    looperExecutor = new HandlerExecutor(Looper.getMainLooper());
  }

  @After
  public void quitHandlerThread() throws Exception {
    backgroundExecutor.shutdown();
    assertThat(backgroundExecutor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
  }

  @Test
  public void looperMode_isRunning() {
    assertThat(ShadowLooper.looperMode()).isEqualTo(LooperMode.Mode.RUNNING);
    assertThat(ShadowLooper.hasTestThread()).isTrue();
  }

  @Test
  public void mainLooper_runsOnSeparateThread() {
    assertThat(Looper.getMainLooper().getThread()).isNotSameInstanceAs(Thread.currentThread());
  }

  @Test
  public void handlerPostDelayed_executesNaturally() throws Exception {
    Handler mainHandler = new Handler(Looper.getMainLooper());
    CountDownLatch latch = new CountDownLatch(1);
    AtomicLong executionTime = new AtomicLong();
    long startTime = SystemClock.uptimeMillis();

    mainHandler.postDelayed(
        () -> {
          executionTime.set(SystemClock.uptimeMillis());
          latch.countDown();
        },
        POST_DELAYED_TIME);

    boolean completed = latch.await(2, TimeUnit.SECONDS);
    assertThat(completed).isTrue();
    assertThat(executionTime.get() - startTime).isAtLeast(POST_DELAYED_TIME);
  }

  @Test
  public void isPaused_returnsFalseByDefault() {
    ShadowLooper shadowMainLooper = shadowOf(Looper.getMainLooper());
    assertThat(shadowMainLooper.isPaused()).isFalse();
  }

  @Test
  public void unPause_succeeds() {
    ShadowLooper shadowMainLooper = shadowOf(Looper.getMainLooper());
    // unPause is expected to succeed as a no-op because the looper is already unpaused (running)
    shadowMainLooper.unPause();
    assertThat(shadowMainLooper.isPaused()).isFalse();
  }

  @Test
  public void pause_and_control_and_unpause() throws Exception {
    ShadowLooper shadowMainLooper = shadowOf(Looper.getMainLooper());
    Handler mainHandler = new Handler(Looper.getMainLooper());
    CountDownLatch pausedLatch = new CountDownLatch(1);

    shadowMainLooper.pause();
    assertThat(shadowMainLooper.isPaused()).isTrue();

    mainHandler.post(pausedLatch::countDown);
    // Task should not execute automatically while paused
    assertThat(pausedLatch.await(PAUSE_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isFalse();

    // Explicitly idle to process the queue while paused
    shadowMainLooper.idle();
    assertThat(pausedLatch.getCount()).isEqualTo(0);

    // Unpause and verify tasks execute automatically again
    shadowMainLooper.unPause();
    assertThat(shadowMainLooper.isPaused()).isFalse();

    AtomicBoolean unpausedExecuted = new AtomicBoolean(false);
    CountDownLatch latch = new CountDownLatch(1);
    mainHandler.post(() -> {
      unpausedExecuted.set(true);
      latch.countDown();
    });
    assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
    assertThat(unpausedExecuted.get()).isTrue();
  }

  @Test
  public void pauseLooper_and_unPauseLooper_static() throws Exception {
    Looper mainLooper = Looper.getMainLooper();
    ShadowLooper shadowMainLooper = shadowOf(mainLooper);

    ShadowLooper.pauseLooper(mainLooper);
    assertThat(shadowMainLooper.isPaused()).isTrue();

    ShadowLooper.unPauseLooper(mainLooper);
    assertThat(shadowMainLooper.isPaused()).isFalse();
  }

  @Test
  public void idle_drainsPendingTasks() {
    ShadowLooper shadowMainLooper = shadowOf(Looper.getMainLooper());
    Handler mainHandler = new Handler(Looper.getMainLooper());
    AtomicBoolean executed = new AtomicBoolean(false);

    mainHandler.post(() -> executed.set(true));
    shadowMainLooper.idle();

    assertThat(executed.get()).isTrue();
  }

  @Test
  public void idleMainLooper_static_drainsPendingTasks() {
    Handler mainHandler = new Handler(Looper.getMainLooper());
    AtomicBoolean executed = new AtomicBoolean(false);

    mainHandler.post(() -> executed.set(true));
    ShadowLooper.idleMainLooper();

    assertThat(executed.get()).isTrue();
  }

  @Test
  public void idleFor_timeAdvancesAndLooperDrained() {
    ShadowLooper shadowMainLooper = shadowOf(Looper.getMainLooper());
    Handler mainHandler = new Handler(Looper.getMainLooper());
    AtomicBoolean executed = new AtomicBoolean(false);

    mainHandler.postDelayed(() -> executed.set(true), POST_DELAYED_TIME);

    long start = SystemClock.uptimeMillis();
    shadowMainLooper.idleFor(IDLE_DURATION);
    long elapsed = SystemClock.uptimeMillis() - start;

    assertThat(elapsed).isAtLeast(IDLE_DURATION.toMillis());
    assertThat(executed.get()).isTrue();
  }

  @Test
  public void idleFor_emptyQueue_waitsForDuration() {
    ShadowLooper shadowMainLooper = shadowOf(Looper.getMainLooper());
    long start = SystemClock.uptimeMillis();
    shadowMainLooper.idleFor(IDLE_DURATION);
    long elapsed = SystemClock.uptimeMillis() - start;

    assertThat(elapsed).isAtLeast(IDLE_DURATION.toMillis());
  }

  /**
   * Verifies that {@link ShadowLooper#getNextScheduledTaskTime()} and {@link
   * ShadowLooper#getLastScheduledTaskTime()} inspect a running background looper's queue on its own
   * thread and return timestamps reflecting the scheduled future tasks.
   */
  @Test
  public void scheduledTaskTimes_reflectQueueState() {
    HandlerThread handlerThread = new HandlerThread("testHandlerThread");
    handlerThread.start();
    try {
      Looper looper = handlerThread.getLooper();
      ShadowLooper shadowLooper = shadowOf(looper);
      Handler handler = new Handler(looper);

      long now = SystemClock.uptimeMillis();
      handler.postAtTime(() -> {}, now + 1000);
      handler.postAtTime(() -> {}, now + 2000);

      Duration nextScheduledTime = shadowLooper.getNextScheduledTaskTime();
      Duration lastScheduledTime = shadowLooper.getLastScheduledTaskTime();

      assertThat(nextScheduledTime).isNotNull();
      assertThat(lastScheduledTime).isNotNull();
      assertThat(lastScheduledTime.toMillis()).isEqualTo(nextScheduledTime.toMillis() + 1000);
    } finally {
      handlerThread.quitSafely();
    }
  }

  @Test
  public void postSync_runsTaskSynchronouslyOnMainLooper() {
    ShadowPausedLooper shadowMainLooper = (ShadowPausedLooper) shadowOf(Looper.getMainLooper());
    AtomicBoolean executed = new AtomicBoolean(false);

    shadowMainLooper.postSync(() -> executed.set(true));

    assertThat(executed.get()).isTrue();
  }

  @Test
  public void runToEndOfTasks_drainsAllTasks() {
    ShadowLooper shadowMainLooper = shadowOf(Looper.getMainLooper());
    Handler mainHandler = new Handler(Looper.getMainLooper());
    AtomicBoolean executed = new AtomicBoolean(false);

    mainHandler.postDelayed(() -> executed.set(true), POST_DELAYED_TIME);
    shadowMainLooper.runToEndOfTasks();

    assertThat(executed.get()).isTrue();
  }

  @Test
  public void runToNextTask_advancesToNextTask() {
    ShadowLooper shadowMainLooper = shadowOf(Looper.getMainLooper());
    Handler mainHandler = new Handler(Looper.getMainLooper());
    AtomicBoolean firstExecuted = new AtomicBoolean(false);
    AtomicBoolean secondExecuted = new AtomicBoolean(false);

    mainHandler.postDelayed(() -> firstExecuted.set(true), 10);
    mainHandler.postDelayed(() -> secondExecuted.set(true), 20);

    shadowMainLooper.runToNextTask();

    assertThat(firstExecuted.get()).isTrue();
    shadowMainLooper.idle();
  }

  /**
   * Verifies that calling {@link ShadowPausedLooper#poll(long)} with an indefinite timeout ({@code
   * 0}) on an empty queue blocks until a background thread posts a message to this looper, then
   * wakes up so the posted message can be processed.
   */
  @Test
  public void poll_wakesUpWhenBackgroundThreadPostsMessage() throws Exception {
    runOnLooper(() -> {
      ShadowPausedLooper shadowLooper = Shadow.extract(looper);
      AtomicBoolean backgroundThreadPosted = new AtomicBoolean();
      AtomicBoolean foregroundThreadReceived = new AtomicBoolean();
      shadowLooper.idle();

      backgroundExecutor.execute(() -> {
        backgroundThreadPosted.set(true);
        new Handler(looper).post(() -> foregroundThreadReceived.set(true));
      });
      shadowLooper.poll(0);
      shadowLooper.idle();

      assertThat(backgroundThreadPosted.get()).isTrue();
      assertThat(foregroundThreadReceived.get()).isTrue();
    });
  }

  @Test
  public void poll_with_syncBarrier() throws Exception {
    runOnLooper(() -> {
      int barrier = looper.getQueue().postSyncBarrier();
      new Handler(looper).post(() -> {});
      ShadowPausedLooper shadowLooper = Shadow.extract(looper);
      try {
        // Unblocks on timeout while the synchronous message remains gated by the barrier.
        shadowLooper.poll(10);
        assertThat(shadowLooper.isIdle()).isTrue();
      } finally {
        looper.getQueue().removeSyncBarrier(barrier);
      }
      assertThat(shadowLooper.isIdle()).isFalse();
      shadowLooper.idle();
    });
  }

  @Test
  public void poll_notIdle() throws Exception {
    runOnLooper(() -> {
      ShadowPausedLooper shadowLooper = Shadow.extract(looper);
      new Handler(looper).post(() -> {});
      long timeoutMs = 5_000;
      long startTime = SystemClock.uptimeMillis();
      shadowLooper.poll(timeoutMs);
      assertThat(SystemClock.uptimeMillis() - startTime).isLessThan(timeoutMs);
      shadowLooper.idle();
    });
  }

  /**
   * Verifies that in {@code RUNNING} mode, {@link ShadowPausedLooper#poll(long)} with an indefinite
   * timeout ({@code 0}) waits until a future delayed message matures (when the queue is no longer
   * idle) rather than blocking indefinitely.
   */
  @Test
  public void poll_future_msg() throws Exception {
    runOnLooper(() -> {
      ShadowPausedLooper shadowLooper = Shadow.extract(looper);
      long startTime = SystemClock.uptimeMillis();
      new Handler(looper).postDelayed(() -> {}, POST_DELAYED_TIME);
      // poll(0) bounds its wait by the delayed message's target time; retry if timer
      // granularity wakes slightly early while the looper is still idle.
      while (shadowLooper.isIdle()) {
        shadowLooper.poll(0);
      }
      assertThat(SystemClock.uptimeMillis() - startTime).isAtLeast(POST_DELAYED_TIME);
      shadowLooper.idle();
    });
  }

  @Test
  public void poll_future_msg_timeout() throws Exception {
    runOnLooper(() -> {
      ShadowPausedLooper shadowLooper = Shadow.extract(looper);
      Handler handler = new Handler(looper);
      Runnable futureTask = () -> {};
      handler.postDelayed(futureTask, 1000);
      try {
        // poll(10) should unblock before the 1000 ms delayed message matures.
        shadowLooper.poll(10);
        assertThat(shadowLooper.isIdle()).isTrue();
      } finally {
        handler.removeCallbacks(futureTask);
      }
      shadowLooper.idle();
    });
  }

  @Test
  public void poll_removeSyncBarrier() throws Exception {
    runOnLooper(() -> {
      int barrier = looper.getQueue().postSyncBarrier();
      // post a message blocked by a sync barrier
      new Handler(looper).post(() -> {});
      ShadowPausedLooper shadowLooper = Shadow.extract(looper);
      backgroundExecutor.execute(() -> {
        try {
          // give time for poll to block
          Thread.sleep(10);
        } catch (InterruptedException e) {
          // ignore
        }
        looper.getQueue().removeSyncBarrier(barrier);
      });

      // should not block forever
      shadowLooper.poll(0);
      shadowLooper.idle();
    });
  }

  @Test
  public void resetScheduler_throwsUnsupportedOperationException() {
    ShadowLooper shadowMainLooper = shadowOf(Looper.getMainLooper());
    assertThrows(UnsupportedOperationException.class, shadowMainLooper::resetScheduler);
  }

  @Test
  public void reset_throwsUnsupportedOperationException() {
    ShadowLooper shadowMainLooper = shadowOf(Looper.getMainLooper());
    assertThrows(UnsupportedOperationException.class, shadowMainLooper::reset);
  }

  @Test
  public void idleConstantly_throwsUnsupportedOperationException() {
    ShadowLooper shadowMainLooper = shadowOf(Looper.getMainLooper());
    assertThrows(UnsupportedOperationException.class, () -> shadowMainLooper.idleConstantly(true));
  }

  @Test
  public void runUntilEmpty_throwsUnsupportedOperationException() {
    ShadowLooper shadowMainLooper = shadowOf(Looper.getMainLooper());
    assertThrows(UnsupportedOperationException.class, shadowMainLooper::runUntilEmpty);
  }

  @Test
  public void idleFor_withReentrantIdle_doesNotDeadlock() throws Exception {
    runOnLooper(() -> {
      ShadowPausedLooper shadowLooper = Shadow.extract(looper);
      Handler handler = new Handler(looper);
      AtomicBoolean secondTaskRan = new AtomicBoolean(false);

      handler.post(() -> {
        SystemClock.sleep(IDLE_DURATION.toMillis());
        shadowLooper.idle();
      });
      handler.post(() -> secondTaskRan.set(true));

      shadowLooper.idleFor(IDLE_DURATION);
      assertThat(secondTaskRan.get()).isTrue();
    });
  }

  @Test
  public void postSync_withReentrantIdle_doesNotDeadlock() throws Exception {
    runOnLooper(() -> {
      ShadowPausedLooper shadowLooper = Shadow.extract(looper);
      Handler handler = new Handler(looper);
      AtomicBoolean syncedTaskRan = new AtomicBoolean(false);

      handler.post(shadowLooper::idle);
      shadowLooper.postSync(() -> syncedTaskRan.set(true));

      assertThat(syncedTaskRan.get()).isTrue();
    });
  }

  @Test
  public void idleFor_withPersistentIdleHandler_doesNotDoubleInvoke() throws Exception {
    runOnLooper(() -> {
      ShadowPausedLooper shadowLooper = Shadow.extract(looper);
      Handler handler = new Handler(looper);
      AtomicInteger idleCount = new AtomicInteger(0);
      looper
          .getQueue()
          .addIdleHandler(() -> {
            idleCount.incrementAndGet();
            return true;
          });

      handler.post(() -> {});
      shadowLooper.idleFor(Duration.ofMillis(50));

      assertThat(idleCount.get()).isAtLeast(1);
      assertThat(idleCount.get()).isAtMost(2);
    });
  }

  private void runOnLooper(Runnable runnable) throws Exception {
    looperExecutor.submit(runnable).get(5, TimeUnit.SECONDS);
  }

  private static class HandlerExecutor extends AbstractExecutorService {
    private final Handler handler;

    HandlerExecutor(Handler handler) {
      this.handler = handler;
    }

    HandlerExecutor(Looper looper) {
      this(new Handler(looper));
    }

    @Override
    public void execute(Runnable command) {
      handler.post(command);
    }

    @Override
    public void shutdown() {
      throw new UnsupportedOperationException();
    }

    @Override
    public List<Runnable> shutdownNow() {
      throw new UnsupportedOperationException();
    }

    @Override
    public boolean isShutdown() {
      throw new UnsupportedOperationException();
    }

    @Override
    public boolean isTerminated() {
      throw new UnsupportedOperationException();
    }

    @Override
    public boolean awaitTermination(long timeout, TimeUnit unit) {
      throw new UnsupportedOperationException();
    }
  }
}
