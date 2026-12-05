package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static android.os.Build.VERSION_CODES.R;
import static android.os.Build.VERSION_CODES.S;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static com.google.common.base.Preconditions.checkState;
import static dalvik.annotation.compat.VersionCodes.BAKLAVA;
import static org.robolectric.RuntimeEnvironment.getApiLevel;
import static org.robolectric.shadows.ShadowLooper.looperMode;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;
import android.view.Choreographer.FrameCallback;
import android.view.DisplayEventReceiver;
import java.time.Duration;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.LooperMode.Mode;
import org.robolectric.annotation.RealObject;
import org.robolectric.annotation.Resetter;
import org.robolectric.util.PerfStatsCollector;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.Static;
import org.robolectric.util.reflector.WithType;

/**
 * The shadow API for {@link android.view.Choreographer}.
 *
 * <p>Different shadow implementations will be used depending on the current {@link LooperMode}. See
 * {@link ShadowLegacyChoreographer} and {@link ShadowPausedChoreographer} for details.
 */
@Implements(value = Choreographer.class, shadowPicker = ShadowChoreographer.Picker.class)
public abstract class ShadowChoreographer {

  @RealObject Choreographer realObject;
  private ChoreographerReflector reflector;

  private static volatile boolean isPaused = false;

  private static volatile Duration frameDelay = Duration.ofMillis(getDefaultFrameDelay());

  static {
    if (getApiLevel() >= CINNAMON_BUN) {
      Choreographer.setFrameDelay(frameDelay.toMillis());
    }
  }

  /**
   * This field is only used when {@link #isPaused()} is true. It represents the next scheduled
   * vsync time (with respect to the system clock). See the {@link #getNextVsyncTime()} javadoc for
   * more details.
   */
  private static volatile long nextVsyncTimeNanos;

  public static class Picker extends LooperShadowPicker<ShadowChoreographer> {

    public Picker() {
      super(
          ShadowLegacyChoreographer.class,
          ShadowPausedChoreographer.class,
          ShadowRunningChoreographer.class);
    }

    @Override
    @SuppressWarnings("deprecation") // This is Robolectric library code
    public Class<? extends ShadowChoreographer> pickShadowClass() {
      if (getApiLevel() > BAKLAVA) {
        // legacy LooperMode is not supported on > BAKLAVA, so just use
        // ShadowPausedNoVsyncChoreographer
        return ShadowPausedNoVsyncChoreographer.class;
      }
      return super.pickShadowClass();
    }
  }

  /**
   * Sets the delay between each frame. Note that the frames use the {@link ShadowSystemClock} and
   * so have the same fidelity, when using the paused looper mode (which is the only mode supported
   * by {@code ShadowDisplayEventReceiver}) the clock has millisecond fidelity.
   *
   * <p>Reasonable delays may be 15ms (approximating 60fps ~16.6ms), 10ms (approximating 90fps
   * ~11.1ms), and 30ms (approximating 30fps ~33.3ms). Choosing too small of a frame delay may
   * increase runtime as animation frames will have more steps.
   *
   * <p>Only works in {@link LooperMode.Mode#PAUSED}, {@link LooperMode.Mode#INSTRUMENTATION_TEST},
   * and {@link LooperMode.Mode#RUNNING} looper modes.
   */
  public static void setFrameDelay(Duration delay) {
    checkState(!ShadowLooper.looperMode().equals(Mode.LEGACY), "Looper cannot be %s", Mode.LEGACY);
    frameDelay = delay;
    if (getApiLevel() >= CINNAMON_BUN) {
      Choreographer.setFrameDelay(delay.toMillis());
    }
  }

  /** See {@link #setFrameDelay(Duration)}. */
  public static Duration getFrameDelay() {
    checkState(!ShadowLooper.looperMode().equals(Mode.LEGACY), "Looper cannot be %s", Mode.LEGACY);
    return frameDelay;
  }

  /**
   * Sets whether posting a frame should auto advance the clock or not. When paused the clock is not
   * auto advanced, when unpaused the clock is advanced by the frame delay every time a frame
   * callback is added. The default is not paused.
   *
   * <p>Only works in {@link LooperMode.Mode#PAUSED} and {@link
   * LooperMode.Mode#INSTRUMENTATION_TEST} looper modes. Has no effect in {@link
   * LooperMode.Mode#RUNNING} looper mode, where the clock advances automatically in real time.
   */
  public static void setPaused(boolean paused) {
    checkState(!ShadowLooper.looperMode().equals(Mode.LEGACY), "Looper cannot be %s", Mode.LEGACY);
    isPaused = paused;
  }

