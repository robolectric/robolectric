package org.robolectric.simulator;

import static java.lang.Math.max;
import static java.lang.Math.min;
import static org.robolectric.RuntimeEnvironment.getApiLevel;

import android.app.Activity;
import android.app.Application;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.Display;
import android.view.MotionEvent;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.common.annotations.Beta;
import com.google.common.base.Preconditions;
import com.google.common.base.Strings;
import java.awt.GraphicsEnvironment;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongConsumer;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.LooperMode.Mode;
import org.robolectric.pluginapi.perf.Metadata;
import org.robolectric.pluginapi.perf.PerfStatsReporter;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowInstrumentation;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.shadows.ShadowView;
import org.robolectric.simulator.pluginapi.RemoteControl;
import org.robolectric.simulator.pluginapi.ScreenRecorder;
import org.robolectric.util.PerfStatsCollector;
import org.robolectric.util.PerfStatsPublisher;
import org.robolectric.util.inject.Injector;

/** The main entry point for the Robolectric Simulator for use in existing Robolectric tests. */
@Beta
public final class Simulator {

  static final String FPS_PROPERTY = "robolectric.simulator.fps";
  private static final int DEFAULT_FPS = 60;

  private boolean headless = false;
  private RemoteControl remoteControl = null;

  private final Class<? extends Activity> activityClassToLaunch;
  private Injector injector;
  private PerfStatsCollector perfStatsCollector;
  private PerfStatsPublisher perfStatsPublisher;
  private ScreenUpdateHandler screenUpdateHandler;

  public Simulator() {
    this(null);
  }

  public Simulator(Class<? extends Activity> activityClassToLaunch) {
    this.activityClassToLaunch = activityClassToLaunch;
    // RobolectricTestRunner sets java.awt.headless to true for every test, so decide from whether
    // there is a display to show the window on. Without one, such as on CI, the simulator stays
    // headless, and can still record the screen.
    this.headless = !hasDisplay(System.getProperty("os.name", ""), System.getenv());
    System.setProperty("java.awt.headless", Boolean.toString(headless));
    if (!headless && GraphicsEnvironment.isHeadless()) {
      // AWT reads the property once, so this happens if something used AWT before.
      System.err.println(
          "The simulator can't show a window, because AWT was already initialized in headless"
              + " mode. Create the Simulator before anything else uses AWT.");
      this.headless = true;
    }
    this.injector = new Injector.Builder(Looper.class.getClassLoader()).build();
  }

  public void start() {
    Preconditions.checkState(ShadowView.useRealGraphics());
    Preconditions.checkState(ShadowLooper.looperMode() != Mode.LEGACY);
    ShadowView.setUseRealViewAnimations(true);
    ShadowView.setUseRealDrawTraversals(true);
    configureChoreographer();
    ShadowLog.setCaptureLogsEnabled(false);

    setupPerfStats();

    Application application = RuntimeEnvironment.getApplication();
    DisplayManager displayManager = application.getSystemService(DisplayManager.class);
    Display display = displayManager.getDisplay(Display.DEFAULT_DISPLAY);
    final int apiLevel = getApiLevel();
    final int width = (int) display.getWidth();
    final int height = (int) display.getHeight();

    startUi(apiLevel, width, height);

    if (this.activityClassToLaunch != null) {
      System.err.println("Launching " + this.activityClassToLaunch.getName());
      if (Boolean.parseBoolean(
          System.getProperty("robolectric.useContextStartActivity", "false"))) {
        Context context = RuntimeEnvironment.getApplication().getApplicationContext();
        Intent intent = new Intent(context, this.activityClassToLaunch);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
      } else {
        ShadowInstrumentation.runOnMainSyncNoIdle(
            () -> Robolectric.setupActivity(this.activityClassToLaunch));
      }
    }

    // Inject an off-screen motion event to avoid a blank screen when the simulator first starts.
    postMotionEvent(width, height);

    connectRemoteControl();
    loop(remoteControl::onCycle);
  }

