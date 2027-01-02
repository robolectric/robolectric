package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.R;
import static android.os.Build.VERSION_CODES.S;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.graphics.Rect;
import android.view.DisplayCutout;
import android.view.InsetsSource;
import android.view.InsetsState;
import android.view.WindowInsets;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.annotation.ReflectorObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.Static;

/** Shadow of {@link InsetsState}. */
@Implements(value = InsetsState.class, minSdk = Q, isInAndroidSdk = false)
public class ShadowInsetsState {
  // These must align with the indexes declared in InsetsState in SDK up to 33
  static final int STATUS_BARS = 0;
  static final int NAVIGATION_BARS = 1;

  // The sides of the display cutout sources, in the order DisplayFrames creates their ids.
  private static final int CUTOUT_LEFT = 0;
  private static final int CUTOUT_TOP = 1;
  private static final int CUTOUT_RIGHT = 2;
  private static final int CUTOUT_BOTTOM = 3;

  @RealObject private InsetsState realInsetsState;
  @ReflectorObject private InsetsStateReflector insetsStateReflector;

  InsetsSource getOrCreateSource(int id) {
    return RuntimeEnvironment.getApiLevel() < UPSIDE_DOWN_CAKE
        ? insetsStateReflector.getSource(id)
        : realInsetsState.getOrCreateSource(id, getType(id));
  }

  int getSourceSize() {
    if (RuntimeEnvironment.getApiLevel() >= UPSIDE_DOWN_CAKE) {
      return realInsetsState.sourceSize();
    } else if (RuntimeEnvironment.getApiLevel() >= R) {
      return reflector(InsetsStateReflector.class).getLastType() + 1;
    } else {
      return insetsStateReflector.getSourcesCount();
    }
  }

  /**
   * Gives the state the display's cutout as a device's window manager does ({@code
   * DisplayFrames.update}): the whole display as the display frame, the cutout itself, and a {@link
   * WindowInsets.Type#displayCutout()} source for each side the cutout's safe insets reach in from,
   * running from the display's edge to the safe area. {@code InsetsState.calculateInsets} then
   * reports the part of the cutout a window's frame overlaps. A null or empty cutout leaves the
   * window's frame as the display frame and removes any cutout a previous call set. Before S, where
   * the cutout does not travel in the {@link InsetsState}, this only sets the window's frame as the
   * display frame.
   */
  void putDisplayCutout(Rect windowFrame, Rect displayFrame, @Nullable DisplayCutout cutout) {
    if (RuntimeEnvironment.getApiLevel() < S) {
      realInsetsState.setDisplayFrame(windowFrame);
      return;
    }
    boolean hasCutout = cutout != null && !cutout.isEmpty();
    realInsetsState.setDisplayFrame(hasCutout ? displayFrame : windowFrame);
    realInsetsState.setDisplayCutout(hasCutout ? cutout : DisplayCutout.NO_CUTOUT);
    Rect[] frames = new Rect[4];
    if (hasCutout) {
      Rect safe =
          new Rect(
              displayFrame.left + cutout.getSafeInsetLeft(),
              displayFrame.top + cutout.getSafeInsetTop(),
              displayFrame.right - cutout.getSafeInsetRight(),
              displayFrame.bottom - cutout.getSafeInsetBottom());
      Rect d = displayFrame;
      frames[CUTOUT_LEFT] =
          safe.left > d.left ? new Rect(d.left, d.top, safe.left, d.bottom) : null;
      frames[CUTOUT_TOP] = safe.top > d.top ? new Rect(d.left, d.top, d.right, safe.top) : null;
      frames[CUTOUT_RIGHT] =
          safe.right < d.right ? new Rect(safe.right, d.top, d.right, d.bottom) : null;
      frames[CUTOUT_BOTTOM] =
          safe.bottom < d.bottom ? new Rect(d.left, safe.bottom, d.right, d.bottom) : null;
    }
    for (int side = CUTOUT_LEFT; side <= CUTOUT_BOTTOM; side++) {
      int id = getDisplayCutoutId(side);
      if (frames[side] == null) {
        insetsStateReflector.removeSource(id);
      } else {
        InsetsSource source =
            RuntimeEnvironment.getApiLevel() < UPSIDE_DOWN_CAKE
                ? insetsStateReflector.getSource(id)
                : realInsetsState.getOrCreateSource(id, WindowInsets.Type.displayCutout());
        Shadow.<ShadowInsetsSource>extract(source).setFrame(frames[side]).setVisible(true);
      }
    }
  }

  /**
   * The id of the display cutout source on the given side: from U, the one {@code DisplayFrames}
   * makes with {@code InsetsSource.createId(null, side, displayCutout())}; before, the fixed {@code
   * InsetsState.ITYPE_*_DISPLAY_CUTOUT} type.
   */
  private static int getDisplayCutoutId(int side) {
    if (RuntimeEnvironment.getApiLevel() >= UPSIDE_DOWN_CAKE) {
      return InsetsSource.createId(null, side, WindowInsets.Type.displayCutout());
    }
    InsetsStateReflector reflector = reflector(InsetsStateReflector.class);
    switch (side) {
      case CUTOUT_LEFT:
        return reflector.getLeftDisplayCutoutType();
      case CUTOUT_TOP:
        return reflector.getTopDisplayCutoutType();
      case CUTOUT_RIGHT:
        return reflector.getRightDisplayCutoutType();
      default:
        return reflector.getBottomDisplayCutoutType();
    }
  }

  private static int getType(int id) {
    switch (id) {
      case STATUS_BARS:
        return RuntimeEnvironment.getApiLevel() < Q
            ? reflector(WindowInsetsTypeReflector.class).topBar()
            : WindowInsets.Type.statusBars();
      case NAVIGATION_BARS:
        return RuntimeEnvironment.getApiLevel() < Q
            ? reflector(WindowInsetsTypeReflector.class).sideBars()
            : WindowInsets.Type.navigationBars();
      default:
        throw new IllegalArgumentException();
    }
  }

  @ForType(InsetsState.class)
  interface InsetsStateReflector {
    InsetsSource getSource(int type);

    @Accessor("ITYPE_IME")
    @Static
    int getImeType();

    @Accessor("LAST_TYPE")
    @Static
    int getLastType();

    int getSourcesCount();

    // Returns boolean on S and T, void from U.
    void removeSource(int id);

    @Accessor("ITYPE_LEFT_DISPLAY_CUTOUT")
    @Static
    int getLeftDisplayCutoutType();

    @Accessor("ITYPE_TOP_DISPLAY_CUTOUT")
    @Static
    int getTopDisplayCutoutType();

    @Accessor("ITYPE_RIGHT_DISPLAY_CUTOUT")
    @Static
    int getRightDisplayCutoutType();

    @Accessor("ITYPE_BOTTOM_DISPLAY_CUTOUT")
    @Static
    int getBottomDisplayCutoutType();
  }

  @ForType(WindowInsets.Type.class)
  interface WindowInsetsTypeReflector {
    @Static
    int topBar();

    @Static
    int sideBars();
  }
}