  /** See {@link #setPaused(boolean)}. */
  public static boolean isPaused() {
    checkState(!ShadowLooper.looperMode().equals(Mode.LEGACY), "Looper cannot be %s", Mode.LEGACY);
    return isPaused;
  }

  /**
   * @deprecated use {@link #getNextVsyncTimeNanos()} instead
   */
  @Deprecated
  public static long getNextVsyncTime() {
    return Duration.ofNanos(getNextVsyncTimeNanos()).toMillis();
  }

  /**
   * This field is only used when {@link ShadowChoreographer#isPaused()} is true. It represents the
   * next scheduled vsync time (with respect to the system clock). When the system clock is advanced
   * to or beyond this time, a Choreographer frame will be triggered. It may be useful for tests to
   * know when the next scheduled vsync time is in order to determine how long to idle the main
   * looper in order to trigger the next Choreographer callback.
   */
  public static long getNextVsyncTimeNanos() {
    return nextVsyncTimeNanos;
  }

  static void setNextVsyncTimeNanos(long nextVsyncTimeNanos) {
    ShadowChoreographer.nextVsyncTimeNanos = nextVsyncTimeNanos;
  }

  /**
   * Allows application to specify a fixed amount of delay when {@link
   * Choreographer#postCallback(int, Runnable, Object)} is invoked. The default delay value is 0.
   * This can be used to avoid infinite animation tasks to be spawned when the Robolectric {@link
   * org.robolectric.util.Scheduler} is in {@link org.robolectric.util.Scheduler.IdleState#PAUSED}
   * mode.
   *
   * <p>Only supported in {@link LooperMode.Mode#LEGACY}
   *
   * @deprecated Use the {@link Mode#PAUSED} looper instead.
   */
  @Deprecated
  public static void setPostCallbackDelay(int delayMillis) {
    checkState(ShadowLooper.looperMode().equals(Mode.LEGACY), "Looper must be %s", Mode.LEGACY);
    ShadowLegacyChoreographer.setPostCallbackDelay(delayMillis);
  }

  /**
   * Allows application to specify a fixed amount of delay when {@link
   * Choreographer#postFrameCallback(FrameCallback)} is invoked. The default delay value is 0. This
   * can be used to avoid infinite animation tasks to be spawned when in LooperMode PAUSED or {@link
   * org.robolectric.util.Scheduler.IdleState#PAUSED} and displaying an animation.
   *
   * @deprecated Use the {@link Mode#PAUSED} looper and {@link #setPaused(boolean)} and {@link
   *     #setFrameDelay(Duration)} to configure the vsync event behavior.
   */
  @Deprecated
  public static void setPostFrameCallbackDelay(int delayMillis) {
    if (looperMode() == Mode.LEGACY) {
      ShadowLegacyChoreographer.setPostFrameCallbackDelay(delayMillis);
    } else {
      setPaused(delayMillis != 0);
      setFrameDelay(Duration.ofMillis(delayMillis == 0 ? 1 : delayMillis));
    }
  }

  /**
   * Return the current inter-frame interval.
   *
   * <p>Can only be used in {@link LooperMode.Mode#LEGACY}
   *
   * @return Inter-frame interval.
   * @deprecated Use the {@link Mode#PAUSED} looper and {@link #getFrameDelay()} to configure the
   *     frame delay.
   */
  @Deprecated
  public static long getFrameInterval() {
    checkState(ShadowLooper.looperMode().equals(Mode.LEGACY), "Looper must be %s", Mode.LEGACY);
    return ShadowLegacyChoreographer.getFrameInterval();
  }

  /**
   * Set the inter-frame interval used to advance the clock. By default, this is set to 1ms.
   *
   * <p>Only supported in {@link LooperMode.Mode#LEGACY}
   *
   * @param frameInterval Inter-frame interval.
   * @deprecated Use the {@link Mode#PAUSED} looper and {@link #setFrameDelay(Duration)} to
   *     configure the frame delay.
   */
  @Deprecated
  public static void setFrameInterval(long frameInterval) {
    checkState(ShadowLooper.looperMode().equals(Mode.LEGACY), "Looper must be %s", Mode.LEGACY);
    ShadowLegacyChoreographer.setFrameInterval(frameInterval);
  }

