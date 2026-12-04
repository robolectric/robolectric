package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.O;
import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertNotNull;
import static org.robolectric.Shadows.shadowOf;

import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.widget.RemoteViews;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.R;
import org.robolectric.annotation.Config;

@RunWith(AndroidJUnit4.class)
public class ShadowAppWidgetHostTest {
  private AppWidgetHost appWidgetHost;
  private ShadowAppWidgetHost shadowAppWidgetHost;
  private Context context;

  @Before
  public void setup() {
    context = ApplicationProvider.getApplicationContext();
    appWidgetHost = new AppWidgetHost(context, 404);
    shadowAppWidgetHost = shadowOf(appWidgetHost);
  }

  @Test
  public void shouldKnowItsContext() {
    assertThat(shadowAppWidgetHost.getContext()).isSameInstanceAs(context);
  }

  @Test
  public void shouldKnowItsHostId() {
    assertThat(shadowAppWidgetHost.getHostId()).isEqualTo(404);
  }

  @Test
  public void createView_shouldReturnAppWidgetHostView() {
    AppWidgetHostView hostView = appWidgetHost.createView(context, 0, null);
    assertNotNull(hostView);
  }

  @Test
  public void createView_shouldSetViewsContext() {
    AppWidgetHostView hostView = appWidgetHost.createView(context, 0, null);
    assertThat(hostView.getContext()).isSameInstanceAs(context);
  }

  @Test
  public void createView_shouldSetViewsAppWidgetId() {
    AppWidgetHostView hostView = appWidgetHost.createView(context, 765, null);
    assertThat(hostView.getAppWidgetId()).isEqualTo(765);
  }

  @Test
  public void createView_shouldSetViewsAppWidgetInfo() {
    AppWidgetProviderInfo info = new AppWidgetProviderInfo();
    AppWidgetHostView hostView = appWidgetHost.createView(context, 0, info);
    assertThat(hostView.getAppWidgetInfo()).isSameInstanceAs(info);
  }

  @Test
  public void createView_shouldSetHostViewsHost() {
    AppWidgetHostView hostView = appWidgetHost.createView(context, 0, null);
    assertThat(shadowOf(hostView).getHost()).isSameInstanceAs(appWidgetHost);
  }

  @Test
  public void shouldKnowIfItIsListening() {
    assertThat(shadowAppWidgetHost.isListening()).isFalse();
    appWidgetHost.startListening();
    assertThat(shadowAppWidgetHost.isListening()).isTrue();
    appWidgetHost.stopListening();
    assertThat(shadowAppWidgetHost.isListening()).isFalse();
  }

  @Test
  @Config(minSdk = O)
  public void allocateAppWidgetId_autoIncrementsAndTracksDeletedIds() {
    int first = appWidgetHost.allocateAppWidgetId();
    int second = appWidgetHost.allocateAppWidgetId();

    assertThat(first).isGreaterThan(0);
    assertThat(second).isGreaterThan(first);
    assertThat(appWidgetHost.getAppWidgetIds()).asList().containsExactly(first, second).inOrder();

    appWidgetHost.deleteAppWidgetId(first);
    assertThat(appWidgetHost.getAppWidgetIds()).asList().containsExactly(second);
  }

