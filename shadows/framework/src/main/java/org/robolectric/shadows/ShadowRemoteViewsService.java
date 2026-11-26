package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.BAKLAVA;
import static android.os.Build.VERSION_CODES.P;

import android.annotation.RequiresApi;
import android.app.ActivityThread;
import android.app.AppComponentFactory;
import android.app.LoadedApk;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.widget.RemoteViewsService;
import android.widget.RemoteViewsService.RemoteViewsFactory;
import com.google.common.base.Throwables;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import javax.annotation.concurrent.GuardedBy;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Resetter;
import org.robolectric.util.ReflectionHelpers;

/**
 * Serves a widget collection's {@link RemoteViewsFactory} in-process. A device binds to the {@link
 * RemoteViewsService}, which keeps one factory per intent, created with {@code onCreate()} once;
 * here the factory is created the same way and kept per intent until the end of the test, for
 * {@link ShadowRemoteViewsAdapter} and {@link ShadowSetRemoteCollectionItemListAdapterAction}.
 */
@Implements(value = RemoteViewsService.class, isInAndroidSdk = false)
public class ShadowRemoteViewsService extends ShadowService {

  private static final String TAG = "ShadowRemoteViewsService";

  private static final Object lock = new Object();

  @GuardedBy("lock")
  private static final Map<Intent.FilterComparison, RemoteViewsFactory> factories = new HashMap<>();

  @Resetter
  public static void reset() {
    synchronized (lock) {
      factories.clear();
    }
  }

  /** Whether the service behind {@code intent} has already created its factory. */
  static boolean hasFactory(Intent intent) {
    synchronized (lock) {
      return factories.containsKey(new Intent.FilterComparison(intent));
    }
  }

  /**
   * The factory the {@code RemoteViewsService} behind {@code intent} serves, created with {@code
   * onCreate()} the first time; null if the service cannot be created.
   */
  @Nullable
  @SuppressWarnings("unchecked")
  static RemoteViewsFactory factoryFor(Intent intent) {
    Intent.FilterComparison key = new Intent.FilterComparison(intent);
    synchronized (lock) {
      RemoteViewsFactory existing = factories.get(key);
      if (existing != null) {
        return existing;
      }
    }
    Class<?> clazz = serviceClass(intent);
    if (clazz == null) {
      return null;
    }
    RemoteViewsFactory factory;
    try {
      RemoteViewsService service =
          buildService((Class<? extends RemoteViewsService>) clazz, intent).create().get();
      factory = service.onGetViewFactory(intent);
      factory.onCreate();
    } catch (RuntimeException e) {
      Log.e(TAG, "Could not instantiate RemoteViewsService for class " + clazz, e);
      return null;
    }
    synchronized (lock) {
      factories.put(key, factory);
    }
    return factory;
  }

  /**
   * The items of the collection the {@code RemoteViewsService} behind {@code intent} serves,
   * collected with its factory's {@code getRemoteCollectionItems}, as the service does for a
   * converted collection (SDK 35+); null if the service cannot be created.
   */
  @Nullable
  static Object collectItems(Intent intent) {
    RemoteViewsFactory factory = factoryFor(intent);
    if (factory == null) {
      return null;
    }
    if (RuntimeEnvironment.getApiLevel() > BAKLAVA) {
      // From SDK 37 the service reloads the factory before collecting, not the factory itself.
      factory.onDataSetChanged();
    }
    // A default method, which takes the size cap and, from SDK 36, the bitmap memory cap; nothing
    // here limits either. Found by its parameters rather than the SDK, as they keep changing.
    Method getRemoteCollectionItems = getRemoteCollectionItemsMethod();
    Object[] caps = new Object[getRemoteCollectionItems.getParameterCount()];
    Arrays.fill(caps, Integer.MAX_VALUE);
    try {
      return getRemoteCollectionItems.invoke(factory, caps);
    } catch (InvocationTargetException e) {
      Throwables.throwIfUnchecked(e.getCause());
      throw new IllegalStateException(e.getCause());
    } catch (IllegalAccessException e) {
      throw new LinkageError("RemoteViewsFactory.getRemoteCollectionItems", e);
    }
  }

  private static Method getRemoteCollectionItemsMethod() {
    for (Class<?>[] parameters :
        new Class<?>[][] {new Class<?>[] {int.class, int.class}, new Class<?>[] {int.class}}) {
      try {
        return RemoteViewsFactory.class.getMethod("getRemoteCollectionItems", parameters);
      } catch (NoSuchMethodException e) {
        // Try the next signature.
      }
    }
    throw new LinkageError("RemoteViewsFactory.getRemoteCollectionItems has no known signature");
  }

  @Nullable
  private static Class<?> serviceClass(Intent intent) {
    try {
      return Class.forName(intent.getComponent().getClassName());
    } catch (ClassNotFoundException e) {
      Log.e(TAG, "Invalid class name provided for the intent.", e);
      return null;
    }
  }

  private static <T extends Service> ServiceController<T> buildService(
      Class<T> serviceClass, Intent intent) {
    return ServiceController.of(instantiateService(serviceClass, intent), intent);
  }

  @SuppressWarnings({"NewApi", "unchecked"})
  private static <T extends Service> T instantiateService(Class<T> serviceClass, Intent intent) {
    if (RuntimeEnvironment.getApiLevel() >= P) {
      final LoadedApk loadedApk = getLoadedApk();
      AppComponentFactory factory = getAppComponentFactory(loadedApk);
      if (factory != null) {
        try {
          Service instance =
              factory.instantiateService(
                  loadedApk.getClassLoader(), serviceClass.getName(), intent);
          if (instance != null && serviceClass.isAssignableFrom(instance.getClass())) {
            return (T) instance;
          }
        } catch (ReflectiveOperationException e) {
          Log.e(TAG, "Failed to instantiate Service using AppComponentFactory", e);
        }
      }
    }
    return ReflectionHelpers.callConstructor(serviceClass);
  }

  @Nullable
  @RequiresApi(api = P)
  private static AppComponentFactory getAppComponentFactory(final LoadedApk loadedApk) {
    if (RuntimeEnvironment.getApiLevel() < P) {
      return null;
    }
    if (loadedApk == null || loadedApk.getApplicationInfo().appComponentFactory == null) {
      return null;
    }
    return loadedApk.getAppFactory();
  }

  private static LoadedApk getLoadedApk() {
    final ActivityThread activityThread = (ActivityThread) RuntimeEnvironment.getActivityThread();
    return activityThread.getPackageInfo(
        activityThread.getApplication().getApplicationInfo(), null, Context.CONTEXT_INCLUDE_CODE);
  }
}
