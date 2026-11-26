package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.CINNAMON_BUN;
import static android.os.Build.VERSION_CODES.O_MR1;
import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.S;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.content.Context;
import android.content.Intent;
import android.database.DataSetObservable;
import android.database.DataSetObserver;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService.RemoteViewsFactory;
import java.lang.ref.WeakReference;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;

/** Shadow class for {@code android.widget.RemoteViewsAdapter}. */
@Implements(
    className = "android.widget.RemoteViewsAdapter",
    isInAndroidSdk = false,
    maxSdk = CINNAMON_BUN)
// The framework code for RemoteViewsAdapter does not work well in a Robolectric environment.
// It uses multiple Handler threads and tries to bind to a service, none of which work well in
// Robolectric.
public class ShadowRemoteViewsAdapter extends ShadowBaseAdapter {

  /** {@code RemoteViews.FLAG_WIDGET_IS_COLLECTION_CHILD}, hidden. */
  private static final int FLAG_WIDGET_IS_COLLECTION_CHILD = 2;

  @RealObject private /* RemoteViewsAdapter */ Object realRemoteViewsAdapter;

  private BaseAdapter adapter;
  @Nullable private RemoteViewsFactory factory;
  private boolean hasAttemptedToInitAdapter = false;

  /**
   * Connects to the collection's {@code RemoteViewsService} in-process instead of binding to it:
   * the service's factory loads (see {@link ShadowRemoteViewsService}), then the collection view
   * hears that the adapter is connected on the main thread, as after a bind on a device, and sets
   * it as its adapter.
   */
  @Implementation(maxSdk = O_MR1, methodName = "requestBindService")
  protected boolean requestBindServiceBeforeP() {
    connect();
    return true;
  }

  /** As {@link #requestBindServiceBeforeP()}. */
  @Implementation(minSdk = P)
  protected void requestBindService() {
    connect();
  }

  private void connect() {
    if (getAdapter() == null) {
      return;
    }
    Object callback = ReflectionHelpers.getField(realRemoteViewsAdapter, "mCallback");
    if (callback instanceof WeakReference) {
      callback = ((WeakReference<?>) callback).get();
    }
    if (callback == null) {
      return;
    }
    Object connectionCallback = callback;
    new Handler(Looper.getMainLooper())
        .post(() ->
            ReflectionHelpers.callInstanceMethod(connectionCallback, "onRemoteAdapterConnected"));
  }

  @Implementation
  protected boolean isDataReady() {
    BaseAdapter adapter = getAdapter();
    if (adapter != null) {
      return true;
    } else {
      return reflector(RemoteViewsAdapterReflector.class, realRemoteViewsAdapter).isDataReady();
    }
  }

  @Implementation
  protected int getCount() {
    BaseAdapter adapter = getAdapter();
    if (adapter != null) {
      return adapter.getCount();
    } else {
      return reflector(RemoteViewsAdapterReflector.class, realRemoteViewsAdapter).getCount();
    }
  }

  @Implementation
  protected Object getItem(int position) {
    BaseAdapter adapter = getAdapter();
    if (adapter != null) {
      return adapter.getItem(position);
    } else {
      return reflector(RemoteViewsAdapterReflector.class, realRemoteViewsAdapter).getItem(position);
    }
  }

  @Implementation
  protected long getItemId(int position) {
    BaseAdapter adapter = getAdapter();
    if (adapter != null) {
      return adapter.getItemId(position);
    } else {
      return reflector(RemoteViewsAdapterReflector.class, realRemoteViewsAdapter)
          .getItemId(position);
    }
  }

  @Implementation
  protected boolean hasStableIds() {
    BaseAdapter adapter = getAdapter();
    if (adapter != null) {
      return adapter.hasStableIds();
    } else {
      return reflector(RemoteViewsAdapterReflector.class, realRemoteViewsAdapter).hasStableIds();
    }
  }

