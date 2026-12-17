package org.robolectric.shadows;

import static android.os.Looper.getMainLooper;
import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.HardwareRenderer;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.view.Gravity;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowViewRootImpl.ViewRootImplReflector;
import org.robolectric.util.ReflectionHelpers;

/**
 * Advancing the clock while a view animates forever must not rasterize every frame.
 *
 * <p>On SDK 37, where real draw traversals are always on, each animation frame was drawn and
 * rendered by HWUI, about 66 frames per second of clock time. With a full-screen runtime shader at
 * phone resolution that made advancing the clock about 60 times slower than on SDK 36.
 */
@RunWith(RobolectricTestRunner.class)
@Config(
    sdk = {36, 37},
    qualifiers = "w360dp-h800dp-xxhdpi")
public class ContinuousAnimationRenderingTest {
  private static final String SHADER =
      "uniform float t; half4 main(float2 p) { return half4(fract(p.x / 100 + t), 0.5, 0.5, 1); }";

  @Test
  public void infiniteAnimation_advancingClock_doesNotRenderEveryFrame() {
    assertThat(framesRasterizedWhileAnimating(new ColorView(getActivityContext()))).isEqualTo(0);
  }

  @Test
  public void infiniteRuntimeShaderAnimation_advancingClock_doesNotRenderEveryFrame() {
    assertThat(framesRasterizedWhileAnimating(new ShaderView(getActivityContext()))).isEqualTo(0);
  }

