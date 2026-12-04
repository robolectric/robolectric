package org.robolectric.simulator;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.robolectric.annotation.LooperMode;
import org.robolectric.junit.rules.SetSystemPropertyRule;

@RunWith(JUnit4.class)
public class AppLoaderTest {

  @Rule public final SetSystemPropertyRule setSystemPropertyRule = new SetSystemPropertyRule();

  @Test
  public void getLooperMode_default_returnsPaused() {
    setSystemPropertyRule.clear(AppLoader.LOOPER_MODE_PROPERTY);
    assertThat(AppLoader.getLooperMode()).isEqualTo(LooperMode.Mode.PAUSED);
  }

  @Test
  public void getLooperMode_paused_returnsPaused() {
    setSystemPropertyRule.set(AppLoader.LOOPER_MODE_PROPERTY, "PAUSED");
    assertThat(AppLoader.getLooperMode()).isEqualTo(LooperMode.Mode.PAUSED);
  }

  @Test
  public void getLooperMode_running_returnsRunning() {
    setSystemPropertyRule.set(AppLoader.LOOPER_MODE_PROPERTY, "RUNNING");
    assertThat(AppLoader.getLooperMode()).isEqualTo(LooperMode.Mode.RUNNING);
  }

  @Test
  public void getLooperMode_legacy_throwsIllegalArgumentException() {
    setSystemPropertyRule.set(AppLoader.LOOPER_MODE_PROPERTY, "LEGACY");
    IllegalArgumentException error =
        assertThrows(IllegalArgumentException.class, AppLoader::getLooperMode);
    assertThat(error).hasMessageThat().contains("Unsupported robolectric.looperMode: LEGACY");
  }

  @Test
  public void getLooperMode_instrumentationTest_throwsIllegalArgumentException() {
    setSystemPropertyRule.set(AppLoader.LOOPER_MODE_PROPERTY, "INSTRUMENTATION_TEST");
    IllegalArgumentException error =
        assertThrows(IllegalArgumentException.class, AppLoader::getLooperMode);
    assertThat(error)
        .hasMessageThat()
        .contains("Unsupported robolectric.looperMode: INSTRUMENTATION_TEST");
  }

  @Test
  public void getLooperMode_invalidValue_throwsIllegalArgumentException() {
    setSystemPropertyRule.set(AppLoader.LOOPER_MODE_PROPERTY, "INVALID");
    assertThrows(IllegalArgumentException.class, AppLoader::getLooperMode);
  }
}