  @Implementation
  protected int getItemViewType(int position) {
    BaseAdapter adapter = getAdapter();
    if (adapter != null) {
      return adapter.getItemViewType(position);
    } else {
      return reflector(RemoteViewsAdapterReflector.class, realRemoteViewsAdapter)
          .getItemViewType(position);
    }
  }

  @Implementation
  protected View getView(int position, View convertView, ViewGroup parent) {
    BaseAdapter adapter = getAdapter();
    if (adapter != null) {
      return adapter.getView(position, convertView, parent);
    } else {
      return reflector(RemoteViewsAdapterReflector.class, realRemoteViewsAdapter)
          .getView(position, convertView, parent);
    }
  }

  @Implementation
  protected int getViewTypeCount() {
    BaseAdapter adapter = getAdapter();
    if (adapter != null) {
      return adapter.getViewTypeCount();
    } else {
      return reflector(RemoteViewsAdapterReflector.class, realRemoteViewsAdapter)
          .getViewTypeCount();
    }
  }

  @Implementation
  protected boolean isEmpty() {
    BaseAdapter adapter = getAdapter();
    if (adapter != null) {
      return adapter.isEmpty();
    } else {
      return reflector(RemoteViewsAdapterReflector.class, realRemoteViewsAdapter).isEmpty();
    }
  }

  /**
   * Calls the factory's {@code onDataSetChanged()} and then tells the adapter's observers, such as
   * the collection view, as the framework does once the factory has reloaded.
   */
  @Implementation
  protected void notifyDataSetChanged() {
    BaseAdapter adapter = getAdapter();
    if (adapter != null) {
      factory.onDataSetChanged();
      reflector(BaseAdapterReflector.class, realRemoteViewsAdapter)
          .getDataSetObservable()
          .notifyChanged();
    } else {
      reflector(RemoteViewsAdapterReflector.class, realRemoteViewsAdapter).notifyDataSetChanged();
    }
  }

  @Nullable
  private BaseAdapter getAdapter() {
    if (adapter == null) {
      if (hasAttemptedToInitAdapter) {
        return null;
      } else {
        Intent intent =
            reflector(RemoteViewsAdapterReflector.class, realRemoteViewsAdapter)
                .getRemoteViewsServiceIntent();
        // The framework's adapter loads a factory the service has just created, and not one it
        // already had for the intent.
        boolean newFactory = !ShadowRemoteViewsService.hasFactory(intent);
        factory = ShadowRemoteViewsService.factoryFor(intent);
        if (factory != null) {
          if (newFactory) {
            factory.onDataSetChanged();
          }
          adapter = convertToAdapter(factory);
        }
        hasAttemptedToInitAdapter = true;
      }
    }
    return adapter;
  }

  private BaseAdapter convertToAdapter(RemoteViewsFactory remoteViewsFactory) {
    return new BaseAdapter() {
      @Override
      public void registerDataSetObserver(DataSetObserver observer) {}

      @Override
      public void unregisterDataSetObserver(DataSetObserver observer) {}

      @Override
      public int getCount() {
        return remoteViewsFactory.getCount();
      }

      @Override
      public Object getItem(int position) {
        return remoteViewsFactory.getViewAt(position);
      }

      @Override
      public long getItemId(int position) {
        return remoteViewsFactory.getItemId(position);
      }

      @Override
      public boolean hasStableIds() {
        return remoteViewsFactory.hasStableIds();
      }

      @Override
      public View getView(int position, View convertView, ViewGroup parent) {
        RemoteViews remoteViews = remoteViewsFactory.getViewAt(position);
        markAsCollectionChild(remoteViews);
        RowFrame frame =
            convertView instanceof RowFrame
                ? (RowFrame) convertView
                : new RowFrame(parent.getContext());
        frame.apply(remoteViews, interactionHandler());
        return frame;
      }

      @Override
      public int getViewTypeCount() {
        return remoteViewsFactory.getViewTypeCount();
      }

      @Override
      public boolean isEmpty() {
        return remoteViewsFactory.getCount() == 0;
      }
    };
  }

