package android.view;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Test {@link android.view.KeyCharacterMap}.
 *
 * <p>Inspired from Android cts/tests/tests/view/src/android/view/cts/KeyCharacterMap.java
 */
@RunWith(AndroidJUnit4.class)
public final class KeyCharacterMapTest {

  private KeyCharacterMap keyCharacterMap;

  @Before
  public void setup() {
    keyCharacterMap = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD);
  }

  @Test
  public void testLoad() {
    keyCharacterMap = null;
    keyCharacterMap = KeyCharacterMap.load(KeyCharacterMap.BUILT_IN_KEYBOARD);
    assertNotNull(keyCharacterMap);
  }

  @Test
  public void testGetMatchNull() {
    assertThrows(
        IllegalArgumentException.class, () -> keyCharacterMap.getMatch(KeyEvent.KEYCODE_0, null));
  }

  @Test
  public void testGetMatchMetaStateNull() {
    assertThrows(
        IllegalArgumentException.class,
        () -> keyCharacterMap.getMatch(KeyEvent.KEYCODE_0, null, 1));
  }

  @Test
  public void testGetWithShift() {
    assertThat(keyCharacterMap.get(KeyEvent.KEYCODE_A, 0)).isEqualTo('a');
    assertThat(keyCharacterMap.get(KeyEvent.KEYCODE_A, KeyEvent.META_SHIFT_ON)).isEqualTo('A');
  }

  @Test
  public void testGetWithCtrlAltOrMeta_hasNoCharacter() {
    assertThat(keyCharacterMap.get(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON)).isEqualTo(0);
    assertThat(
            keyCharacterMap.get(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON | KeyEvent.META_SHIFT_ON))
        .isEqualTo(0);
    assertThat(keyCharacterMap.get(KeyEvent.KEYCODE_1, KeyEvent.META_ALT_ON)).isEqualTo(0);
    assertThat(keyCharacterMap.get(KeyEvent.KEYCODE_A, KeyEvent.META_META_ON)).isEqualTo(0);
  }

  @Test
  public void testGetWithCapsLock() {
    assertThat(keyCharacterMap.get(KeyEvent.KEYCODE_A, KeyEvent.META_CAPS_LOCK_ON)).isEqualTo('A');
    assertThat(
            keyCharacterMap.get(
                KeyEvent.KEYCODE_A, KeyEvent.META_CAPS_LOCK_ON | KeyEvent.META_SHIFT_ON))
        .isEqualTo('a');
    assertThat(keyCharacterMap.get(KeyEvent.KEYCODE_1, KeyEvent.META_CAPS_LOCK_ON)).isEqualTo('1');
    assertThat(
            keyCharacterMap.get(
                KeyEvent.KEYCODE_1, KeyEvent.META_CAPS_LOCK_ON | KeyEvent.META_SHIFT_ON))
        .isEqualTo('!');
  }

  @Test
  public void testGetWithAlt() {
    assertThat(keyCharacterMap.get(KeyEvent.KEYCODE_C, KeyEvent.META_ALT_ON)).isEqualTo('\u00e7');
    assertThat(
            keyCharacterMap.get(KeyEvent.KEYCODE_C, KeyEvent.META_ALT_ON | KeyEvent.META_SHIFT_ON))
        .isEqualTo('\u00c7');
    assertThat(
            keyCharacterMap.get(
                KeyEvent.KEYCODE_C, KeyEvent.META_ALT_ON | KeyEvent.META_CAPS_LOCK_ON))
        .isEqualTo('\u00c7');
    assertThat(
            keyCharacterMap.get(
                KeyEvent.KEYCODE_C,
                KeyEvent.META_ALT_ON | KeyEvent.META_SHIFT_ON | KeyEvent.META_CAPS_LOCK_ON))
        .isEqualTo('\u00e7');
    assertThat(keyCharacterMap.get(KeyEvent.KEYCODE_S, KeyEvent.META_ALT_ON)).isEqualTo('\u00df');
    assertThat(keyCharacterMap.get(KeyEvent.KEYCODE_6, KeyEvent.META_ALT_ON)).isEqualTo(0);
  }

  @Test
  public void testGetWithAlt_givesDeadKeys() {
    assertThat(deadChar(KeyEvent.KEYCODE_E, KeyEvent.META_ALT_ON, 'e')).isEqualTo('\u00e9');
    assertThat(deadChar(KeyEvent.KEYCODE_E, KeyEvent.META_ALT_ON | KeyEvent.META_SHIFT_ON, 'E'))
        .isEqualTo('\u00c9');
    assertThat(deadChar(KeyEvent.KEYCODE_I, KeyEvent.META_ALT_ON, 'i')).isEqualTo('\u00ee');
    assertThat(deadChar(KeyEvent.KEYCODE_N, KeyEvent.META_ALT_ON, 'n')).isEqualTo('\u00f1');
    assertThat(deadChar(KeyEvent.KEYCODE_U, KeyEvent.META_ALT_ON, 'u')).isEqualTo('\u00fc');
    assertThat(deadChar(KeyEvent.KEYCODE_6, KeyEvent.META_ALT_ON | KeyEvent.META_SHIFT_ON, 'o'))
        .isEqualTo('\u00f4');
    assertThat(deadChar(KeyEvent.KEYCODE_GRAVE, KeyEvent.META_ALT_ON, 'a')).isEqualTo('\u00e0');
    assertThat(deadChar(KeyEvent.KEYCODE_GRAVE, KeyEvent.META_ALT_ON | KeyEvent.META_SHIFT_ON, 'a'))
        .isEqualTo('\u00e3');
  }

  /** Types the dead key the given key and meta state give, followed by the given letter. */
  private int deadChar(int keyCode, int metaState, char letter) {
    int accent = keyCharacterMap.get(keyCode, metaState);
    assertThat(accent & KeyCharacterMap.COMBINING_ACCENT).isNotEqualTo(0);
    return KeyCharacterMap.getDeadChar(accent & KeyCharacterMap.COMBINING_ACCENT_MASK, letter);
  }

  @Test
  public void testUnicodeCharOfCtrlChord_isZero() {
    KeyEvent event =
        new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_C, 0, KeyEvent.META_CTRL_ON);

    assertThat(event.getUnicodeChar()).isEqualTo(0);
  }

  @Test
  public void testGetKeyboardType() {
    assertThat(keyCharacterMap.getKeyboardType()).isEqualTo(KeyCharacterMap.FULL);
  }

  @Test
  public void testGetEventsNull() {
    assertThrows(IllegalArgumentException.class, () -> keyCharacterMap.getEvents(null));
  }

  @Test
  public void testGetEventsLowerCase() {
    KeyEvent[] events = keyCharacterMap.getEvents("test".toCharArray());

    assertThat(events[0].getAction()).isEqualTo(KeyEvent.ACTION_DOWN);
    assertThat(events[0].getKeyCode()).isEqualTo(KeyEvent.KEYCODE_T);
    assertThat(events[1].getAction()).isEqualTo(KeyEvent.ACTION_UP);
    assertThat(events[1].getKeyCode()).isEqualTo(KeyEvent.KEYCODE_T);

    assertThat(events[2].getAction()).isEqualTo(KeyEvent.ACTION_DOWN);
    assertThat(events[2].getKeyCode()).isEqualTo(KeyEvent.KEYCODE_E);
    assertThat(events[3].getAction()).isEqualTo(KeyEvent.ACTION_UP);
    assertThat(events[3].getKeyCode()).isEqualTo(KeyEvent.KEYCODE_E);

    assertThat(events[4].getAction()).isEqualTo(KeyEvent.ACTION_DOWN);
    assertThat(events[4].getKeyCode()).isEqualTo(KeyEvent.KEYCODE_S);
    assertThat(events[5].getAction()).isEqualTo(KeyEvent.ACTION_UP);
    assertThat(events[5].getKeyCode()).isEqualTo(KeyEvent.KEYCODE_S);

    assertThat(events[6].getAction()).isEqualTo(KeyEvent.ACTION_DOWN);
    assertThat(events[6].getKeyCode()).isEqualTo(KeyEvent.KEYCODE_T);
    assertThat(events[7].getAction()).isEqualTo(KeyEvent.ACTION_UP);
    assertThat(events[7].getKeyCode()).isEqualTo(KeyEvent.KEYCODE_T);
  }

  @Test
  public void testGetEventsCapital() {
    // Just assert that we got something back, there are many ways to return correct KeyEvents for
    // this sequence.
    assertThat(keyCharacterMap.getEvents("Test".toCharArray())).isNotEmpty();

    char c = 'a';
    keyCharacterMap.getEvents(new char[] {c});
  }

  @Test
  public void testUnknownCharacters() {
    assertThat(keyCharacterMap.get(KeyEvent.KEYCODE_UNKNOWN, 0)).isEqualTo(0);
    assertThat(keyCharacterMap.get(KeyEvent.KEYCODE_BACK, 0)).isEqualTo(0);
  }

  @Test
  public void testGetNumber() {
    assertThat(keyCharacterMap.getNumber(KeyEvent.KEYCODE_1)).isEqualTo('1');
  }

  @Test
  public void testGetDisplayLabel() {
    assertThat(keyCharacterMap.getDisplayLabel(KeyEvent.KEYCODE_W)).isEqualTo('W');
  }

  @Test
  public void testIsPrintingKey() {
    assertThat(keyCharacterMap.isPrintingKey(KeyEvent.KEYCODE_W)).isTrue();
    assertThat(keyCharacterMap.isPrintingKey(KeyEvent.KEYCODE_ALT_LEFT)).isFalse();
  }
}
