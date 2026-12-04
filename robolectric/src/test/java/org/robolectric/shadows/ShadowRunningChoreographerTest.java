package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

/** Integration test for Choreographer in RUNNING mode. */
@RunWith(AndroidJUnit4.class)
@LooperMode(LooperMode.Mode.RUNNING)
@Config(minSdk = UPSIDE_DOWN_CAKE)
public class ShadowRunningChoreographerTest {

  @Test
  public void postFrameCallback_runsCallback() throws InterruptedException {
    CountDownLatch latch = new CountDownLatch(1);
    new Handler(Looper.getMainLooper())
        .post(() ->
            Choreographer.getInstance().postFrameCallback(frameTimeNanos -> latch.countDown()));

    boolean completed = latch.await(1, TimeUnit.SECONDS);
    assertThat(completed).isTrue();
  }

  @Test
  public void setFrameDelay_controlsFrameInterval() throws InterruptedException {
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(50));
    assertThat(ShadowChoreographer.getFrameDelay()).isEqualTo(Duration.ofMillis(50));

    FrameRecorder recorder = new FrameRecorder(2);
    recorder.startOn(Looper.getMainLooper());

    assertThat(recorder.await(1, TimeUnit.SECONDS)).isTrue();
    long deltaMillis =
        Duration.ofNanos(recorder.frameTimesNanos.get(1) - recorder.frameTimesNanos.get(0))
            .toMillis();
    assertThat(deltaMillis).isAtLeast(45L);
  }

  /**
   * Verifies that per-thread {@link Choreographer} instances on the main looper and a background
   * {@link HandlerThread} schedule and dispatch frames independently at the configured frame
   * interval, including while the main looper is paused.
   */
  @Test
  public void multipleChoreographers_mainAndBackgroundLooper_runIndependently()
      throws InterruptedException {
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(30));
    HandlerThread bgThread = new HandlerThread("bg-choreographer");
    bgThread.start();
    ShadowLooper shadowMainLooper = shadowOf(Looper.getMainLooper());
    shadowMainLooper.pause();
    try {
      long startMillis = SystemClock.uptimeMillis();
      FrameRecorder mainRecorder = new FrameRecorder(3);
      FrameRecorder bgRecorder = new FrameRecorder(3);

      mainRecorder.startOn(Looper.getMainLooper());
      bgRecorder.startOn(bgThread.getLooper());

      // Background Choreographer delivers frames at the expected 30ms cadence even while the main
      // looper is paused.
      assertThat(bgRecorder.await(2, TimeUnit.SECONDS)).isTrue();
      assertThat(bgRecorder.lastCallbackThread.get()).isSameInstanceAs(bgThread);
      assertThat(bgRecorder.frameTimesNanos).hasSize(3);
      assertThat(Duration.ofNanos(bgRecorder.frameTimesNanos.get(0)).toMillis())
          .isAtLeast(startMillis);
      assertThat(
              Duration.ofNanos(
                      bgRecorder.frameTimesNanos.get(1) - bgRecorder.frameTimesNanos.get(0))
                  .toMillis())
          .isAtLeast(25L);
      assertThat(
              Duration.ofNanos(
                      bgRecorder.frameTimesNanos.get(2) - bgRecorder.frameTimesNanos.get(1))
                  .toMillis())
          .isAtLeast(25L);
      assertThat(mainRecorder.frameTimesNanos).isEmpty();

      // Unpausing the main looper allows its Choreographer to deliver its frames at the expected
      // 30ms cadence on the main thread.
      long unpauseMillis = SystemClock.uptimeMillis();
      shadowMainLooper.unPause();
      assertThat(mainRecorder.await(2, TimeUnit.SECONDS)).isTrue();
      assertThat(mainRecorder.lastCallbackThread.get())
          .isSameInstanceAs(Looper.getMainLooper().getThread());
      assertThat(mainRecorder.frameTimesNanos).hasSize(3);
      assertThat(Duration.ofNanos(mainRecorder.frameTimesNanos.get(0)).toMillis())
          .isAtLeast(unpauseMillis);
      assertThat(
              Duration.ofNanos(
                      mainRecorder.frameTimesNanos.get(1) - mainRecorder.frameTimesNanos.get(0))
                  .toMillis())
          .isAtLeast(25L);
      assertThat(
              Duration.ofNanos(
                      mainRecorder.frameTimesNanos.get(2) - mainRecorder.frameTimesNanos.get(1))
                  .toMillis())
          .isAtLeast(25L);
    } finally {
      shadowMainLooper.unPause();
      bgThread.quitSafely();
    }
  }

  /**
   * Verifies that when a frame callback stalls the looper across multiple frame intervals (jank),
   * {@link Choreographer} resyncs to the current time rather than bursting subsequent frames
   * back-to-back with zero delay to catch up on missed intervals.
   */
  @Test
  public void delayedFrame_resyncsWithoutBurstingMissedIntervals() throws InterruptedException {
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(25));
    List<Long> frameTimesNanos = Collections.synchronizedList(new ArrayList<>());
    CountDownLatch latch = new CountDownLatch(3);

    Choreographer.FrameCallback callback =
        new Choreographer.FrameCallback() {
          @Override
          public void doFrame(long frameTimeNanos) {
            frameTimesNanos.add(frameTimeNanos);
            int frameNumber = frameTimesNanos.size();
            if (frameNumber < 3) {
              Choreographer.getInstance().postFrameCallback(this);
            }
            if (frameNumber == 1) {
              // Simulate main-thread jank spanning multiple 25ms VSYNC intervals.
              SystemClock.sleep(80);
            }
            latch.countDown();
          }
        };

    new Handler(Looper.getMainLooper())
        .post(() -> Choreographer.getInstance().postFrameCallback(callback));

    assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
    long delayedDeltaMillis =
        Duration.ofNanos(frameTimesNanos.get(1) - frameTimesNanos.get(0)).toMillis();
    long recoveredDeltaMillis =
        Duration.ofNanos(frameTimesNanos.get(2) - frameTimesNanos.get(1)).toMillis();
    // Frame 2 runs after the 80ms main-thread stall.
    assertThat(delayedDeltaMillis).isAtLeast(75L);
    // Frame 3 waits for the next 25ms VSYNC interval rather than bursting immediately after Frame
    // 2.
    assertThat(recoveredDeltaMillis).isAtLeast(20L);
  }

  @Test
  public void longCallbackStall_exceedingAllFrameTimelines_doesNotCrash()
      throws InterruptedException {
    ShadowChoreographer.setFrameDelay(Duration.ofMillis(15));
    CountDownLatch latch = new CountDownLatch(2);

    new Handler(Looper.getMainLooper())
        .post(() ->
            Choreographer.getInstance()
                .postFrameCallback(f1 -> {
                  // Sleep longer than 7 * 15ms = 105ms so any subsequent callback queue in
                  // the same doFrame exercises FrameData.update deadline resync on SDK 34+.
                  Choreographer.getInstance()
                      .postCallback(Choreographer.CALLBACK_TRAVERSAL, latch::countDown, null);
                  SystemClock.sleep(150);
                  latch.countDown();
                }));

    assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
  }

  private static final class FrameRecorder implements Choreographer.FrameCallback {
    private final int targetFrames;
    private final List<Long> frameTimesNanos = Collections.synchronizedList(new ArrayList<>());
    private final CountDownLatch latch;
    private final AtomicReference<Thread> lastCallbackThread = new AtomicReference<>();

    FrameRecorder(int targetFrames) {
      this.targetFrames = targetFrames;
      this.latch = new CountDownLatch(targetFrames);
    }

    void startOn(Looper looper) {
      new Handler(looper).post(() -> Choreographer.getInstance().postFrameCallback(this));
    }

    @Override
    public void doFrame(long frameTimeNanos) {
      lastCallbackThread.set(Thread.currentThread());
      frameTimesNanos.add(frameTimeNanos);
      if (frameTimesNanos.size() < targetFrames) {
        Choreographer.getInstance().postFrameCallback(this);
      }
      latch.countDown();
    }

    boolean await(long timeout, TimeUnit unit) throws InterruptedException {
      return latch.await(timeout, unit);
    }
  }
}