  @Implementation(maxSdk = R)
  protected void doFrame(long frameTimeNanos, int frame) {
    if (reflector == null) {
      reflector = reflector(ChoreographerReflector.class, realObject);
    }
    PerfStatsCollector.getInstance()
        .measure("doFrame", () -> reflector.doFrame(frameTimeNanos, frame));
  }

  @Implementation(minSdk = S)
  protected void doFrame(
      long frameTimeNanos,
      int frame,
      @ClassName("android.view.DisplayEventReceiver$VsyncEventData") Object vsyncEventData) {
    if (reflector == null) {
      reflector = reflector(ChoreographerReflector.class, realObject);
    }
    PerfStatsCollector.getInstance()
        .measure("doFrame", () -> reflector.doFrame(frameTimeNanos, frame, vsyncEventData));
  }

  @Resetter
  public static void reset() {
    nextVsyncTimeNanos = 0;
    isPaused = false;
    frameDelay = Duration.ofMillis(getDefaultFrameDelay());
    if (getApiLevel() >= CINNAMON_BUN) {
      Choreographer.setFrameDelay(frameDelay.toMillis());
    }
    if (getApiLevel() >= UPSIDE_DOWN_CAKE && getApiLevel() <= BAKLAVA) {
      ShadowRunningChoreographer.resetVsyncIds();
    }
    ShadowBackdropFrameRenderer.reset();
  }

  @Implementation(minSdk = CINNAMON_BUN, maxSdk = CINNAMON_BUN)
  protected static long getDefaultFrameDelay() {
    // Uses 15ms to approximate 60fps.
    return Integer.getInteger("robolectric.defaultFrameDelayMs", 15);
  }

  /** Accessor interface for {@link Choreographer}'s internals */
  @ForType(Choreographer.class)
  protected interface ChoreographerReflector {

    @Accessor("mLastFrameTimeNanos")
    long getLastFrameTimeNanos();

    @Accessor("mLastFrameTimeNanos")
    void setLastFrameTimeNanos(long time);

    @Accessor("mCallbackQueues")
    Object[] getCallbackQueues();

    @Accessor("mCallbackPool")
    void setCallbackPool(Object callbackPool);

    @Accessor("mFrameScheduled")
    boolean getFrameScheduled();

    @Accessor("mFrameScheduled")
    void setFrameScheduled(boolean frameScheduled);

    @Accessor("mCallbacksRunning")
    void setCallbacksRunning(boolean callbacksRunning);

    @Direct
    void doFrame(long frameTimeNanos, int frame);

    @Direct
    void doFrame(
        long frameTimeNanos,
        int frame,
        @WithType("android.view.DisplayEventReceiver$VsyncEventData") Object vsyncEventData);

    @Accessor("mDisplayEventReceiver")
    DisplayEventReceiver getReceiver();

    @Accessor("sThreadInstance")
    @Static
    ThreadLocal<Choreographer> getThreadInstance();

    @Accessor("mLooper")
    Looper getLooper();

    @Accessor("mHandler")
    Handler getHandler();

    @Direct
    void __constructor__(Looper looper);

    @Direct
    void __constructor__(Looper looper, int vsyncSource, long layerHandle);

    @Direct
    void __constructor__(Looper looper, int vsyncSource);

    @Accessor("mFrameData")
    /*android.view.Choreographer$FrameData*/ Object getFrameData();

    @Accessor("mLastFrameIntervalNanos")
    void setLastFrameIntervalNanos(long val);

    @Accessor("mFrameInfo")
    Object /* FrameInfo */ getFrameInfo();

    @Accessor("mAnimationTime")
    Object /* AnimationTime */ getAnimationTime();

    @Direct
    boolean isNoMoreResyncFlagEnabled();
  }

  /** Accessor interface for {@link Choreographer}'s CallbackQueue internals */
  @ForType(className = "android.view.Choreographer$CallbackQueue")
  protected interface CallbackQueueReflector {
    @Accessor("mHead")
    void setHead(Object head);
  }
}
