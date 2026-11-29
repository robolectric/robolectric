package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.S;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static android.os.Looper.getMainLooper;
import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.app.PendingIntent;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.SizeF;
import android.util.SparseIntArray;
import android.view.MotionEvent;
import android.view.View;
import android.view.View.MeasureSpec;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.google.common.collect.ImmutableMap;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.R;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.ResourcesMode;

@RunWith(AndroidJUnit4.class)
public class ShadowAppWidgetHostViewTest {
  private AppWidgetHostView appWidgetHostView;
  private ShadowAppWidgetHostView shadowAppWidgetHostView;

  @Before
  public void setUp() throws Exception {
    appWidgetHostView = new AppWidgetHostView(ApplicationProvider.getApplicationContext());
    shadowAppWidgetHostView = shadowOf(appWidgetHostView);
  }

  @Test
  public void shouldKnowItsWidgetId() {
    appWidgetHostView.setAppWidget(789, null);
    assertThat(appWidgetHostView.getAppWidgetId()).isEqualTo(789);
  }

  @Test
  public void shouldKnowItsAppWidgetProviderInfo() {
    AppWidgetProviderInfo providerInfo = new AppWidgetProviderInfo();
    appWidgetHostView.setAppWidget(0, providerInfo);
    assertThat(appWidgetHostView.getAppWidgetInfo()).isSameInstanceAs(providerInfo);
  }

  @Test
  public void shouldHaveNullHost() {
    assertThat(shadowAppWidgetHostView.getHost()).isNull();
  }

  @Test
  public void shouldBeAbleToHaveHostSet() {
    AppWidgetHost host = new AppWidgetHost(ApplicationProvider.getApplicationContext(), 0);
    shadowAppWidgetHostView.setHost(host);
    assertThat(shadowAppWidgetHostView.getHost()).isSameInstanceAs(host);
  }

  @Test
  public void shouldBeAbleToAddRemoteViews() {
    RemoteViews remoteViews =
        new RemoteViews(
            ApplicationProvider.getApplicationContext().getPackageName(), R.layout.remote_views);
    remoteViews.setTextViewText(R.id.subtitle, "Hola");
    appWidgetHostView.updateAppWidget(remoteViews);
    assertThat(((TextView) appWidgetHostView.findViewById(R.id.subtitle)).getText().toString())
        .isEqualTo("Hola");
  }

  @Test
  public void updateAppWidget_sameLayout_reappliesToExistingViews() {
    String packageName = ApplicationProvider.getApplicationContext().getPackageName();
    RemoteViews first = new RemoteViews(packageName, R.layout.remote_views);
    first.setTextViewText(R.id.subtitle, "first");
    appWidgetHostView.updateAppWidget(first);
    TextView subtitle = appWidgetHostView.findViewById(R.id.subtitle);

    RemoteViews second = new RemoteViews(packageName, R.layout.remote_views);
    second.setTextViewText(R.id.subtitle, "second");
    appWidgetHostView.updateAppWidget(second);

    assertThat((TextView) appWidgetHostView.findViewById(R.id.subtitle)).isSameInstanceAs(subtitle);
    assertThat(subtitle.getText().toString()).isEqualTo("second");
  }