  @Test
  public void pixelCopy_afterAdvancingClock_showsCurrentContent() throws Exception {
    ColorView animated = new ColorView(getActivityContext());
    FrameLayout root = new FrameLayout(activity);
    root.addView(
        animated,
        new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    View layered = new View(activity);
    layered.setBackgroundColor(Color.RED);
    layered.setLayerType(View.LAYER_TYPE_HARDWARE, null);
    root.addView(layered, new FrameLayout.LayoutParams(300, 300, Gravity.BOTTOM | Gravity.START));
    activity.setContentView(root);
    shadowOf(getMainLooper()).idle();
    ValueAnimator animator = ValueAnimator.ofFloat(0, 1);
    animator.setDuration(1000);
    animator.setRepeatCount(ValueAnimator.INFINITE);
    animator.addUpdateListener(a -> animated.setProgress((float) a.getAnimatedValue()));
    animator.start();
    shadowOf(getMainLooper()).idleFor(Duration.ofMillis(500));
    animator.cancel();
    animated.setProgress(1);
    layered.setBackgroundColor(Color.BLUE);
    shadowOf(getMainLooper()).idle();

    Window window = activity.getWindow();
    View decorView = window.getDecorView();
    Bitmap bitmap =
        Bitmap.createBitmap(decorView.getWidth(), decorView.getHeight(), Bitmap.Config.ARGB_8888);
    CountDownLatch latch = new CountDownLatch(1);
    PixelCopy.request(window, bitmap, result -> latch.countDown(), new Handler(getMainLooper()));
    shadowOf(getMainLooper()).idle();
    assertThat(latch.await(1, TimeUnit.SECONDS)).isTrue();

    assertThat(bitmap.getPixel(bitmap.getWidth() / 2, bitmap.getHeight() / 2)).isEqualTo(Color.RED);
    assertThat(bitmap.getPixel(10, bitmap.getHeight() - 10)).isEqualTo(Color.BLUE);
  }

  @Test
  public void pixelCopy_doesNotCauseTraversals() {
    getActivityContext();
    View view = new View(activity);
    view.setBackgroundColor(Color.RED);
    activity.setContentView(view);
    shadowOf(getMainLooper()).idle();
    AtomicInteger preDraws = new AtomicInteger();
    activity
        .getWindow()
        .getDecorView()
        .getViewTreeObserver()
        .addOnPreDrawListener(() -> {
          preDraws.incrementAndGet();
          return true;
        });

    Window window = activity.getWindow();
    Bitmap bitmap =
        Bitmap.createBitmap(
            window.getDecorView().getWidth(),
            window.getDecorView().getHeight(),
            Bitmap.Config.ARGB_8888);
    PixelCopy.request(window, bitmap, result -> {}, new Handler(getMainLooper()));
    shadowOf(getMainLooper()).idle();

    assertThat(preDraws.get()).isEqualTo(0);
  }

  /**
   * Screenshot code outside Robolectric may draw a view with its window's own renderer, as {@link
   * HardwareRenderingScreenshot} does, so that renderer must rasterize when used directly.
   */
  @Test
  public void windowRenderer_drawingIntoOwnSurface_rasterizes() {
    View view = redContentView();
    HardwareRenderer renderer = ReflectionHelpers.callInstanceMethod(view, "getThreadedRenderer");
    assertThat(renderToBitmap(renderer, view).getPixel(view.getWidth() / 2, view.getHeight() / 2))
        .isEqualTo(Color.RED);
  }

  /**
   * Screenshot code outside Robolectric may also draw a window's view with a renderer of its own.
   */
  @Test
  public void separateRenderer_drawingWindowView_rasterizes() {
    View view = redContentView();
    HardwareRenderer renderer = new HardwareRenderer();
    try {
      assertThat(renderToBitmap(renderer, view).getPixel(view.getWidth() / 2, view.getHeight() / 2))
          .isEqualTo(Color.RED);
    } finally {
      renderer.destroy();
    }
  }

  @Test
  public void separateRenderer_drawingHardwareLayer_rasterizes() {
    getActivityContext();
    FrameLayout root = new FrameLayout(activity);
    View layered = new View(activity);
    layered.setBackgroundColor(Color.RED);
    layered.setLayerType(View.LAYER_TYPE_HARDWARE, null);
    root.addView(layered);
    activity.setContentView(root);
    shadowOf(getMainLooper()).idleFor(Duration.ofMillis(100));
    layered.setBackgroundColor(Color.BLUE);
    shadowOf(getMainLooper()).idleFor(Duration.ofMillis(100));
    HardwareRenderer renderer = new HardwareRenderer();
    try {
      assertThat(
              Integer.toHexString(
                  renderToBitmap(renderer, root)
                      .getPixel(root.getWidth() / 2, root.getHeight() / 2)))
          .isEqualTo(Integer.toHexString(Color.BLUE));
    } finally {
      renderer.destroy();
    }
  }

  /** Screenshot libraries may reuse their renderer for every screenshot of a window. */
  @Test
  public void separateRenderer_reusedAfterContentChanges_showsCurrentContent() {
    View view = redContentView();
    HardwareRenderer renderer = new HardwareRenderer();
    try {
      renderToBitmap(renderer, view);
      view.setBackgroundColor(Color.BLUE);
      shadowOf(getMainLooper()).idleFor(Duration.ofMillis(100));
      assertThat(
              Integer.toHexString(
                  renderToBitmap(renderer, view)
                      .getPixel(view.getWidth() / 2, view.getHeight() / 2)))
          .isEqualTo(Integer.toHexString(Color.BLUE));
    } finally {
      renderer.destroy();
    }
  }

  private View redContentView() {
    getActivityContext();
    View view = new View(activity);
    view.setBackgroundColor(Color.RED);
    activity.setContentView(view);
    shadowOf(getMainLooper()).idleFor(Duration.ofMillis(100));
    return view;
  }

  /**
   * Draws {@code view} with {@code renderer} into a surface of its own, as screenshot libraries do:
   * the view's render node is drawn by a root node of the library's own, and the pixels are read
   * from the image's plane.
   */
  private static Bitmap renderToBitmap(HardwareRenderer renderer, View view) {
    try (ImageReader reader =
        ImageReader.newInstance(view.getWidth(), view.getHeight(), PixelFormat.RGBA_8888, 1)) {
      RenderNode node = ReflectionHelpers.callInstanceMethod(view, "updateDisplayListIfDirty");
      RenderNode root = new RenderNode("root");
      root.setPosition(0, 0, view.getWidth(), view.getHeight());
      RecordingCanvas canvas = root.beginRecording();
      canvas.translate(-node.getLeft(), -node.getTop());
      canvas.drawRenderNode(node);
      root.endRecording();
      renderer.setSurface(reader.getSurface());
      renderer.setContentRoot(root);
      renderer.createRenderRequest().syncAndDraw();
      Bitmap bitmap =
          Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
      try (Image image = reader.acquireNextImage()) {
        bitmap.copyPixelsFromBuffer(image.getPlanes()[0].getBuffer());
      }
      return bitmap;
    }
  }

  private Activity activity;

  private Context getActivityContext() {
    activity = Robolectric.setupActivity(Activity.class);
    return activity;
  }

  /**
   * Animates {@code view} forever, advances the clock by a second and counts the frames rasterized
   * into the window's surface.
   */
  private int framesRasterizedWhileAnimating(AnimatedView view) {
    FrameLayout root = new FrameLayout(activity);
    root.addView(
        (View) view,
        new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    activity.setContentView(root);
    shadowOf(getMainLooper()).idle();

    AtomicInteger framesRasterized = new AtomicInteger();
    Object viewRoot =
        ReflectionHelpers.callInstanceMethod(
            activity.getWindow().getDecorView(), "getViewRootImpl");
    Surface surface = reflector(ViewRootImplReflector.class, viewRoot).getSurface();
    ImageReader surfaceImages =
        Shadow.<ShadowNativeSurface>extract(surface).getContainerImageReader();
    if (surfaceImages == null) {
      // Without real draw traversals, before SDK 37, windows have no surface to rasterize into.
      return 0;
    }
    Bitmap frame =
        Bitmap.createBitmap(
            surfaceImages.getWidth(), surfaceImages.getHeight(), Bitmap.Config.ARGB_8888);
    int[] lastPixel = {0};
    // HWUI hands the surface a buffer for every frame, rasterized or not, so a frame counts as
    // rasterized when the animated view's pixels in the buffer changed.
    Runnable countRasterizedFrame =
        () -> {
          try (Image image = surfaceImages.acquireLatestImage()) {
            if (image == null) {
              return;
            }
            ShadowNativeImageReaderSurfaceImage.copyPixelsToBitmap(image, frame);
          }
          int pixel = frame.getPixel(frame.getWidth() / 2, frame.getHeight() / 2);
          if (pixel != lastPixel[0]) {
            framesRasterized.incrementAndGet();
            lastPixel[0] = pixel;
          }
        };
    countRasterizedFrame.run();
    framesRasterized.set(0);
    activity
        .getWindow()
        .getDecorView()
        .getViewTreeObserver()
        .addOnDrawListener(countRasterizedFrame::run);
    ValueAnimator animator = ValueAnimator.ofFloat(0, 1);
    animator.setDuration(1000);
    animator.setRepeatCount(ValueAnimator.INFINITE);
    animator.addUpdateListener(a -> view.setProgress((float) a.getAnimatedValue()));
    animator.start();

    shadowOf(getMainLooper()).idleFor(Duration.ofSeconds(1));
    animator.cancel();
    countRasterizedFrame.run();
    return framesRasterized.get();
  }

  private interface AnimatedView {
    void setProgress(float progress);
  }

  private static final class ColorView extends View implements AnimatedView {
    private float progress;

    ColorView(Context context) {
      super(context);
    }

    @Override
    public void setProgress(float progress) {
      this.progress = progress;
      invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
      canvas.drawColor(Color.rgb((int) (progress * 255), 0, 0));
    }
  }

  private static final class ShaderView extends View implements AnimatedView {
    private final RuntimeShader shader = new RuntimeShader(SHADER);
    private final Paint paint = new Paint();

    ShaderView(Context context) {
      super(context);
      paint.setShader(shader);
    }

    @Override
    public void setProgress(float progress) {
      shader.setFloatUniform("t", progress);
      invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
      canvas.drawPaint(paint);
    }
  }
}
