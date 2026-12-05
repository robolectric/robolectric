package org.robolectric.simulator;

import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.os.Handler;
import android.os.Looper;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.junit.rules.SetSystemPropertyRule;
import org.robolectric.shadows.ShadowChoreographer;

@RunWith(AndroidJUnit4.class)
@LooperMode(LooperMode.Mode.RUNNING)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(minSdk = CINNAMON_BUN)
public class SimulatorRunningLooperTest {

  @Rule public final SetSystemPropertyRule setSystemPropertyRule = new SetSystemPropertyRule();

  @After
  public void tearDown() {
    // Clear interrupt status in case a test left it set.
    Thread.interrupted();
  }

  @Test
  public void configureChoreographer_inRunningMode_leavesChoreographerUnpausedAndSetsFrameDelay() {
    setSystemPropertyRule.set(Simulator.FPS_PROPERTY, "30");

    Simulator.configureChoreographer();

    assertThat(ShadowChoreographer.isPaused()).isFalse();
    assertThat(ShadowChoreographer.getFrameDelay()).isEqualTo(Duration.ofSeconds(1).dividedBy(30));
  }

  @Test
  @LooperMode(LooperMode.Mode.PAUSED)
  public void configureChoreographer_inPausedMode_pausesChoreographerAndSetsFrameDelay() {
    setSystemPropertyRule.set(Simulator.FPS_PROPERTY, "30");

    Simulator.configureChoreographer();

    assertThat(ShadowChoreographer.isPaused()).isTrue();
    assertThat(ShadowChoreographer.getFrameDelay()).isEqualTo(Duration.ofSeconds(1).dividedBy(30));
  }

  @Test
  public void loop_inRunningMode_idlesMainLooperNotifiesOnCycleAndExitsOnInterrupt() {
    AtomicBoolean taskRan = new AtomicBoolean(false);
    new Handler(Looper.getMainLooper()).post(() -> taskRan.set(true));
    AtomicLong cycleUptimeNanos = new AtomicLong(0);

    new Simulator()
        .loop(uptimeNanos -> {
          cycleUptimeNanos.set(uptimeNanos);
          Thread.currentThread().interrupt();
        });

    assertThat(Thread.interrupted()).isTrue();
    assertThat(taskRan.get()).isTrue();
    assertThat(cycleUptimeNanos.get()).isGreaterThan(0L);
  }

  @Test
  public void start_withInvalidFps_throwsIllegalArgumentException() {
    setSystemPropertyRule.set(Simulator.FPS_PROPERTY, "0");
    Simulator simulator = new Simulator();

    IllegalArgumentException error = assertThrows(IllegalArgumentException.class, simulator::start);
    assertThat(error).hasMessageThat().contains("Invalid robolectric.simulator.fps: 0");
  }
}