  @Test
  @Config(minSdk = S)
  public void updateAppWidget_responsiveRemoteViews_appliesLayoutForSize() {
    String packageName = ApplicationProvider.getApplicationContext().getPackageName();
    RemoteViews small = new RemoteViews(packageName, R.layout.remote_views_alt);
    RemoteViews large = new RemoteViews(packageName, R.layout.remote_views);
    RemoteViews responsive =
        new RemoteViews(ImmutableMap.of(new SizeF(50, 50), small, new SizeF(300, 300), large));
    appWidgetHostView.updateAppWidget(responsive);
    int size = (int) (400 * appWidgetHostView.getResources().getDisplayMetrics().density);
    appWidgetHostView.measure(
        MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY),
        MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY));
    appWidgetHostView.layout(0, 0, size, size);

    assertThat((View) appWidgetHostView.findViewById(R.id.remote_views_root)).isNotNull();
    assertThat((View) appWidgetHostView.findViewById(R.id.remote_views_alt_root)).isNull();
  }

  @Test
  public void updateAppWidget_null_showsProvidersInitialLayout() {
    Context context = ApplicationProvider.getApplicationContext();
    AppWidgetProviderInfo info = new AppWidgetProviderInfo();
    info.provider = new ComponentName(context, "org.robolectric.Widget");
    info.initialLayout = R.layout.remote_views_alt;
    info.providerInfo = new ActivityInfo();
    info.providerInfo.packageName = context.getPackageName();
    info.providerInfo.applicationInfo = context.getApplicationInfo();
    appWidgetHostView.setAppWidget(1, info);

    appWidgetHostView.updateAppWidget(null);

    assertThat((View) appWidgetHostView.findViewById(R.id.remote_views_alt_root)).isNotNull();
  }

  @Test
  public void updateAppWidget_layoutWithoutRemoteViewsSupport_showsErrorView() {
    RemoteViews remoteViews =
        new RemoteViews(
            ApplicationProvider.getApplicationContext().getPackageName(), R.layout.main);

    appWidgetHostView.updateAppWidget(remoteViews);

    assertThat((View) appWidgetHostView.findViewById(R.id.subtitle)).isNull();
    assertThat(appWidgetHostView.getChildCount()).isEqualTo(1);
  }

  @Test
  public void updateAppWidget_clickOnViewWithPendingIntent_sendsIt() {
    Context context = ApplicationProvider.getApplicationContext();
    RemoteViews remoteViews = new RemoteViews(context.getPackageName(), R.layout.remote_views);
    remoteViews.setOnClickPendingIntent(
        R.id.remote_view_3,
        PendingIntent.getActivity(
            context, 0, new Intent(context, Activity.class), PendingIntent.FLAG_IMMUTABLE));
    appWidgetHostView.updateAppWidget(remoteViews);

    appWidgetHostView.findViewById(R.id.remote_view_3).performClick();

    Intent started = shadowOf((Application) context).getNextStartedActivity();
    assertThat(started.getComponent().getClassName()).isEqualTo(Activity.class.getName());
  }

  @Test
  @Config(minSdk = VANILLA_ICE_CREAM)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void updateAppWidget_drawInstructions_rendersRemoteComposePixels() throws Exception {
    RemoteViews remoteViews =
        drawInstructionsRemoteViews(buildSolidRectDocument(200, 200, Color.RED, 0, null));

    appWidgetHostView.updateAppWidget(remoteViews);

    assertThat(appWidgetHostView.getChildCount()).isEqualTo(1);
    assertThat(appWidgetHostView.getChildAt(0).getClass().getName())
        .isEqualTo("com.android.internal.widget.remotecompose.player.RemoteComposePlayer");
    Bitmap rendered = renderView(appWidgetHostView, 200, 200);
    assertThat(rendered.getPixel(100, 100)).isEqualTo(Color.RED);
  }

  @Test
  @Config(minSdk = VANILLA_ICE_CREAM)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void updateAppWidget_drawInstructions_afterParcelRoundTrip_rendersPixels()
      throws Exception {
    RemoteViews original =
        drawInstructionsRemoteViews(buildSolidRectDocument(200, 200, Color.BLUE, 0, null));
    Parcel parcel = Parcel.obtain();
    RemoteViews unparceled;
    try {
      original.writeToParcel(parcel, 0);
      parcel.setDataPosition(0);
      unparceled = RemoteViews.CREATOR.createFromParcel(parcel);
    } finally {
      parcel.recycle();
    }

    appWidgetHostView.updateAppWidget(unparceled);

    Bitmap rendered = renderView(appWidgetHostView, 200, 200);
    assertThat(rendered.getPixel(100, 100)).isEqualTo(Color.BLUE);
  }

  @Test
  @Config(minSdk = VANILLA_ICE_CREAM)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void updateAppWidget_drawInstructions_reupdate_replacesRenderedContent() throws Exception {
    RemoteViews first =
        drawInstructionsRemoteViews(buildSolidRectDocument(200, 200, Color.RED, 0, null));
    RemoteViews second =
        drawInstructionsRemoteViews(buildSolidRectDocument(200, 200, Color.BLUE, 0, null));

    appWidgetHostView.updateAppWidget(first);
    assertThat(renderView(appWidgetHostView, 200, 200).getPixel(100, 100)).isEqualTo(Color.RED);

    appWidgetHostView.updateAppWidget(second);
    assertThat(renderView(appWidgetHostView, 200, 200).getPixel(100, 100)).isEqualTo(Color.BLUE);
  }

  @Test
  @Config(minSdk = VANILLA_ICE_CREAM)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void updateAppWidget_drawInstructions_asyncExecutor_rendersPixels() throws Exception {
    appWidgetHostView.setExecutor(Runnable::run);
    RemoteViews remoteViews =
        drawInstructionsRemoteViews(buildSolidRectDocument(200, 200, Color.GREEN, 0, null));

    appWidgetHostView.updateAppWidget(remoteViews);
    shadowOf(getMainLooper()).idle();

    Bitmap rendered = renderView(appWidgetHostView, 200, 200);
    assertThat(rendered.getPixel(100, 100)).isEqualTo(Color.GREEN);
  }

  @Test
  @Config(minSdk = VANILLA_ICE_CREAM)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void updateAppWidget_responsiveDrawInstructions_selectsLayoutForSize() throws Exception {
    RemoteViews small =
        drawInstructionsRemoteViews(buildSolidRectDocument(100, 100, Color.RED, 0, null));
    RemoteViews large =
        drawInstructionsRemoteViews(buildSolidRectDocument(400, 400, Color.BLUE, 0, null));
    RemoteViews responsive =
        new RemoteViews(ImmutableMap.of(new SizeF(50, 50), small, new SizeF(300, 300), large));

    appWidgetHostView.updateAppWidget(responsive);
    int sizePx = (int) (400 * appWidgetHostView.getResources().getDisplayMetrics().density);
    Bitmap rendered = renderView(appWidgetHostView, sizePx, sizePx);

    assertThat(rendered.getPixel(sizePx / 2, sizePx / 2)).isEqualTo(Color.BLUE);
  }

  @Test
  @Config(minSdk = VANILLA_ICE_CREAM)
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void updateAppWidget_drawInstructions_clickInActivity_deliversBroadcastAndMetadata()
      throws Exception {
    String action = "org.robolectric.ACTION_REMOTE_COMPOSE_CLICK";
    int clickId = 1042;
    AtomicReference<Intent> receivedIntent = new AtomicReference<>();
    Application application = ApplicationProvider.getApplicationContext();
    application.registerReceiver(
        new BroadcastReceiver() {
          @Override
          public void onReceive(Context context, Intent intent) {
            receivedIntent.set(intent);
          }
        },
        new IntentFilter(action),
        Context.RECEIVER_NOT_EXPORTED);

    try (ActivityController<Activity> controller =
        Robolectric.buildActivity(Activity.class).setup()) {
      Activity activity = controller.get();
      AppWidgetHost host = new AppWidgetHost(activity, 101);
      int widgetId = host.allocateAppWidgetId();
      AppWidgetHostView hostView = host.createView(activity, widgetId, null);
      host.startListening();
      activity.setContentView(hostView, new FrameLayout.LayoutParams(200, 200));
      shadowOf(getMainLooper()).idle();

      RemoteViews remoteViews =
          drawInstructionsRemoteViews(
              buildSolidRectDocument(200, 200, Color.RED, clickId, "item-42"));
      PendingIntent pendingIntent =
          PendingIntent.getBroadcast(
              application,
              clickId,
              new Intent(action).setPackage(application.getPackageName()),
              PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
      remoteViews.setOnClickPendingIntent(clickId, pendingIntent);

      AppWidgetManager.getInstance(application).updateAppWidget(widgetId, remoteViews);
      shadowOf(getMainLooper()).idle();
      // Draw once so RemoteComposeView populates its click areas from the document.
      renderView(hostView, 200, 200);

      long now = SystemClock.uptimeMillis();
      MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 100f, 100f, 0);
      MotionEvent up = MotionEvent.obtain(now, now + 10, MotionEvent.ACTION_UP, 100f, 100f, 0);
      try {
        hostView.dispatchTouchEvent(down);
        hostView.dispatchTouchEvent(up);
      } finally {
        down.recycle();
        up.recycle();
      }
      shadowOf(getMainLooper()).idle();

      assertThat(receivedIntent.get()).isNotNull();
      assertThat(receivedIntent.get().getAction()).isEqualTo(action);
      if (RuntimeEnvironment.getApiLevel() >= BAKLAVA) {
        assertThat(receivedIntent.get().getStringExtra("remotecompose_metadata"))
            .isEqualTo("item-42");
      }
    }
  }

  @Test
  @Config(minSdk = BAKLAVA)
  @ResourcesMode(ResourcesMode.Mode.NATIVE)
  public void setColorResources_inNativeResourcesMode_appliesDynamicColors() {
    Context context = ApplicationProvider.getApplicationContext();
    SparseIntArray colorMapping = new SparseIntArray();
    colorMapping.put(android.R.color.system_accent1_500, Color.MAGENTA);
    RemoteViews.ColorResources colorResources =
        RemoteViews.ColorResources.create(context, colorMapping);

    assertThat(colorResources).isNotNull();
    appWidgetHostView.setColorResources(colorResources);
    RemoteViews remoteViews = new RemoteViews(context.getPackageName(), R.layout.remote_views);
    appWidgetHostView.updateAppWidget(remoteViews);

    assertThat(appWidgetHostView.getChildCount()).isEqualTo(1);
    assertThat(
            appWidgetHostView
                .getChildAt(0)
                .getContext()
                .getResources()
                .getColor(android.R.color.system_accent1_500, /* theme= */ null))
        .isEqualTo(Color.MAGENTA);
  }

  private static RemoteViews drawInstructionsRemoteViews(byte[] doc) {
    return new RemoteViews(
        new RemoteViews.DrawInstructions.Builder(Collections.singletonList(doc)).build());
  }

  private static Bitmap renderView(View view, int width, int height) {
    view.measure(
        MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
        MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    view.layout(0, 0, width, height);
    Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(bitmap);
    view.draw(canvas);
    return bitmap;
  }

  /**
   * Builds a minimal RemoteCompose V0.1.0 binary document (supported across SDK 35–37) that fills a
   * solid rectangle and optionally registers a click area covering the document.
   */
  private static byte[] buildSolidRectDocument(
      int width, int height, int color, int clickId, String metadata) throws IOException {
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    DataOutputStream out = new DataOutputStream(baos);
    // Header (op = 0): major=0, minor=1, patch=0, width, height, capabilities=0
    out.writeByte(0);
    out.writeInt(0);
    out.writeInt(1);
    out.writeInt(0);
    out.writeInt(width);
    out.writeInt(height);
    out.writeLong(0L);
    // PaintData (op = 40): PaintBundle with [COLOR(4), argb]
    out.writeByte(40);
    out.writeInt(2);
    out.writeInt(4);
    out.writeInt(color);
    // DrawRect (op = 42): left, top, right, bottom
    out.writeByte(42);
    out.writeFloat(0f);
    out.writeFloat(0f);
    out.writeFloat(width);
    out.writeFloat(height);
    if (clickId != 0) {
      int metadataTextId = 0;
      if (metadata != null) {
        metadataTextId = 1;
        byte[] utf8 = metadata.getBytes(StandardCharsets.UTF_8);
        // TextData (op = 102): id, length, utf8 bytes
        out.writeByte(102);
        out.writeInt(metadataTextId);
        out.writeInt(utf8.length);
        out.write(utf8);
      }
      // ClickArea (op = 64): id, contentDescriptionId, left, top, right, bottom, metadataId
      out.writeByte(64);
      out.writeInt(clickId);
      out.writeInt(0);
      out.writeFloat(0f);
      out.writeFloat(0f);
      out.writeFloat(width);
      out.writeFloat(height);
      out.writeInt(metadataTextId);
    }
    out.flush();
    return baos.toByteArray();
  }
}