  static void configureChoreographer() {
    if (ShadowLooper.looperMode() != Mode.RUNNING) {
      ShadowChoreographer.setPaused(true);
    }
    ShadowChoreographer.setFrameDelay(getFrameDelay());
  }

  /**
   * Returns the configured Choreographer frame delay based on {@code robolectric.simulator.fps}.
   */
  static Duration getFrameDelay() {
    int fps = Integer.getInteger(FPS_PROPERTY, DEFAULT_FPS);
    Preconditions.checkArgument(fps > 0 && fps <= 1000, "Invalid %s: %s", FPS_PROPERTY, fps);
    return Duration.ofSeconds(1).dividedBy(fps);
  }

  /** Returns whether there is a display that a window can be shown on, like AWT decides it. */
  static boolean hasDisplay(String osName, Map<String, String> environment) {
    if (osName.startsWith("Mac") || osName.startsWith("Windows")) {
      return true;
    }
    // AWT draws with X11, through XWayland on Wayland, so it needs DISPLAY.
    return !Strings.nullToEmpty(environment.get("DISPLAY")).trim().isEmpty();
  }

  void loop(LongConsumer onCycle) {
    ShadowPausedLooper shadowLooper = Shadow.extract(Looper.getMainLooper());
    shadowLooper.idle();
    if (ShadowLooper.looperMode() == Mode.RUNNING) {
      onCycle.accept(SystemClock.uptimeNanos());
      CountDownLatch shutdownLatch = new CountDownLatch(1);
      Runtime.getRuntime().addShutdownHook(new Thread(shutdownLatch::countDown));
      try {
        shutdownLatch.await();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    } else {
      Choreographer.getInstance().postFrameCallback(new SimulatorFrameCallback());
      AtomicBoolean running = new AtomicBoolean(true);
      Runtime.getRuntime().addShutdownHook(new Thread(() -> running.set(false)));
      // Advance ShadowSystemClock by all elapsed wall-clock time, including the time idle() spends
      // rendering and capturing frames. Otherwise the clock falls behind by each frame's render
      // time, and poll() waits a full vsync interval after every frame instead of overlapping it.
      long lastSystemTime = System.nanoTime();
      while (running.get()) {
        // Find the next simulated time at which the main looper has work: the earlier of its next
        // delayed message and the next Choreographer vsync. Either is 0 when nothing is scheduled,
        // so only take the minimum when both are set. (SimulatorFrameCallback re-posts itself every
        // frame, so a vsync is normally always scheduled.)
        long nextTaskTime = shadowLooper.getNextScheduledTaskTime().toMillis();
        long nextVsyncTime = ShadowChoreographer.getNextVsyncTime();
        long timeoutTime =
            nextTaskTime == 0 || nextVsyncTime == 0
                ? max(nextTaskTime, nextVsyncTime)
                : min(nextTaskTime, nextVsyncTime);

        // Sleep in real time until that work is due, or until another thread (such as input from
        // the UI or a remote control) posts a message to the main looper. poll(0) waits forever,
        // so pass 0 only when nothing is scheduled, and at least 1 ms when the deadline has passed.
        shadowLooper.poll(timeoutTime == 0 ? 0 : max(1, timeoutTime - SystemClock.uptimeMillis()));

        // Advance the simulated clock by the real time spent sleeping, so that everything scheduled
        // up to now (including the vsync, if it was what woke us) is due.
        long afterPollTime = System.nanoTime();
        ShadowSystemClock.advanceBy(Duration.ofNanos(afterPollTime - lastSystemTime));
        lastSystemTime = afterPollTime;

        // Run everything that is due: posted messages and, if the vsync came due, a Choreographer
        // frame, which lays out, draws, and captures the screen. Then tell the remote control that
        // a cycle finished.
        shadowLooper.idle();
        onCycle.accept(SystemClock.uptimeNanos());

        // Advance the simulated clock by the real time idle() took (mostly rendering), so the next
        // timeout is measured from now rather than from before the frame was rendered.
        long afterIdleTime = System.nanoTime();
        ShadowSystemClock.advanceBy(Duration.ofNanos(afterIdleTime - lastSystemTime));
        lastSystemTime = afterIdleTime;
      }
    }
  }

  private void startUi(int apiLevel, int width, int height) {
    SwingFrameListener swingFrameListener =
        new SwingFrameListener(headless, apiLevel, width, height);

    ScreenRecorderFrameListener screenRecorderFrameListener = null;
    if (Boolean.parseBoolean(System.getProperty("robolectric.recordVideo", "false"))) {
      screenRecorderFrameListener =
          new ScreenRecorderFrameListener(
              injector.getInstance(ScreenRecorder.class), width, height);
    }
    screenUpdateHandler =
        ScreenUpdateHandler.create(screenRecorderFrameListener, swingFrameListener);
    ScreenUpdateHandler handler = screenUpdateHandler;
    if (handler != null) {
      // A headless simulator builds its panel when it is first asked for; send it the screen then.
      swingFrameListener.setOnPanelCreated(() -> handler.requestFrameFor(swingFrameListener));
      handler.requestStartUi();
    }
  }

  private void postMotionEvent(int width, int height) {
    UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    MotionEvent androidEvent =
        MotionEvent.obtain(
            /* downTime= */ 0,
            /* eventTime= */ SystemClock.uptimeMillis(),
            /* action= */ MotionEvent.ACTION_MOVE,
            /* x= */ width,
            /* y= */ height,
            /* metaState= */ 0);

    new Handler(Looper.getMainLooper())
        .post(() -> uiAutomation.injectInputEvent(androidEvent, true));
  }

  private void connectRemoteControl() {
    // The default RemoteControl is a no-op stub.
    remoteControl = injector.getInstance(RemoteControl.class);
    remoteControl.connect(
        InstrumentationRegistry.getInstrumentation()
            .getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES),
        Looper.getMainLooper());
  }

