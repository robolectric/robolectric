package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.R;
import static android.os.Build.VERSION_CODES.S;
import static android.os.Build.VERSION_CODES.S_V2;
import static android.os.Build.VERSION_CODES.TIRAMISU;
import static androidx.test.core.app.ApplicationProvider.getApplicationContext;
import static com.google.common.truth.Truth.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.annotation.RequiresApi;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManager.DisplayListener;
import android.hardware.display.DisplayManagerGlobal;
import android.hardware.display.VirtualDisplay;
import android.hardware.display.VirtualDisplayConfig;
import android.media.projection.MediaProjection;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.Surface;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.google.common.util.concurrent.MoreExecutors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nullable;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.Bootstrap;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** Unit tests for {@link ShadowDisplayManagerGlobal} */
@RunWith(AndroidJUnit4.class)
public class ShadowDisplayManagerGlobalTest {

  private static final int DISPLAY_WIDTH = 720;
  private static final int DISPLAY_HEIGHT = 1280;
  private static final int DISPLAY_DPI = 160;

  @Test
  public void testDisplayManagerGlobal_backgroundThreadRaceCondition() throws Exception {
    // Simulate the end of a test / resetting DisplayManagerGlobal
    ShadowDisplayManagerGlobal.reset();

    AtomicReference<DisplayInfo> bgDisplayInfo = new AtomicReference<>();
    CountDownLatch latch = new CountDownLatch(1);

    Thread bgThread =
        new Thread(() -> {
          bgDisplayInfo.set(
              DisplayManagerGlobal.getInstance().getDisplayInfo(Display.DEFAULT_DISPLAY));
          latch.countDown();
        });
    bgThread.start();
    latch.await(5, TimeUnit.SECONDS);

    // In the old implementation, calling getInstance() on a background thread before
    // setDisplayConfiguration was called would incorrectly cache Display 0 with 0 density.
    // In the new implementation, it returns null until configureDefaultDisplay is called.
    if (bgDisplayInfo.get() != null) {
      assertThat(bgDisplayInfo.get().logicalDensityDpi).isGreaterThan(0);
    }

    // Now simulate the main thread setting up the display configuration for a new test
    Configuration configuration = new Configuration();
    DisplayMetrics displayMetrics = new DisplayMetrics();
    displayMetrics.densityDpi = DISPLAY_DPI;
    displayMetrics.widthPixels = DISPLAY_WIDTH;
    displayMetrics.heightPixels = DISPLAY_HEIGHT;
    Bootstrap.setDisplayConfiguration(configuration, displayMetrics);

    DisplayInfo displayInfo =
        DisplayManagerGlobal.getInstance().getDisplayInfo(Display.DEFAULT_DISPLAY);
    assertThat(displayInfo).isNotNull();
    assertThat(displayInfo.logicalDensityDpi).isEqualTo(DISPLAY_DPI);
  }

  @Test
  @Config(minSdk = P)
  public void testVirtualDisplay_create() {
    Surface surface = new Surface(new SurfaceTexture(0));
    VirtualDisplay virtualDisplay = createVirtualDisplay(surface);

    Rect size = new Rect();
    virtualDisplay.getDisplay().getRectSize(size);
    DisplayMetrics displayMetrics = new DisplayMetrics();
    virtualDisplay.getDisplay().getMetrics(displayMetrics);

    assertThat(displayMetrics.densityDpi).isEqualTo(DISPLAY_DPI);
    assertThat(displayMetrics.heightPixels).isEqualTo(DISPLAY_HEIGHT);
    assertThat(displayMetrics.widthPixels).isEqualTo(DISPLAY_WIDTH);
    assertThat(size).isEqualTo(new Rect(0, 0, DISPLAY_WIDTH, DISPLAY_HEIGHT));

    assertThat(virtualDisplay.getSurface()).isEqualTo(surface);
    assertThat(virtualDisplay.getDisplay().getDisplayId()).isNotEqualTo(Display.DEFAULT_DISPLAY);
    assertThat(virtualDisplay.getDisplay().getName()).isEqualTo("name");
    assertThat(virtualDisplay.getDisplay().getFlags()).isEqualTo(Display.FLAG_PRESENTATION);
  }

