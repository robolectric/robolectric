package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;

import android.os.Handler;
import android.os.Message;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.DisplayEventReceiver;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.ReflectorObject;
import org.robolectric.shadow.api.Shadow;

/**
 * A {@link Choreographer} shadow for {@link LooperMode.Mode#RUNNING} on SDK 34–36 (SDK 37+ uses
 * {@link ShadowPausedNoVsyncChoreographer}).
 *
 * <p>{@link LooperMode.Mode#RUNNING} via ShadowPausedNoVsyncChoreographer relies on {@link
 * Choreographer}'s software-based frame timing (rather than VSYNC) for simplicity and performance,
 * using single message posts to the Choreographer's {@link android.os.Looper} without needing a
 * separate timer thread.
 *
 * <p>Because {@code USE_VSYNC = false} mode was broken in SDK 34–36, this shadow effectively
 * reimplements SDK 37's {@code USE_VSYNC = false} algorithm on those SDKs.
 */
@Implements(
    value = Choreographer.class,
    isInAndroidSdk = false,
    minSdk = UPSIDE_DOWN_CAKE,
    maxSdk = BAKLAVA,
    shadowPicker = ShadowChoreographer.Picker.class)
public class ShadowRunningChoreographer extends ShadowPausedChoreographer {

  private static final int MSG_DO_FRAME = 0;
  private static final AtomicLong nextVsyncId = new AtomicLong(1);

  @ReflectorObject private ChoreographerReflector choreographerReflector;

  static void resetVsyncIds() {
    nextVsyncId.set(1);
  }

  @Implementation
  protected void scheduleFrameLocked(long now) {
    if (!choreographerReflector.getFrameScheduled()) {
      choreographerReflector.setFrameScheduled(true);
      enqueueFrameMessage(now);
    }
  }

  @Implementation
  protected void scheduleVsyncLocked() {
    enqueueFrameMessage(SystemClock.uptimeMillis());
  }

  @Implementation
  protected void doFrame(long frameTimeNanos, int frame, DisplayEventReceiver.VsyncEventData data) {
    if (data.frameInterval <= 0) {
      long intervalNanos = getFrameDelay().toNanos();
      data.frameInterval = intervalNanos;
      data.preferredFrameTimelineIndex = 0;
      data.frameTimelinesLength = data.frameTimelines.length;
      for (int i = 0; i < data.frameTimelines.length; i++) {
        DisplayEventReceiver.VsyncEventData.FrameTimeline timeline = data.frameTimelines[i];
        long offset = i * intervalNanos;
        timeline.vsyncId = nextVsyncId.getAndIncrement();
        timeline.deadline = frameTimeNanos + intervalNanos + offset;
        timeline.expectedPresentationTime = timeline.deadline + intervalNanos;
      }
    }
    DisplayEventReceiver receiver = choreographerReflector.getReceiver();
    if (receiver != null) {
      ShadowDisplayEventReceiver shadowReceiver = Shadow.extract(receiver);
      shadowReceiver.setLatestVsyncEventData(data);
    }
    super.doFrame(frameTimeNanos, frame, data);
  }

  private void enqueueFrameMessage(long nowMillis) {
    long lastFrameNanos = choreographerReflector.getLastFrameTimeNanos();
    long nextFrameTimeMs =
        Math.max(
            lastFrameNanos == Long.MIN_VALUE
                ? nowMillis
                : TimeUnit.NANOSECONDS.toMillis(lastFrameNanos + getFrameDelay().toNanos()),
            nowMillis);
    Handler handler = choreographerReflector.getHandler();
    Message msg = handler.obtainMessage(MSG_DO_FRAME);
    msg.setAsynchronous(true);
    handler.sendMessageAtTime(msg, nextFrameTimeMs);
  }
}