  @Test
  public void startListening_deliversLiveAndPendingUpdatesToHostView() {
    AppWidgetManager manager = AppWidgetManager.getInstance(context);
    int widgetId = appWidgetHost.allocateAppWidgetId();
    manager.bindAppWidgetIdIfAllowed(widgetId, new ComponentName(context, "TestWidget"));
    AppWidgetHostView hostView = appWidgetHost.createView(context, widgetId, null);

    // Update while not listening is queued until startListening().
    RemoteViews queued = new RemoteViews(context.getPackageName(), R.layout.remote_views);
    queued.setTextViewText(R.id.subtitle, "Queued");
    manager.updateAppWidget(widgetId, queued);
    assertThat((TextView) hostView.findViewById(R.id.subtitle)).isNull();

    appWidgetHost.startListening();
    assertThat(((TextView) hostView.findViewById(R.id.subtitle)).getText().toString())
        .isEqualTo("Queued");

    // Live update while listening updates hostView immediately.
    RemoteViews live = new RemoteViews(context.getPackageName(), R.layout.remote_views);
    live.setTextViewText(R.id.subtitle, "Live");
    manager.updateAppWidget(widgetId, live);
    assertThat(((TextView) hostView.findViewById(R.id.subtitle)).getText().toString())
        .isEqualTo("Live");

    // Partial update while stopped is merged and delivered on startListening().
    appWidgetHost.stopListening();
    RemoteViews partial = new RemoteViews(context.getPackageName(), R.layout.remote_views);
    partial.setTextViewText(R.id.subtitle, "Merged");
    manager.partiallyUpdateAppWidget(widgetId, partial);
    assertThat(((TextView) hostView.findViewById(R.id.subtitle)).getText().toString())
        .isEqualTo("Live");

    appWidgetHost.startListening();
    assertThat(((TextView) hostView.findViewById(R.id.subtitle)).getText().toString())
        .isEqualTo("Merged");

    // Full update while stopped does not mutate hostView until startListening().
    appWidgetHost.stopListening();
    RemoteViews deferred = new RemoteViews(context.getPackageName(), R.layout.remote_views);
    deferred.setTextViewText(R.id.subtitle, "Deferred");
    manager.updateAppWidget(widgetId, deferred);
    assertThat(((TextView) hostView.findViewById(R.id.subtitle)).getText().toString())
        .isEqualTo("Merged");

    appWidgetHost.startListening();
    assertThat(((TextView) hostView.findViewById(R.id.subtitle)).getText().toString())
        .isEqualTo("Deferred");
  }

  @Test
  public void deleteHost_clearsWidgetsAndAllowsReuse() {
    AppWidgetManager manager = AppWidgetManager.getInstance(context);
    int firstId = appWidgetHost.allocateAppWidgetId();
    appWidgetHost.createView(context, firstId, null);
    appWidgetHost.startListening();

    appWidgetHost.deleteHost();
    assertThat(shadowAppWidgetHost.isListening()).isFalse();

    int secondId = appWidgetHost.allocateAppWidgetId();
    AppWidgetHostView secondView = appWidgetHost.createView(context, secondId, null);
    appWidgetHost.startListening();
    RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.remote_views);
    views.setTextViewText(R.id.subtitle, "Reused");
    manager.updateAppWidget(secondId, views);

    assertThat(((TextView) secondView.findViewById(R.id.subtitle)).getText().toString())
        .isEqualTo("Reused");
  }

  @Test
  public void notifyAppWidgetViewDataChanged_doesNotThrowAcrossSdks() {
    AppWidgetManager manager = AppWidgetManager.getInstance(context);
    int widgetId = appWidgetHost.allocateAppWidgetId();
    appWidgetHost.createView(context, widgetId, null);
    appWidgetHost.startListening();
    RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.remote_views);
    manager.updateAppWidget(widgetId, views);

    manager.notifyAppWidgetViewDataChanged(widgetId, R.id.subtitle);
  }

  @Test
  public void createView_appliesAlreadyPublishedRemoteViews() {
    AppWidgetManager manager = AppWidgetManager.getInstance(context);
    int widgetId = appWidgetHost.allocateAppWidgetId();
    RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.remote_views);
    views.setTextViewText(R.id.subtitle, "Preexisting");
    manager.updateAppWidget(widgetId, views);

    AppWidgetHostView hostView = appWidgetHost.createView(context, widgetId, null);

    assertThat(((TextView) hostView.findViewById(R.id.subtitle)).getText().toString())
        .isEqualTo("Preexisting");
  }
}
