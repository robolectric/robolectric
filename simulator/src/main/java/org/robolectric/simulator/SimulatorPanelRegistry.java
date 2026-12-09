package org.robolectric.simulator;

import com.google.common.annotations.VisibleForTesting;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import javax.swing.JPanel;

/** A registry of active {@link SimulatorPanel} instances. Should only be used for tests. */
@VisibleForTesting
public final class SimulatorPanelRegistry {
  private static final AtomicReference<JPanel> activePanel = new AtomicReference<>();
  private static final AtomicReference<Supplier<? extends JPanel>> panelSupplier =
      new AtomicReference<>();

  public static void register(JPanel panel) {
    activePanel.set(panel);
  }

  /**
   * Sets how {@link #getActivePanel()} builds the panel when none is registered yet. A headless
   * simulator builds its panel only when it is asked for, so that it starts no Swing and takes no
   * screenshots until then.
   *
   * <p>Public because this registry is loaded outside the simulator's class loader.
   */
  public static void setPanelSupplier(@Nullable Supplier<? extends JPanel> supplier) {
    panelSupplier.set(supplier);
  }

  /**
   * Returns the active panel. If there is none yet, it is built by the supplier set with {@link
   * #setPanelSupplier}, if any, and frames are shown in it from then on.
   */
  @Nullable
  public static JPanel getActivePanel() {
    JPanel panel = activePanel.get();
    if (panel != null) {
      return panel;
    }
    Supplier<? extends JPanel> supplier = panelSupplier.get();
    return supplier != null ? supplier.get() : null;
  }

  private SimulatorPanelRegistry() {}
}
