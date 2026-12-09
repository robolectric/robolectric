package org.robolectric.simulator;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import com.google.common.collect.ImmutableMap;
import java.time.Duration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.robolectric.junit.rules.SetSystemPropertyRule;

@RunWith(JUnit4.class)
public class SimulatorTest {

  @Rule public final SetSystemPropertyRule setSystemPropertyRule = new SetSystemPropertyRule();

  @Test
  public void hasDisplay_linuxWithX11Display() {
    assertThat(Simulator.hasDisplay("Linux", ImmutableMap.of("DISPLAY", ":0"))).isTrue();
  }

  @Test
  public void hasDisplay_linuxWithoutDisplay() {
    assertThat(Simulator.hasDisplay("Linux", ImmutableMap.of())).isFalse();
    assertThat(Simulator.hasDisplay("Linux", ImmutableMap.of("DISPLAY", " "))).isFalse();
    assertThat(Simulator.hasDisplay("Linux", ImmutableMap.of("WAYLAND_DISPLAY", "wayland-0")))
        .isFalse();
  }

  @Test
  public void hasDisplay_macAndWindows() {
    assertThat(Simulator.hasDisplay("Mac OS X", ImmutableMap.of())).isTrue();
    assertThat(Simulator.hasDisplay("Windows 11", ImmutableMap.of())).isTrue();
  }

  @Test
  public void swingFrameListener_withDisplay_wantsFramesAtOnce() {
    assertThat(new SwingFrameListener(/* isHeadless= */ false, 36, 320, 640).isActive()).isTrue();
  }

  @Test
  public void swingFrameListener_headless_wantsNoFramesBeforePanelIsBuilt() {
    assertThat(new SwingFrameListener(/* isHeadless= */ true, 36, 320, 640).isActive()).isFalse();
  }

  @Test
  public void getFrameDelay_default_returns60Fps() {
    setSystemPropertyRule.clear(Simulator.FPS_PROPERTY);
    assertThat(Simulator.getFrameDelay()).isEqualTo(Duration.ofSeconds(1).dividedBy(60));
  }

  @Test
  public void getFrameDelay_validFps_returnsExpectedDuration() {
    setSystemPropertyRule.set(Simulator.FPS_PROPERTY, "1");
    assertThat(Simulator.getFrameDelay()).isEqualTo(Duration.ofSeconds(1));

    setSystemPropertyRule.set(Simulator.FPS_PROPERTY, "30");
    assertThat(Simulator.getFrameDelay()).isEqualTo(Duration.ofSeconds(1).dividedBy(30));

    setSystemPropertyRule.set(Simulator.FPS_PROPERTY, "1000");
    assertThat(Simulator.getFrameDelay()).isEqualTo(Duration.ofMillis(1));
  }

  @Test
  public void getFrameDelay_zeroOrNegative_throwsIllegalArgumentException() {
    setSystemPropertyRule.set(Simulator.FPS_PROPERTY, "0");
    IllegalArgumentException zeroError =
        assertThrows(IllegalArgumentException.class, Simulator::getFrameDelay);
    assertThat(zeroError).hasMessageThat().contains("Invalid robolectric.simulator.fps: 0");

    setSystemPropertyRule.set(Simulator.FPS_PROPERTY, "-1");
    IllegalArgumentException negativeError =
        assertThrows(IllegalArgumentException.class, Simulator::getFrameDelay);
    assertThat(negativeError).hasMessageThat().contains("Invalid robolectric.simulator.fps: -1");
  }

  @Test
  public void getFrameDelay_aboveMax_throwsIllegalArgumentException() {
    setSystemPropertyRule.set(Simulator.FPS_PROPERTY, "1001");
    IllegalArgumentException error =
        assertThrows(IllegalArgumentException.class, Simulator::getFrameDelay);
    assertThat(error).hasMessageThat().contains("Invalid robolectric.simulator.fps: 1001");
  }
}
