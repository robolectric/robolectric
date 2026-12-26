package org.robolectric.shadows;

import static com.google.common.truth.Truth.assertThat;

import android.view.KeyEvent;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Tests for {@link ShadowKeyEvent}. */
@RunWith(AndroidJUnit4.class)
public final class ShadowKeyEventTest {

  @Test
  public void keyCodeToString_isTheNameOfTheConstant() {
    assertThat(KeyEvent.keyCodeToString(KeyEvent.KEYCODE_B)).isEqualTo("KEYCODE_B");
    assertThat(KeyEvent.keyCodeToString(KeyEvent.KEYCODE_UNKNOWN)).isEqualTo("KEYCODE_UNKNOWN");
  }

  @Test
  public void keyCodeToString_unknownKeyCode_isTheNumber() {
    assertThat(KeyEvent.keyCodeToString(99999)).isEqualTo("99999");
  }

  @Test
  public void keyCodeFromString_readsWhatKeyCodeToStringReturns() {
    for (int keyCode = 0; keyCode <= KeyEvent.getMaxKeyCode(); keyCode++) {
      assertThat(KeyEvent.keyCodeFromString(KeyEvent.keyCodeToString(keyCode))).isEqualTo(keyCode);
    }
  }
}
