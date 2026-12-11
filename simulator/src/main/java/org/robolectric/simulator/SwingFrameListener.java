package org.robolectric.simulator;

import android.graphics.Bitmap;
import android.util.Log;
import java.awt.Dimension;
import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.robolectric.util.PerfStatsCollector;

public class SwingFrameListener implements FrameListener {

  private SimulatorFrame simulatorFrame;
  private volatile SimulatorPanel simulatorPanel;
  private volatile Runnable onPanelCreated = () -> {};
  private final AtomicReference<Bitmap> pendingFrame = new AtomicReference<>();
  private final AtomicBoolean isCallbackPending = new AtomicBoolean(false);
  private final int apiLevel;
  private final int width;
  private final int height;

  private final boolean isHeadless;

  public SwingFrameListener(boolean isHeadless, int apiLevel, int width, int height) {
    this.isHeadless = isHeadless;
    this.apiLevel = apiLevel;
    this.width = width;
    this.height = height;
  }

  /**
   * Sets what runs when a headless simulator's panel is built, on the Swing thread. The simulator
   * uses it to send the new panel the current screen.
   */
  void setOnPanelCreated(Runnable onPanelCreated) {
    this.onPanelCreated = onPanelCreated;
  }

  @Override
  public void onInitialize() {
    if (isHeadless) {
      // No window shows a headless simulator's panel, so build it only when something asks for it
      // through SimulatorPanelRegistry, such as a test or script that drives the simulator. Until
      // then Swing does not start and no frames are captured for it.
      SimulatorPanelRegistry.setPanelSupplier(this::getOrCreatePanel);
      return;
    }
    SwingUtilities.invokeLater(() -> {
      this.simulatorPanel = newPanel();
      try {
        UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
      } catch (Exception e) {
        throw new RuntimeException(e);
      }
      simulatorFrame = new SimulatorFrame(simulatorPanel, width, height, apiLevel);
      simulatorFrame.setVisible(true);
      simulatorFrame.toFront();
    });
  }

  /** A simulator with a window wants every frame; a headless one, once its panel is built. */
  @Override
  public boolean isActive() {
    return !isHeadless || simulatorPanel != null;
  }

  /**
   * Returns a headless simulator's panel, building it the first time. The panel is built on the
   * Swing thread, which serializes concurrent first calls.
   */
  SimulatorPanel getOrCreatePanel() {
    SimulatorPanel panel = simulatorPanel;
    if (panel != null) {
      return panel;
    }
    if (SwingUtilities.isEventDispatchThread()) {
      createPanelIfNeeded();
    } else {
      try {
        SwingUtilities.invokeAndWait(this::createPanelIfNeeded);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(e);
      } catch (InvocationTargetException e) {
        throw new IllegalStateException(e.getCause());
      }
    }
    return simulatorPanel;
  }

  private void createPanelIfNeeded() {
    if (simulatorPanel == null) {
      SimulatorPanel panel = newPanel();
      SimulatorPanelRegistry.register(panel);
      simulatorPanel = panel;
      onPanelCreated.run();
    }
  }

  private SimulatorPanel newPanel() {
    SimulatorPanel panel = new SimulatorPanel();
    panel.setPreferredSize(new Dimension(width, height));
    return panel;
  }

  @Override
  public void onFrame(Bitmap bitmap) {
    if (!isActive()) {
      // A frame captured for another listener, such as the screen recorder, before the panel is
      // built.
      bitmap.recycle();
      return;
    }
    Bitmap oldFrame = pendingFrame.getAndSet(bitmap);
    if (oldFrame != null) {
      // frames are being sent faster than swing can process them, drop the old frame.
      Log.w("SwingFrameListener", "dropping frame");
      PerfStatsCollector.getInstance().incrementCount("SwingFrameListener-droppedFrame");
      oldFrame.recycle();
    }

    // don't schedule multiple callbacks if there is one already pending
    if (isCallbackPending.compareAndSet(false, true)) {
      SwingUtilities.invokeLater(this::renderLatestFrame);
    }
  }

  private void renderLatestFrame() {
    isCallbackPending.set(false);
    Bitmap b = pendingFrame.getAndSet(null);
    if (b != null) {
      sendFrameToSwing(b);
      b.recycle();
    }
  }

  private void sendFrameToSwing(Bitmap bitmap) {
    PerfStatsCollector.getInstance()
        .measure("SwingFrameListener-sendFrameToSwing", () -> simulatorPanel.drawBitmap(bitmap));
    SimulatorPanelRegistry.register(simulatorPanel);
  }
}
