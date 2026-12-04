package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.O;
import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.os.Build.VERSION;
import android.util.SparseArray;
import android.widget.RemoteViews;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import javax.annotation.Nullable;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.reflector.ForType;

@Implements(AppWidgetHost.class)
public class ShadowAppWidgetHost {
  @RealObject private AppWidgetHost realAppWidgetHost;

  private Context context;
  private int hostId;
  private int appWidgetIdToAllocate;
  private boolean customAppWidgetIdSet = false;
  private boolean listening = false;
  private final SparseArray<AppWidgetHostView> views = new SparseArray<>();
  private final Set<Integer> allocatedIds = new LinkedHashSet<>();
  private final Set<Integer> pendingUpdates = new HashSet<>();

  @Implementation
  protected void __constructor__(Context context, int hostId) {
    this.context = context;
    this.hostId = hostId;
    ShadowAppWidgetManager.registerHost(this);
  }

  public Context getContext() {
    return context;
  }

  public int getHostId() {
    return hostId;
  }

  public void setAppWidgetIdToAllocate(int idToAllocate) {
    appWidgetIdToAllocate = idToAllocate;
    customAppWidgetIdSet = true;
  }

  /** Returns true if this host is listening for updates. */
  public boolean isListening() {
    return listening;
  }

  @Implementation
  protected int allocateAppWidgetId() {
    int id =
        customAppWidgetIdSet
            ? appWidgetIdToAllocate
            : ShadowAppWidgetManager.allocateNextWidgetId();
    allocatedIds.add(id);
    return id;
  }

  @Implementation(minSdk = O)
  protected int[] getAppWidgetIds() {
    int[] result = new int[allocatedIds.size()];
    int i = 0;
    for (int id : allocatedIds) {
      result[i++] = id;
    }
    return result;
  }

  @Implementation
  protected void deleteAppWidgetId(int appWidgetId) {
    views.remove(appWidgetId);
    allocatedIds.remove(appWidgetId);
    pendingUpdates.remove(appWidgetId);
    ShadowAppWidgetManager.deleteAppWidgetId(appWidgetId);
  }

  @Implementation
  protected void deleteHost() {
    for (int id : allocatedIds) {
      ShadowAppWidgetManager.deleteAppWidgetId(id);
    }
    views.clear();
    allocatedIds.clear();
    pendingUpdates.clear();
    listening = false;
  }

  @Implementation
  protected AppWidgetHostView createView(
      Context context, int appWidgetId, AppWidgetProviderInfo appWidget) {
    AppWidgetHostView hostView =
        reflector(AppWidgetHostReflector.class, realAppWidgetHost)
            .onCreateView(context, appWidgetId, appWidget);
    hostView.setAppWidget(appWidgetId, appWidget);
    ShadowAppWidgetHostView shadowAppWidgetHostView = Shadow.extract(hostView);
    shadowAppWidgetHostView.setHost(realAppWidgetHost);
    views.put(appWidgetId, hostView);
    RemoteViews existing = ShadowAppWidgetManager.getLastRemoteViewsForHost(appWidgetId);
    if (existing != null) {
      hostView.updateAppWidget(existing);
    } else if (appWidget != null && appWidget.initialLayout != 0) {
      hostView.updateAppWidget(null);
    }
    return hostView;
  }

  @Implementation
  protected void startListening() {
    listening = true;
    Set<Integer> toDeliver = new HashSet<>(pendingUpdates);
    pendingUpdates.clear();
    for (int appWidgetId : toDeliver) {
      AppWidgetHostView hostView = views.get(appWidgetId);
      if (hostView != null) {
        hostView.updateAppWidget(ShadowAppWidgetManager.getLastRemoteViewsForHost(appWidgetId));
      }
    }
  }

  @Implementation
  protected void stopListening() {
    listening = false;
  }

  boolean hasView(int appWidgetId) {
    return views.get(appWidgetId) != null;
  }

  @Nullable
  AppWidgetHostView onUpdateAppWidget(int appWidgetId, @Nullable RemoteViews remoteViews) {
    AppWidgetHostView hostView = views.get(appWidgetId);
    if (hostView == null) {
      return null;
    }
    if (!listening) {
      pendingUpdates.add(appWidgetId);
      return null;
    }
    hostView.updateAppWidget(remoteViews);
    return hostView;
  }

  boolean onPartiallyUpdateAppWidget(int appWidgetId, RemoteViews remoteViews) {
    AppWidgetHostView hostView = views.get(appWidgetId);
    if (hostView == null) {
      return false;
    }
    if (!listening) {
      pendingUpdates.add(appWidgetId);
      return true;
    }
    if (hostView.getChildCount() > 0) {
      remoteViews.reapply(hostView.getContext(), hostView.getChildAt(0));
    }
    return true;
  }

  void onViewDataChanged(int appWidgetId, int viewId) {
    AppWidgetHostView hostView = views.get(appWidgetId);
    if (hostView == null || !listening) {
      return;
    }
    if (VERSION.SDK_INT >= UPSIDE_DOWN_CAKE) {
      hostView.onViewDataChanged(viewId);
    } else {
      reflector(AppWidgetHostViewReflector.class, hostView).viewDataChanged(viewId);
    }
  }

  @ForType(AppWidgetHost.class)
  interface AppWidgetHostReflector {
    AppWidgetHostView onCreateView(
        Context context, int appWidgetId, AppWidgetProviderInfo appWidget);
  }

  @ForType(AppWidgetHostView.class)
  interface AppWidgetHostViewReflector {
    void viewDataChanged(int viewId);
  }
}
