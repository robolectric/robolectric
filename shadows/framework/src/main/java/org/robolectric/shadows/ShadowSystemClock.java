package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.Q;
import static java.time.ZoneOffset.UTC;
import static org.robolectric.shadows.ShadowLooper.assertLooperMode;
import static org.robolectric.shadows.ShadowLooper.looperMode;

import android.os.SimpleClock;
import android.os.SystemClock;
import java.time.DateTimeException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.LooperMode.Mode;

/**
 * The shadow API for {@link SystemClock}.
 *
 * <p>The behavior of SystemClock in Robolectric will differ based on the current {@link
 * LooperMode}. See {@link ShadowLegacySystemClock} and {@link ShadowPausedSystemClock} for more
 * details.
 */
@Implements(value = SystemClock.class, shadowPicker = ShadowSystemClock.Picker.class)
public abstract class ShadowSystemClock {
  protected static boolean networkTimeAvailable = true;
  protected static boolean gnssTimeAvailable = true;

  /**
   * Implements {@link System#currentTimeMillis} through ShadowWrangler.
   *
   * @return Current time in millis.
   */
  @SuppressWarnings("unused")
  public static long currentTimeMillis() {
    if (looperMode() == Mode.RUNNING) {
      return System.currentTimeMillis();
    }
    return ShadowLegacySystemClock.currentTimeMillis();
  }

  /**
   * Implements {@link System#nanoTime}.
   *
   * @return Current time with nanos.
   * @deprecated Don't call this method directly; instead, use {@link System#nanoTime()}.
   */
  @SuppressWarnings("unused")
  @Deprecated
  public static long nanoTime() {
    return ShadowSystem.nanoTime();
  }

  /**
   * Sets the value for {@link System#nanoTime()}.
   *
   * <p>May only be used for {@link LooperMode.Mode#LEGACY}. For {@link LooperMode.Mode#PAUSED},
   * {@code nanoTime} is calculated based on {@link SystemClock#uptimeMillis()} and can't be set
   * explicitly.
   */
  public static void setNanoTime(long nanoTime) {
    assertLooperMode(Mode.LEGACY);
    ShadowLegacySystemClock.setNanoTime(nanoTime);
  }

  /** Sets whether network time is available. */
  public static void setNetworkTimeAvailable(boolean available) {
    networkTimeAvailable = available;
  }

  /**
   * An alternate to {@link #advanceBy(Duration)} for older Android code bases where Duration is not
   * available.
   */
  public static void advanceBy(long time, TimeUnit unit) {
    advanceBy(Duration.of(time, unit.toChronoUnit()));
  }

  /**
   * A convenience method for advancing the clock via {@link SystemClock#setCurrentTimeMillis(long)}
   *
   * @param duration The interval by which to advance.
   */
  public static void advanceBy(Duration duration) {
    if (looperMode() == Mode.LEGACY) {
      SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + duration.toMillis());
    } else if (looperMode() == Mode.PAUSED || looperMode() == Mode.INSTRUMENTATION_TEST) {
      ShadowPausedSystemClock.internalAdvanceBy(duration);
    } else {
      throw new UnsupportedOperationException(
          "advanceBy is not supported in " + looperMode() + " mode.");
    }
  }

  /**
   * In a deep sleep scenario, {@param elapsedRealtime} is advanced for this duration when in deep
   * sleep whilst {@param uptime} maintains its original value.
   *
   * <p>May only be used for {@link LooperMode.Mode#PAUSED}. For {@link LooperMode.Mode#LEGACY},
   * {@param elapsedRealtime} is equal to {@param uptime}.
   */
  public static void simulateDeepSleep(Duration duration) {
    assertLooperMode(Mode.PAUSED);
    ShadowPausedSystemClock.deepSleep(duration.toMillis());
  }

  @Implementation(minSdk = Q)
  protected static @ClassName("java.time.Clock") Object currentGnssTimeClock() {
    if (gnssTimeAvailable) {
      return new SimpleClock(UTC) {
        @Override
        public long millis() {
          return SystemClock.uptimeMillis();
        }
      };
    } else {
      throw new DateTimeException("Gnss based time is not available.");
    }
  }

  /**
   * Sets whether something advances the clock in step with wall-clock time, as the simulator's main
   * loop does. While it does, {@link SystemClock#sleep} on a thread other than the main thread
   * blocks for the time asked, as on a device, instead of advancing the clock at once: the clock
   * catches up as the main loop advances it. The main thread's sleep still advances the clock.
   *
   * <p>Off by default, and reset between tests. Not supported in {@link LooperMode.Mode#LEGACY}.
   */
  public static void setAdvancedInRealTime(boolean advancedInRealTime) {
    if (looperMode() == Mode.LEGACY) {
      throw new IllegalStateException("setAdvancedInRealTime is not supported in LEGACY mode");
    }
    ShadowPausedSystemClock.internalSetAdvancedInRealTime(advancedInRealTime);
  }

  /** Sets whether gnss location based time is available. */
  public static void setGnssTimeAvailable(boolean available) {
    gnssTimeAvailable = available;
  }

  public static void reset() {
    networkTimeAvailable = true;
    gnssTimeAvailable = true;
  }

  public static class Picker extends LooperShadowPicker<ShadowSystemClock> {

    public Picker() {
      super(
          ShadowLegacySystemClock.class,
          ShadowPausedSystemClock.class,
          ShadowRunningSystemClock.class);
    }
  }
}