  @Test
  @Config(minSdk = P)
  public void testVirtualDisplay_setsOwnerUid() {
    VirtualDisplay virtualDisplay = createVirtualDisplay(null);

    assertThat(virtualDisplay.getDisplay().getOwnerUid()).isEqualTo(Process.myUid());
  }

  @Test
  @Config(minSdk = P)
  public void testVirtualDisplay_resize() {
    VirtualDisplay virtualDisplay = createVirtualDisplay(null);

    virtualDisplay.resize(DISPLAY_WIDTH + 1, DISPLAY_HEIGHT + 1, DISPLAY_DPI + 1);

    Rect size = new Rect();
    virtualDisplay.getDisplay().getRectSize(size);
    DisplayMetrics displayMetrics = new DisplayMetrics();
    virtualDisplay.getDisplay().getMetrics(displayMetrics);

    assertThat(displayMetrics.densityDpi).isEqualTo(DISPLAY_DPI + 1);
    assertThat(displayMetrics.heightPixels).isEqualTo(DISPLAY_HEIGHT + 1);
    assertThat(displayMetrics.widthPixels).isEqualTo(DISPLAY_WIDTH + 1);
  }

  @Test
  @Config(minSdk = P)
  public void testVirtualDisplay_release() {
    VirtualDisplay virtualDisplay = createVirtualDisplay(null);
    int displayId = virtualDisplay.getDisplay().getDisplayId();
    virtualDisplay.release();

    assertThat(DisplayManagerGlobal.getInstance().getDisplayInfo(displayId)).isNull();
  }

  @Test
  @Config(minSdk = Q)
  public void testVirtualDisplay_setSurfaceTogglesState() {
    Surface surface = new Surface(new SurfaceTexture(0));
    VirtualDisplay virtualDisplay = createVirtualDisplay(surface);

    assertThat(virtualDisplay.getDisplay().getState()).isEqualTo(Display.STATE_ON);
    DisplayListener listener = mock(DisplayListener.class);
    getApplicationContext()
        .getSystemService(DisplayManager.class)
        .registerDisplayListener(listener, new Handler(Looper.getMainLooper()));

    // Set the surface to null and verify display turns off and listeners are notified.
    virtualDisplay.setSurface(null);
    ShadowLooper.idleMainLooper();

    assertThat(virtualDisplay.getDisplay().getState()).isEqualTo(Display.STATE_OFF);
    verify(listener).onDisplayChanged(virtualDisplay.getDisplay().getDisplayId());
  }

  @Test
  @Config(minSdk = TIRAMISU)
  public void testVirtualDisplay_vdmPath() throws Exception {
    ShadowDisplayManagerGlobal shadow = Shadow.extract(DisplayManagerGlobal.getInstance());
    Object mDm = ReflectionHelpers.getField(shadow, "mDm");

    VirtualDisplayConfig config = createConfig(null);

    Class<?> callbackClass = Class.forName("android.hardware.display.IVirtualDisplayCallback");
    Object callback = ReflectionHelpers.createNullProxy(callbackClass);

    Class<?> virtualDeviceClass = Class.forName("android.companion.virtual.IVirtualDevice");
    Object virtualDevice = ReflectionHelpers.createNullProxy(virtualDeviceClass);

    String packageName = "test.package";

    int displayId =
        ReflectionHelpers.callInstanceMethod(
            mDm,
            "createVirtualDisplay",
            ClassParameter.from(VirtualDisplayConfig.class, config),
            ClassParameter.from(callbackClass, callback),
            ClassParameter.from(Object.class, virtualDevice),
            ClassParameter.from(String.class, packageName));

    assertThat(DisplayManagerGlobal.getInstance().getDisplayInfo(displayId)).isNotNull();
    assertThat(DisplayManagerGlobal.getInstance().getDisplayInfo(displayId).ownerPackageName)
        .isEqualTo(packageName);
  }

