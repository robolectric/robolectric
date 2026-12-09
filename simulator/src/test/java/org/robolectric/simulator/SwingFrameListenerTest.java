package org.robolectric.simulator;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Color;
import android.os.Looper;
import android.view.View;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.time.Duration;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(AndroidJUnit4.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = Config.NEWEST_SDK)
public class SwingFrameListenerTest {

  private static final int WIDTH = 320;
  private static final int HEIGHT = 470;

  private SwingFrameListener listener;
  private ScreenUpdateHandler handler;

  @Before
  public void setUp() {
    clearRegistry();
    Activity activity = Robolectric.setupActivity(Activity.class);
    View view = new View(activity);
    view.setBackgroundColor(Color.RED);
    activity.setContentView(view);
    shadowOf(Looper.getMainLooper()).idle();

    listener = new SwingFrameListener(/* isHeadless= */ true, 36, WIDTH, HEIGHT);
    handler = ScreenUpdateHandler.create(listener);
    listener.setOnPanelCreated(() -> handler.requestFrameFor(listener));
    handler.requestStartUi();
  }

  @After
  public void tearDown() {
    clearRegistry();
  }

  @Test
  public void headless_buildsNoPanelAndTakesNoScreenshotsUntilAsked() {
    handler.requestUpdateScreen();
    shadowOf(Looper.getMainLooper()).idle();

    assertThat(listener.isActive()).isFalse();
    assertThat(handler.getScreenshotCount()).isEqualTo(0);
  }

  @Test
  public void headless_getActivePanel_buildsPanelThatReceivesCurrentScreen() throws Exception {
    JPanel panel = SimulatorPanelRegistry.getActivePanel();

    assertThat(panel).isInstanceOf(SimulatorPanel.class);
    assertThat(SimulatorPanelRegistry.getActivePanel()).isSameInstanceAs(panel);
    assertThat(listener.isActive()).isTrue();

    // The panel is sent the current screen without waiting for another draw.
    shadowOf(Looper.getMainLooper()).idle();
    assertThat(handler.getScreenshotCount()).isEqualTo(1);
    assertThat(centerColor(panel)).isEqualTo(java.awt.Color.RED);

    // Later updates reach it too.
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
    handler.requestUpdateScreen();
    shadowOf(Looper.getMainLooper()).idle();
    assertThat(handler.getScreenshotCount()).isEqualTo(2);
  }

  private static java.awt.Color centerColor(JPanel panel) throws Exception {
    BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
    // Let the frame reach the panel on the Swing thread, then paint it there.
    SwingUtilities.invokeAndWait(() -> {
      Dimension size = panel.getPreferredSize();
      panel.setSize(size);
      Graphics2D graphics = image.createGraphics();
      panel.paint(graphics);
      graphics.dispose();
    });
    return new java.awt.Color(image.getRGB(WIDTH / 2, HEIGHT / 2));
  }

  private static void clearRegistry() {
    SimulatorPanelRegistry.register(null);
    SimulatorPanelRegistry.setPanelSupplier(null);
  }
}
