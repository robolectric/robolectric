package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.time.DateTimeException;
import java.time.Duration;
import java.util.Calendar;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

@RunWith(AndroidJUnit4.class)
@LooperMode(LooperMode.Mode.RUNNING)
@Config(minSdk = UPSIDE_DOWN_CAKE)
public class ShadowRunningSystemClockTest {

  private static final Duration SLEEP_DURATION = Duration.ofMillis(10);

  @Test
  public void looperMode_isRunning() {
    assertThat(ShadowLooper.looperMode()).isEqualTo(LooperMode.Mode.RUNNING);
  }

  @Test
  public void uptimeMillis_advancesInRealTime() throws Exception {
    long startUptime = SystemClock.uptimeMillis();
    Thread.sleep(SLEEP_DURATION.toMillis());
    long endUptime = SystemClock.uptimeMillis();

    assertThat(endUptime).isAtLeast(startUptime + SLEEP_DURATION.toMillis());
  }

  @Test
  public void elapsedRealtime_advancesInRealTime() throws Exception {
    long startRealtime = SystemClock.elapsedRealtime();
    Thread.sleep(SLEEP_DURATION.toMillis());
    long endRealtime = SystemClock.elapsedRealtime();

    assertThat(endRealtime).isAtLeast(startRealtime + SLEEP_DURATION.toMillis());
  }

  @Test
  public void uptimeNanos_advancesMonotonically() throws Exception {
    long startNanos = SystemClock.uptimeNanos();
    Thread.sleep(SLEEP_DURATION.toMillis());
    long endNanos = SystemClock.uptimeNanos();

    assertThat(endNanos).isGreaterThan(startNanos);
    assertThat(endNanos - startNanos).isAtLeast(SLEEP_DURATION.toNanos());
  }

  @Test
  public void sleep_blocksCallerForSpecifiedDuration() {
    long startMillis = SystemClock.uptimeMillis();
    SystemClock.sleep(SLEEP_DURATION.toMillis());
    long elapsedMillis = SystemClock.uptimeMillis() - startMillis;

    assertThat(elapsedMillis).isAtLeast(SLEEP_DURATION.toMillis());
  }

  @Test
  public void setCurrentTimeMillis_returnsFalse() {
    assertThat(System.currentTimeMillis()).isGreaterThan(12345L);
    assertFalse(SystemClock.setCurrentTimeMillis(12345));
  }

  @Test
  public void currentTimeMillis_translatesToModernCalendarDate() {
    long now = System.currentTimeMillis();
    Calendar calendar = Calendar.getInstance();
    calendar.setTimeInMillis(now);
    assertThat(calendar.get(Calendar.YEAR)).isAtLeast(2026);

    Calendar shadowCalendar = Calendar.getInstance();
    shadowCalendar.setTimeInMillis(ShadowSystemClock.currentTimeMillis());
    assertThat(shadowCalendar.get(Calendar.YEAR)).isAtLeast(2026);
  }

  @Test
  public void currentTimeMicro_returnsWallClockTimeInMicros() {
    long beforeMicros = TimeUnit.MILLISECONDS.toMicros(System.currentTimeMillis());
    long timeMicros = SystemClock.currentTimeMicro();
    long afterMicros = TimeUnit.MILLISECONDS.toMicros(System.currentTimeMillis());

    assertThat(timeMicros).isAtLeast(beforeMicros);
    assertThat(timeMicros).isAtMost(afterMicros);
  }

  @Test
  public void currentNetworkTimeMillis_networkTimeAvailable_returnsCurrentTimeMillis() {
    long beforeMillis = System.currentTimeMillis();
    long networkTimeMillis = SystemClock.currentNetworkTimeMillis();
    long afterMillis = System.currentTimeMillis();

    assertThat(networkTimeMillis).isAtLeast(beforeMillis);
    assertThat(networkTimeMillis).isAtMost(afterMillis);
  }

  @Test
  public void currentNetworkTimeMillis_networkTimeNotAvailable_throwsDateTimeException() {
    ShadowSystemClock.setNetworkTimeAvailable(false);

    assertThrows(DateTimeException.class, SystemClock::currentNetworkTimeMillis);
  }

  @Test
  public void currentGnssTimeClock_gnssTimeAvailable_returnsCurrentTimeMillis() {
    long beforeMillis = System.currentTimeMillis();
    long gnssMillis = SystemClock.currentGnssTimeClock().millis();
    long afterMillis = System.currentTimeMillis();

    assertThat(gnssMillis).isAtLeast(beforeMillis);
    assertThat(gnssMillis).isAtMost(afterMillis);
  }

  @Test
  public void currentGnssTimeClock_gnssTimeNotAvailable_throwsDateTimeException() {
    ShadowSystemClock.setGnssTimeAvailable(false);

    assertThrows(DateTimeException.class, () -> SystemClock.currentGnssTimeClock().millis());
  }

  @Test
  public void advanceBy_throwsUnsupportedOperationException() {
    assertThrows(
        UnsupportedOperationException.class,
        () -> ShadowSystemClock.advanceBy(Duration.ofMillis(100)));
    assertThrows(
        UnsupportedOperationException.class,
        () -> ShadowPausedSystemClock.advanceBy(Duration.ofMillis(100)));
  }
}