  @Test
  @Config(minSdk = R)
  public void testVirtualDisplay_rPath() throws Exception {
    ShadowDisplayManagerGlobal shadow = Shadow.extract(DisplayManagerGlobal.getInstance());
    Object mDm = ReflectionHelpers.getField(shadow, "mDm");

    VirtualDisplayConfig config = createConfig(null);

    Class<?> callbackClass = Class.forName("android.hardware.display.IVirtualDisplayCallback");
    Object callback = ReflectionHelpers.createNullProxy(callbackClass);

    Class<?> mediaProjectionClass = Class.forName("android.media.projection.IMediaProjection");
    Object mediaProjection = ReflectionHelpers.createNullProxy(mediaProjectionClass);

    String packageName = "test.package";

    int displayId =
        ReflectionHelpers.callInstanceMethod(
            mDm,
            "createVirtualDisplay",
            ClassParameter.from(VirtualDisplayConfig.class, config),
            ClassParameter.from(callbackClass, callback),
            ClassParameter.from(mediaProjectionClass, mediaProjection),
            ClassParameter.from(String.class, packageName));

    assertThat(DisplayManagerGlobal.getInstance().getDisplayInfo(displayId)).isNotNull();
    assertThat(DisplayManagerGlobal.getInstance().getDisplayInfo(displayId).ownerPackageName)
        .isEqualTo(packageName);
  }

  private VirtualDisplay createVirtualDisplay(@Nullable Surface surface) {
    if (RuntimeEnvironment.getApiLevel() <= Q) {
      return ReflectionHelpers.callInstanceMethod(
          DisplayManagerGlobal.getInstance(),
          "createVirtualDisplay",
          ClassParameter.from(Context.class, getApplicationContext()),
          ClassParameter.from(MediaProjection.class, null),
          ClassParameter.from(String.class, "name"),
          ClassParameter.from(int.class, DISPLAY_WIDTH),
          ClassParameter.from(int.class, DISPLAY_HEIGHT),
          ClassParameter.from(int.class, DISPLAY_DPI),
          ClassParameter.from(Surface.class, surface),
          ClassParameter.from(int.class, 123),
          ClassParameter.from(VirtualDisplay.Callback.class, mock(VirtualDisplay.Callback.class)),
          ClassParameter.from(Handler.class, Handler.getMain()),
          ClassParameter.from(String.class, "123"));
    } else if (RuntimeEnvironment.getApiLevel() <= S) {
      return ReflectionHelpers.callInstanceMethod(
          DisplayManagerGlobal.getInstance(),
          "createVirtualDisplay",
          ClassParameter.from(Context.class, getApplicationContext()),
          ClassParameter.from(MediaProjection.class, null),
          ClassParameter.from(VirtualDisplayConfig.class, createConfig(surface)),
          ClassParameter.from(VirtualDisplay.Callback.class, mock(VirtualDisplay.Callback.class)),
          ClassParameter.from(Handler.class, Handler.getMain()));
    } else if (RuntimeEnvironment.getApiLevel() <= S_V2) {
      return ReflectionHelpers.callInstanceMethod(
          DisplayManagerGlobal.getInstance(),
          "createVirtualDisplay",
          ClassParameter.from(Context.class, getApplicationContext()),
          ClassParameter.from(MediaProjection.class, null),
          ClassParameter.from(VirtualDisplayConfig.class, createConfig(surface)),
          ClassParameter.from(VirtualDisplay.Callback.class, mock(VirtualDisplay.Callback.class)),
          ClassParameter.from(Handler.class, Handler.getMain()),
          ClassParameter.from(Context.class, getApplicationContext()));
    } else if (RuntimeEnvironment.getApiLevel() <= TIRAMISU) {
      return ReflectionHelpers.callInstanceMethod(
          DisplayManagerGlobal.getInstance(),
          "createVirtualDisplay",
          ClassParameter.from(Context.class, getApplicationContext()),
          ClassParameter.from(MediaProjection.class, null),
          ClassParameter.from(VirtualDisplayConfig.class, createConfig(surface)),
          ClassParameter.from(VirtualDisplay.Callback.class, mock(VirtualDisplay.Callback.class)),
          ClassParameter.from(Executor.class, MoreExecutors.directExecutor()),
          ClassParameter.from(Context.class, getApplicationContext()));
    } else {
      return DisplayManagerGlobal.getInstance()
          .createVirtualDisplay(
              getApplicationContext(),
              null,
              createConfig(surface),
              mock(VirtualDisplay.Callback.class),
              MoreExecutors.directExecutor());
    }
  }

  @RequiresApi(R)
  private static VirtualDisplayConfig createConfig(@Nullable Surface surface) {
    return new VirtualDisplayConfig.Builder("name", DISPLAY_WIDTH, DISPLAY_HEIGHT, DISPLAY_DPI)
        .setSurface(surface)
        .setFlags(123)
        .build();
  }
}
