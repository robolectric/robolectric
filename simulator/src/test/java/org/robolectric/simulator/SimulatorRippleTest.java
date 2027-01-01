package org.robolectric.simulator;

import static android.os.Build.VERSION_CODES.TIRAMISU;
import static android.os.Looper.getMainLooper;
import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.UiAutomation;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup.LayoutParams;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowView;

/**
 * Presses a view with a ripple background the way the simulator does, and checks that the ripple
 * goes through every phase: it fades in while pressed, settles while held, fades out after the
 * release, and then stops drawing. Ripples combine several animation APIs (RenderNodeAnimator, the
 * ripple's own ValueAnimators and view invalidation driven by the Choreographer), which makes them
 * a good end-to-end check of the simulator's frame loop.
 */
@RunWith(AndroidJUnit4.class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(minSdk = TIRAMISU)
public class SimulatorRippleTest {

  private static final int BACKGROUND = Color.WHITE;
  private static final int RIPPLE = Color.RED;

  private final List<Integer> centerPixels = new ArrayList<>();
  private View view;

  @Before
  public void setUp() {
    // Configure Robolectric the way Simulator.start() does.
    ShadowView.setUseRealViewAnimations(true);
    ShadowView.setUseRealDrawTraversals(true);
    Simulator.configureChoreographer();

    Activity activity = Robolectric.setupActivity(Activity.class);
    view = new View(activity);
    view.setClickable(true);
    view.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(RIPPLE), new ColorDrawable(BACKGROUND), /* mask= */ null));
    activity.setContentView(
        view, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

    ScreenUpdateHandler screenUpdateHandler =
        ScreenUpdateHandler.create(bitmap -> {
          centerPixels.add(bitmap.getPixel(bitmap.getWidth() / 2, bitmap.getHeight() / 2));
          bitmap.recycle();
        });
    screenUpdateHandler.requestStartUi();
    screenUpdateHandler.newTestStarted();
    advanceFrames(Duration.ofMillis(100));
  }

  @After
  public void tearDown() {
    ShadowView.setUseRealViewAnimations(false);
    ShadowView.setUseRealDrawTraversals(false);
  }

  @Test
  public void pressingARippleView_goesThroughEveryPhaseOfTheRipple() {
    assertThat(lastCenterPixel()).isEqualTo(BACKGROUND);

    int x = view.getWidth() / 2;
    int y = view.getHeight() / 2;
    long downTime = SystemClock.uptimeMillis();
    inject(MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0));
    advanceFrames(Duration.ofMillis(1500));
    List<Integer> pressedPixels = new ArrayList<>(centerPixels);

    long upTime = SystemClock.uptimeMillis();
    inject(MotionEvent.obtain(downTime, upTime, MotionEvent.ACTION_UP, x, y, 0));
    advanceFrames(Duration.ofSeconds(2));
    List<Integer> releasedPixels = centerPixels.subList(pressedPixels.size(), centerPixels.size());

    // Enter: while the view is held down, the ripple grows and fades in over several frames, and
    // is drawn at full opacity at its peak.
    assertWithMessage("center pixels while pressed: %s", describe(pressedPixels))
        .that(pressedPixels.stream().anyMatch(SimulatorRippleTest::isPartlyRipple))
        .isTrue();
    assertWithMessage("center pixels while pressed: %s", describe(pressedPixels))
        .that(pressedPixels)
        .contains(RIPPLE);
    // Pressed: the enter animation ends with the ripple at 5/6 of its opacity, as RippleShader
    // fades it out from 40% to 100% of its progress and the enter animation stops at 50%. It stays
    // there while the view is held down.
    List<Integer> heldPixels =
        pressedPixels.subList(pressedPixels.size() - 3, pressedPixels.size());
    assertWithMessage("center pixels while pressed: %s", describe(pressedPixels))
        .that(heldPixels.stream().allMatch(SimulatorRippleTest::isHeldRipple))
        .isTrue();
    // Exit: after the release, the ripple fades out over several frames.
    assertWithMessage("center pixels after release: %s", describe(releasedPixels))
        .that(
            releasedPixels.stream()
                .anyMatch(pixel -> isPartlyRipple(pixel) && !isHeldRipple(pixel)))
        .isTrue();
    // Finished: the view is back to its background color.
    assertWithMessage("center pixels after release: %s", describe(releasedPixels))
        .that(lastCenterPixel())
        .isEqualTo(BACKGROUND);
    // Idle: nothing is still animating, so no more frames are drawn.
    int frameCount = centerPixels.size();
    advanceFrames(Duration.ofMillis(500));
    assertWithMessage("frames drawn after the ripple finished")
        .that(centerPixels.size())
        .isEqualTo(frameCount);
  }

  private void inject(MotionEvent event) {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    uiAutomation.injectInputEvent(event, /* sync= */ true);
    event.recycle();
  }

  /** Advances the clock one frame at a time, letting the Choreographer draw each frame. */
  private static void advanceFrames(Duration duration) {
    Duration frameDelay = Simulator.getFrameDelay();
    for (Duration elapsed = Duration.ZERO;
        elapsed.compareTo(duration) < 0;
        elapsed = elapsed.plus(frameDelay)) {
      shadowOf(getMainLooper()).idleFor(frameDelay);
    }
  }

  private int lastCenterPixel() {
    assertThat(centerPixels).isNotEmpty();
    return centerPixels.get(centerPixels.size() - 1);
  }

  private static String describe(List<Integer> pixels) {
    StringBuilder builder = new StringBuilder();
    for (int pixel : pixels) {
      builder.append(String.format("%08x ", pixel));
    }
    return builder.toString().trim();
  }

  /** Whether a pixel is the white background covered by the red ripple at 5/6 opacity. */
  private static boolean isHeldRipple(int pixel) {
    return isPartlyRipple(pixel) && Math.abs(Color.green(pixel) - 0x2A) <= 2;
  }

  /** Whether a pixel is the white background partly covered by the red ripple. */
  private static boolean isPartlyRipple(int pixel) {
    return Color.red(pixel) == 0xFF
        && Color.green(pixel) > 0x10
        && Color.green(pixel) < 0xF0
        && Color.green(pixel) == Color.blue(pixel);
  }
}