  private void setupPerfStats() {
    perfStatsCollector = PerfStatsCollector.getInstance();
    perfStatsCollector.putMetadata(new Metadata(RuntimeEnvironment.getApiLevel()));
    List<PerfStatsReporter> perfStatsReporters =
        Arrays.asList(injector.getInstance(PerfStatsReporter[].class));
    perfStatsPublisher = PerfStatsPublisher.getInstance();
    perfStatsPublisher.addReporters(perfStatsReporters);
    perfStatsPublisher.doFinalReportOnShutdown(() -> {
      // Reuse the shutdown hook to logMemoryAndCpu, otherwise output of perfstats can collide
      // with
      // logMemoryAndCpu if they both log to System.err
      logMemoryAndCpu();
      System.err.println();
      // there is no test runner reporting the data, so report first here before the finalReport
      // runs
      perfStatsPublisher.report(perfStatsCollector);
    });

    if (perfStatsReporters.isEmpty()) {
      // there won't be a perf stats shutdown hook - add our own here to log memory and CPU
      Runtime.getRuntime().addShutdownHook(new Thread(Simulator::logMemoryAndCpu));
    }
  }

  private static void logMemoryAndCpu() {
    System.err.println();
    System.err.printf(
        "Java heap info: totalMemory %dm, maxMemory %dm%n",
        (Runtime.getRuntime().totalMemory() / 1024 / 1024),
        (Runtime.getRuntime().maxMemory() / 1024 / 1024));
    ProcessHandle.current()
        .info()
        .totalCpuDuration()
        .ifPresent(duration -> {
          System.err.printf("Java process total CPU time: %.1fs%n", duration.toMillis() / 1000.0);
        });
  }

  private static class SimulatorFrameCallback implements Choreographer.FrameCallback {
    @Override
    public void doFrame(long frameTimeNanos) {
      Choreographer.getInstance().postFrameCallback(this);
    }
  }
}