  /**
   * Flags a row as a widget collection's, as {@code RemoteViewsService} does before handing it to
   * the adapter: a fill-in intent ({@link RemoteViews#setOnClickFillInIntent}) on it only combines
   * with the collection's {@link RemoteViews#setPendingIntentTemplate} when it is.
   */
  private static void markAsCollectionChild(RemoteViews remoteViews) {
    if (RuntimeEnvironment.getApiLevel() >= Q) {
      ReflectionHelpers.callInstanceMethod(
          remoteViews, "addFlags", ClassParameter.from(int.class, FLAG_WIDGET_IS_COLLECTION_CHILD));
    } else {
      ReflectionHelpers.callInstanceMethod(
          remoteViews, "setIsWidgetCollectionChild", ClassParameter.from(boolean.class, true));
    }
  }

  /**
   * The interaction handler the collection view was given by the widget's {@code RemoteViews}, with
   * which the framework applies each row; null when there is none.
   */
  @Nullable
  private Object interactionHandler() {
    String field =
        RuntimeEnvironment.getApiLevel() >= S
            ? "mRemoteViewsInteractionHandler"
            : "mRemoteViewsOnClickHandler";
    return ReflectionHelpers.getField(realRemoteViewsAdapter, field);
  }

  /**
   * A row, wrapped in a frame as the framework's adapter wraps each one: a click on the collection
   * looks for the row's fill-in intent inside the item view it is given. A recycled frame reapplies
   * a row of the same layout over the views it already has.
   */
  private static final class RowFrame extends FrameLayout {
    private int layoutId;

    RowFrame(Context context) {
      super(context);
    }

    void apply(RemoteViews remoteViews, @Nullable Object handler) {
      Class<?> handlerType =
          RuntimeEnvironment.getApiLevel() >= S
              ? classForName("android.widget.RemoteViews$InteractionHandler")
              : classForName("android.widget.RemoteViews$OnClickHandler");
      View row = getChildCount() == 1 ? getChildAt(0) : null;
      if (row != null && layoutId == remoteViews.getLayoutId()) {
        ReflectionHelpers.callInstanceMethod(
            remoteViews,
            "reapply",
            ClassParameter.from(Context.class, getContext()),
            ClassParameter.from(View.class, row),
            ClassParameter.from(handlerType, handler));
        return;
      }
      removeAllViews();
      row =
          ReflectionHelpers.callInstanceMethod(
              remoteViews,
              "apply",
              ClassParameter.from(Context.class, getContext()),
              ClassParameter.from(ViewGroup.class, this),
              ClassParameter.from(handlerType, handler));
      layoutId = remoteViews.getLayoutId();
      addView(row);
    }

    private static Class<?> classForName(String name) {
      try {
        return Class.forName(name, false, RemoteViews.class.getClassLoader());
      } catch (ClassNotFoundException e) {
        throw new LinkageError(name, e);
      }
    }
  }

  @ForType(BaseAdapter.class)
  interface BaseAdapterReflector {
    @Accessor("mDataSetObservable")
    DataSetObservable getDataSetObservable();
  }

  @ForType(className = "android.widget.RemoteViewsAdapter")
  interface RemoteViewsAdapterReflector {
    @Direct
    boolean isDataReady();

    @Direct
    int getCount();

    @Direct
    Object getItem(int position);

    @Direct
    long getItemId(int position);

    @Direct
    boolean hasStableIds();

    @Direct
    int getItemViewType(int position);

    @Direct
    View getView(int position, View convertView, ViewGroup parent);

    @Direct
    int getViewTypeCount();

    @Direct
    boolean isEmpty();

    @Direct
    void notifyDataSetChanged();

    Intent getRemoteViewsServiceIntent();
  }
}
