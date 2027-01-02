package org.robolectric.shadows;

import static android.content.ContentResolver.SCHEME_ANDROID_RESOURCE;
import static android.content.ContentResolver.SCHEME_CONTENT;
import static android.content.ContentResolver.SCHEME_FILE;
import static android.os.Build.VERSION_CODES.O;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Build.VERSION_CODES.R;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.accounts.Account;
import android.annotation.SuppressLint;
import android.content.ContentProvider;
import android.content.ContentProviderClient;
import android.content.ContentProviderOperation;
import android.content.ContentProviderResult;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.IContentProvider;
import android.content.Intent;
import android.content.OperationApplicationException;
import android.content.PeriodicSync;
import android.content.SyncAdapterType;
import android.content.SyncInfo;
import android.content.UriPermission;
import android.content.pm.ProviderInfo;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.RemoteException;
import com.google.common.base.Splitter;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import javax.annotation.Nonnull;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.annotation.Resetter;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowContextImpl.RobolectricContentResolver;
import org.robolectric.util.NamedStream;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;

@Implements(ContentResolver.class)
@SuppressLint("NewApi")
public class ShadowContentResolver {
  private int nextDatabaseIdForInserts;

  @RealObject ContentResolver realContentResolver;

  private static final List<Statement> statements = new CopyOnWriteArrayList<>();
  private static final List<InsertStatement> insertStatements = new CopyOnWriteArrayList<>();
  private static final List<UpdateStatement> updateStatements = new CopyOnWriteArrayList<>();
  private static final List<DeleteStatement> deleteStatements = new CopyOnWriteArrayList<>();
  private static final List<NotifiedUri> notifiedUris = new ArrayList<>();
  private static final Map<Uri, Supplier<InputStream>> inputStreamMap = new HashMap<>();
  private static final Map<Uri, Supplier<OutputStream>> outputStreamMap = new HashMap<>();
  private static final Map<String, List<ContentProviderOperation>> contentProviderOperations =
      new HashMap<>();
  private static final List<UriPermission> uriPermissions = new ArrayList<>();

  private static final CopyOnWriteArrayList<ContentObserverEntry> contentObservers =
      new CopyOnWriteArrayList<>();

  private static final Map<String, Map<Account, Status>> syncableAccounts = new HashMap<>();
  private static final Map<String, ContentProvider> providers =
      Collections.synchronizedMap(new HashMap<>());
  private static boolean masterSyncAutomatically;

  private static SyncAdapterType[] syncAdapterTypes;

  @Resetter
  public static void reset() {
    statements.clear();
    insertStatements.clear();
    updateStatements.clear();
    deleteStatements.clear();
    notifiedUris.clear();
    inputStreamMap.clear();
    outputStreamMap.clear();
    contentProviderOperations.clear();
    uriPermissions.clear();
    contentObservers.clear();
    syncableAccounts.clear();
    providers.clear();
    masterSyncAutomatically = false;
  }

  private static class ContentObserverEntry {
    public final Uri uri;
    public final boolean notifyForDescendants;
    public final ContentObserver observer;

    private ContentObserverEntry(Uri uri, boolean notifyForDescendants, ContentObserver observer) {
      this.uri = uri;
      this.notifyForDescendants = notifyForDescendants;
      this.observer = observer;

      if (uri == null || observer == null) {
        throw new NullPointerException();
      }
    }

    /**
     * Whether this observer is registered for {@code test}: on that URI, or above it with {@code
     * notifyForDescendants}. {@link ShadowContentResolver#getContentObservers(Uri)} uses this.
     */
    public boolean matches(Uri test) {
      if (!sameAuthority(test)) {
        return false;
      }
      List<String> observed = uri.getPathSegments();
      List<String> testPath = test.getPathSegments();
      return observed.equals(testPath) || (notifyForDescendants && startsWith(testPath, observed));
    }

    /**
     * Whether a change to {@code changed} reaches this observer, as in the content service's
     * observer tree: a change to a URI reaches observers on it and on every URI below it, and
     * observers above it only if they asked for descendants. Paths are compared by segment, so an
     * observer on /event does not hear about /events.
     */
    boolean isNotifiedOf(Uri changed) {
      if (!sameAuthority(changed)) {
        return false;
      }
      List<String> observed = uri.getPathSegments();
      List<String> changedPath = changed.getPathSegments();
      return startsWith(observed, changedPath)
          || (notifyForDescendants && startsWith(changedPath, observed));
    }

    private boolean sameAuthority(Uri test) {
      return Objects.equals(uri.getScheme(), test.getScheme())
          && Objects.equals(uri.getAuthority(), test.getAuthority());
    }

    private static boolean startsWith(List<String> path, List<String> prefix) {
      return path.size() >= prefix.size() && path.subList(0, prefix.size()).equals(prefix);
    }
  }

  public static class NotifiedUri {
    public final Uri uri;
    public final boolean syncToNetwork;
    public final ContentObserver observer;
    public final int flags;

    public NotifiedUri(Uri uri, ContentObserver observer, int flags) {
      this.uri = uri;
      this.syncToNetwork = flags == ContentResolver.NOTIFY_SYNC_TO_NETWORK;
      this.observer = observer;
      this.flags = flags;
    }
  }

  public static class Status {
    public int syncRequests;
    public int state = -1;
    public boolean syncAutomatically;
    public Bundle syncExtras;
    public List<PeriodicSync> syncs = new ArrayList<>();
  }

  public void registerInputStream(Uri uri, InputStream inputStream) {
    inputStreamMap.put(uri, () -> inputStream);
  }

  public void registerInputStreamSupplier(Uri uri, Supplier<InputStream> supplier) {
    inputStreamMap.put(uri, supplier);
  }

  public void registerOutputStream(Uri uri, OutputStream outputStream) {
    outputStreamMap.put(uri, () -> outputStream);
  }

  public void registerOutputStreamSupplier(Uri uri, Supplier<OutputStream> supplier) {
    outputStreamMap.put(uri, supplier);
  }

  @Implementation
  protected InputStream openInputStream(final Uri uri) throws FileNotFoundException {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver).openInputStream(uri);
    }
    Supplier<InputStream> supplier = inputStreamMap.get(uri);
    if (supplier != null) {
      InputStream inputStream = supplier.get();
      if (inputStream != null) {
        return inputStream;
      }
    }
    String scheme = uri.getScheme();
    if (SCHEME_ANDROID_RESOURCE.equals(scheme)
        || SCHEME_FILE.equals(scheme)
        || (SCHEME_CONTENT.equals(scheme) && getProvider(uri, getContext()) != null)) {
      return reflector(ContentResolverReflector.class, realContentResolver).openInputStream(uri);
    }
    return new UnregisteredInputStream(uri);
  }

  @Implementation
  protected OutputStream openOutputStream(final Uri uri) throws FileNotFoundException {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver).openOutputStream(uri);
    }

    boolean swallowException =
        Boolean.parseBoolean(
            System.getProperty("robolectric.useLegacyContentProviderOpenOutputStream", "false"));
    try {
      return openOutputStream(uri, "w");
    } catch (SecurityException | FileNotFoundException e) {
      if (swallowException) {
        // This is legacy behavior is only supported because existing users require it.
        return new OutputStream() {
          @Override
          public void write(int arg0) throws IOException {}

          @Override
          public String toString() {
            return "outputstream for " + uri;
          }
        };
      } else {
        throw e;
      }
    }
  }

  @Implementation
  protected OutputStream openOutputStream(Uri uri, String mode) throws FileNotFoundException {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver)
          .openOutputStream(uri, mode);
    }
    Supplier<OutputStream> supplier = outputStreamMap.get(uri);
    if (supplier != null) {
      OutputStream outputStream = supplier.get();
      if (outputStream != null) {
        return outputStream;
      }
    }
    return reflector(ContentResolverReflector.class, realContentResolver)
        .openOutputStream(uri, mode);
  }

  /**
   * If a {@link ContentProvider} is registered for the given {@link Uri}, its {@link
   * ContentProvider#insert(Uri, ContentValues)} method will be invoked.
   *
   * <p>Tests can verify that this method was called using {@link #getStatements()} or {@link
   * #getInsertStatements()}.
   *
   * <p>If no appropriate {@link ContentProvider} is found, no action will be taken and a {@link
   * Uri} including the incremented value set with {@link #setNextDatabaseIdForInserts(int)} will
   * returned.
   */
  @Implementation
  protected Uri insert(Uri url, ContentValues values) {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver).insert(url, values);
    }
    ContentProvider provider = getProvider(url, getContext());
    ContentValues valuesCopy = (values == null) ? null : new ContentValues(values);
    InsertStatement insertStatement = new InsertStatement(url, provider, valuesCopy);
    statements.add(insertStatement);
    insertStatements.add(insertStatement);

    if (provider != null) {
      return provider.insert(url, values);
    } else {
      return Uri.parse(url.toString() + "/" + ++nextDatabaseIdForInserts);
    }
  }

  private Context getContext() {
    return reflector(ContentResolverReflector.class, realContentResolver).getContext();
  }

  private boolean isRobolectricContentResolver() {
    return realContentResolver instanceof RobolectricContentResolver;
  }

  /**
   * If a {@link ContentProvider} is registered for the given {@link Uri}, its {@link
   * ContentProvider#update(Uri, ContentValues, String, String[])} method will be invoked.
   *
   * <p>Tests can verify that this method was called using {@link #getStatements()} or {@link
   * #getUpdateStatements()}.
   *
   * @return If no appropriate {@link ContentProvider} is found, no action will be taken and 1 will
   *     be returned.
   */
  @Implementation
  protected int update(Uri uri, ContentValues values, String where, String[] selectionArgs) {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver)
          .update(uri, values, where, selectionArgs);
    }
    ContentProvider provider = getProvider(uri, getContext());
    ContentValues valuesCopy = (values == null) ? null : new ContentValues(values);
    UpdateStatement updateStatement =
        new UpdateStatement(uri, provider, valuesCopy, where, selectionArgs);
    statements.add(updateStatement);
    updateStatements.add(updateStatement);

    if (provider != null) {
      return provider.update(uri, values, where, selectionArgs);
    } else {
      return 1;
    }
  }

  @Implementation(minSdk = O)
  protected Cursor query(
      Uri uri, String[] projection, Bundle queryArgs, CancellationSignal cancellationSignal) {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver)
          .query(uri, projection, queryArgs, cancellationSignal);
    }
    ContentProvider provider = getProvider(uri, getContext());
    if (provider != null) {
      return provider.query(uri, projection, queryArgs, cancellationSignal);
    } else {
      return null;
    }
  }

  @Implementation
  protected Cursor query(
      Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver)
          .query(uri, projection, selection, selectionArgs, sortOrder);
    }
    ContentProvider provider = getProvider(uri, getContext());
    if (provider != null) {
      return provider.query(uri, projection, selection, selectionArgs, sortOrder);
    } else {
      return null;
    }
  }

  @Implementation
  protected Cursor query(
      Uri uri,
      String[] projection,
      String selection,
      String[] selectionArgs,
      String sortOrder,
      CancellationSignal cancellationSignal) {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver)
          .query(uri, projection, selection, selectionArgs, sortOrder, cancellationSignal);
    }
    ContentProvider provider = getProvider(uri, getContext());
    if (provider != null) {
      return provider.query(
          uri, projection, selection, selectionArgs, sortOrder, cancellationSignal);
    } else {
      return null;
    }
  }

  @Implementation
  protected String getType(Uri uri) {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver).getType(uri);
    }
    ContentProvider provider = getProvider(uri, getContext());
    if (provider != null) {
      return provider.getType(uri);
    } else {
      return null;
    }
  }

  @Implementation
  protected Bundle call(Uri uri, String method, String arg, Bundle extras) {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver)
          .call(uri, method, arg, extras);
    }
    ContentProvider cp = getProvider(uri, getContext());
    if (cp != null) {
      return cp.call(method, arg, extras);
    } else {
      return null;
    }
  }

  @Implementation
  protected ContentProviderClient acquireContentProviderClient(String name) {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver)
          .acquireContentProviderClient(name);
    }
    ContentProvider provider = getProvider(name, getContext());
    if (provider == null) {
      return null;
    }
    return getContentProviderClient(provider, true);
  }

  @Implementation
  protected ContentProviderClient acquireContentProviderClient(Uri uri) {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver)
          .acquireContentProviderClient(uri);
    }
    ContentProvider provider = getProvider(uri, getContext());
    if (provider == null) {
      return null;
    }
    return getContentProviderClient(provider, true);
  }

  @Implementation
  protected ContentProviderClient acquireUnstableContentProviderClient(String name) {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver)
          .acquireUnstableContentProviderClient(name);
    }
    ContentProvider provider = getProvider(name, getContext());
    if (provider == null) {
      return null;
    }
    return getContentProviderClient(provider, false);
  }

  @Implementation
  protected ContentProviderClient acquireUnstableContentProviderClient(Uri uri) {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver)
          .acquireUnstableContentProviderClient(uri);
    }
    ContentProvider provider = getProvider(uri, getContext());
    if (provider == null) {
      return null;
    }
    return getContentProviderClient(provider, false);
  }

  private ContentProviderClient getContentProviderClient(ContentProvider provider, boolean stable) {
    ContentProviderClient client =
        ReflectionHelpers.callConstructor(
            ContentProviderClient.class,
            ClassParameter.from(ContentResolver.class, realContentResolver),
            ClassParameter.from(IContentProvider.class, provider.getIContentProvider()),
            ClassParameter.from(boolean.class, stable));
    ShadowContentProviderClient shadowContentProviderClient = Shadow.extract(client);
    shadowContentProviderClient.setContentProvider(provider);
    return client;
  }

  @Implementation
  protected IContentProvider acquireProvider(String name) {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver).acquireProvider(name);
    }
    return acquireUnstableProvider(name);
  }

  @Implementation
  protected IContentProvider acquireProvider(Uri uri) {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver).acquireProvider(uri);
    }
    return acquireUnstableProvider(uri);
  }

  @Implementation
  protected IContentProvider acquireUnstableProvider(String name) {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver)
          .acquireUnstableProvider(name);
    }
    ContentProvider cp = getProvider(name, getContext());
    if (cp != null) {
      return cp.getIContentProvider();
    }
    return null;
  }

  @Implementation
  protected IContentProvider acquireUnstableProvider(Uri uri) {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver)
          .acquireUnstableProvider(uri);
    }
    ContentProvider cp = getProvider(uri, getContext());
    if (cp != null) {
      return cp.getIContentProvider();
    }
    return null;
  }

  /**
   * If a {@link ContentProvider} is registered for the given {@link Uri}, its {@link
   * ContentProvider#delete(Uri, String, String[])} method will be invoked.
   *
   * <p>Tests can verify that this method was called using {@link #getDeleteStatements()} or {@link
   * #getDeletedUris()}.
   *
   * <p>If no appropriate {@link ContentProvider} is found, no action will be taken and {@code 1}
   * will be returned.
   */
  @Implementation
  protected int delete(Uri url, String where, String[] selectionArgs) {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver)
          .delete(url, where, selectionArgs);
    }
    ContentProvider provider = getProvider(url, getContext());

    DeleteStatement deleteStatement = new DeleteStatement(url, provider, where, selectionArgs);
    statements.add(deleteStatement);
    deleteStatements.add(deleteStatement);

    if (provider != null) {
      return provider.delete(url, where, selectionArgs);
    } else {
      return 1;
    }
  }

  /**
   * If a {@link ContentProvider} is registered for the given {@link Uri}, its {@link
   * ContentProvider#bulkInsert(Uri, ContentValues[])} method will be invoked.
   *
   * <p>Tests can verify that this method was called using {@link #getStatements()} or {@link
   * #getInsertStatements()}.
   *
   * <p>If no appropriate {@link ContentProvider} is found, no action will be taken and the number
   * of rows in {@code values} will be returned.
   */
  @Implementation
  protected int bulkInsert(Uri url, ContentValues[] values) {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver).bulkInsert(url, values);
    }
    ContentProvider provider = getProvider(url, getContext());

    InsertStatement insertStatement = new InsertStatement(url, provider, values);
    statements.add(insertStatement);
    insertStatements.add(insertStatement);

    if (provider != null) {
      return provider.bulkInsert(url, values);
    } else {
      return values.length;
    }
  }

  @Implementation(minSdk = R)
  protected void notifyChange(Collection<Uri> uris, ContentObserver observer, int flags) {
    for (Uri uri : uris) {
      notifyChange(uri, observer, flags);
    }
  }

  @Implementation
  protected void notifyChange(Uri uri, ContentObserver observer, int flags) {
    notifiedUris.add(new NotifiedUri(uri, observer, flags));

    for (ContentObserverEntry entry : contentObservers) {
      if (entry.isNotifiedOf(uri) && entry.observer != observer) {
        entry.observer.dispatchChange(false, uri);
      }
    }
    if (observer != null && observer.deliverSelfNotifications()) {
      observer.dispatchChange(true, uri);
    }
  }

  /**
   * @deprecated Use {@link #notifyChange(Uri, ContentObserver, int)} instead.
   */
  @Implementation
  @Deprecated
  protected void notifyChange(Uri uri, ContentObserver observer, boolean syncToNetwork) {
    notifyChange(uri, observer, syncToNetwork ? ContentResolver.NOTIFY_SYNC_TO_NETWORK : 0);
  }

  @Implementation
  protected void notifyChange(Uri uri, ContentObserver observer) {
    notifyChange(uri, observer, ContentResolver.NOTIFY_SYNC_TO_NETWORK);
  }

  @Implementation
  protected @Nonnull ContentProviderResult[] applyBatch(
      String authority, ArrayList<ContentProviderOperation> operations)
      throws RemoteException, OperationApplicationException {
    if (!isRobolectricContentResolver()) {
      return reflector(ContentResolverReflector.class, realContentResolver)
          .applyBatch(authority, operations);
    }
    ContentProvider provider = getProvider(authority, getContext());
    if (provider != null) {
      return provider.applyBatch(operations);
    } else {
      contentProviderOperations.put(authority, operations);
      return new ContentProviderResult[0];
    }
  }

  @Implementation
  protected static void requestSync(Account account, String authority, Bundle extras) {
    validateSyncExtrasBundle(extras);
    Status status = getStatus(account, authority, true);
    status.syncRequests++;
    status.syncExtras = extras;
  }

  @Implementation
  protected static void cancelSync(Account account, String authority) {
    Status status = getStatus(account, authority);
    if (status != null) {
      status.syncRequests = 0;
      if (status.syncExtras != null) {
        status.syncExtras.clear();
      }
      // This may be too much, as the above should be sufficient.
      if (status.syncs != null) {
        status.syncs.clear();
      }
    }
  }

  @Implementation
  protected static boolean isSyncActive(Account account, String authority) {
    ShadowContentResolver.Status status = getStatus(account, authority);
    // TODO: this means a sync is *perpetually* active after one request
    return status != null && status.syncRequests > 0;
  }

  @Implementation
  protected static List<SyncInfo> getCurrentSyncs() {
    List<SyncInfo> list = new ArrayList<>();
    for (Map.Entry<String, Map<Account, Status>> map : syncableAccounts.entrySet()) {
      if (map.getValue() == null) {
        continue;
      }
      for (Map.Entry<Account, Status> mp : map.getValue().entrySet()) {
        if (isSyncActive(mp.getKey(), map.getKey())) {
          SyncInfo si = new SyncInfo(0, mp.getKey(), map.getKey(), 0);
          list.add(si);
        }
      }
    }
    return list;
  }

  @Implementation
  protected static void setIsSyncable(Account account, String authority, int syncable) {
    getStatus(account, authority, true).state = syncable;
  }

  @Implementation
  protected static int getIsSyncable(Account account, String authority) {
    return getStatus(account, authority, true).state;
  }

  @Implementation
  protected static boolean getSyncAutomatically(Account account, String authority) {
    return getStatus(account, authority, true).syncAutomatically;
  }

  @Implementation
  protected static void setSyncAutomatically(Account account, String authority, boolean sync) {
    getStatus(account, authority, true).syncAutomatically = sync;
  }

  @Implementation
  protected static void addPeriodicSync(
      Account account, String authority, Bundle extras, long pollFrequency) {
    validateSyncExtrasBundle(extras);
    removePeriodicSync(account, authority, extras);
    getStatus(account, authority, true)
        .syncs
        .add(new PeriodicSync(account, authority, extras, pollFrequency));
  }

  @Implementation
  protected static void removePeriodicSync(Account account, String authority, Bundle extras) {
    validateSyncExtrasBundle(extras);
    Status status = getStatus(account, authority);
    if (status != null) {
      for (int i = 0; i < status.syncs.size(); ++i) {
        if (isBundleEqual(extras, status.syncs.get(i).extras)) {
          status.syncs.remove(i);
          break;
        }
      }
    }
  }

  @Implementation
  protected static List<PeriodicSync> getPeriodicSyncs(Account account, String authority) {
    return getStatus(account, authority, true).syncs;
  }

  @Implementation
  protected static void validateSyncExtrasBundle(Bundle extras) {
    for (String key : extras.keySet()) {
      Object value = extras.get(key);
      if (value == null
          || value instanceof Long
          || value instanceof Integer
          || value instanceof Boolean
          || value instanceof Float
          || value instanceof Double
          || value instanceof String
          || value instanceof Account) {
        continue;
      }

      throw new IllegalArgumentException("unexpected value type: " + value.getClass().getName());
    }
  }

  @Implementation
  protected static void setMasterSyncAutomatically(boolean sync) {
    masterSyncAutomatically = sync;
  }

  @Implementation
  protected static boolean getMasterSyncAutomatically() {
    return masterSyncAutomatically;
  }

  @Implementation
  protected void takePersistableUriPermission(@Nonnull Uri uri, int modeFlags) {
    Objects.requireNonNull(uri, "uri may not be null");
    modeFlags &= (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);

    // If neither read nor write permission is specified there is nothing to do.
    if (modeFlags == 0) {
      return;
    }

    // Attempt to locate an existing record for the uri.
    for (Iterator<UriPermission> i = uriPermissions.iterator(); i.hasNext(); ) {
      UriPermission perm = i.next();
      if (uri.equals(perm.getUri())) {
        if (perm.isReadPermission()) {
          modeFlags |= Intent.FLAG_GRANT_READ_URI_PERMISSION;
        }
        if (perm.isWritePermission()) {
          modeFlags |= Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        }
        i.remove();
        break;
      }
    }

    addUriPermission(uri, modeFlags);
  }

  @Implementation
  protected void releasePersistableUriPermission(@Nonnull Uri uri, int modeFlags) {
    Objects.requireNonNull(uri, "uri may not be null");
    modeFlags &= (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);

    // If neither read nor write permission is specified there is nothing to do.
    if (modeFlags == 0) {
      return;
    }

    // Attempt to locate an existing record for the uri.
    for (Iterator<UriPermission> i = uriPermissions.iterator(); i.hasNext(); ) {
      UriPermission perm = i.next();
      if (uri.equals(perm.getUri())) {
        // Reconstruct the current mode flags.
        int oldModeFlags =
            (perm.isReadPermission() ? Intent.FLAG_GRANT_READ_URI_PERMISSION : 0)
                | (perm.isWritePermission() ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : 0);

        // Apply the requested permission change.
        int newModeFlags = oldModeFlags & ~modeFlags;

        // Update the permission record if a change occurred.
        if (newModeFlags != oldModeFlags) {
          i.remove();
          if (newModeFlags != 0) {
            addUriPermission(uri, newModeFlags);
          }
        }
        break;
      }
    }
  }

  @Implementation
  @Nonnull
  protected List<UriPermission> getPersistedUriPermissions() {
    return uriPermissions;
  }

  private void addUriPermission(@Nonnull Uri uri, int modeFlags) {
    UriPermission perm =
        ReflectionHelpers.callConstructor(
            UriPermission.class,
            ClassParameter.from(Uri.class, uri),
            ClassParameter.from(int.class, modeFlags),
            ClassParameter.from(long.class, System.currentTimeMillis()));
    uriPermissions.add(perm);
  }

  public static ContentProvider getProvider(Uri uri) {
    return getProvider(uri, RuntimeEnvironment.getApplication());
  }

  private static ContentProvider getProvider(Uri uri, Context context) {
    if (uri == null || !SCHEME_CONTENT.equals(uri.getScheme())) {
      return null;
    }
    return getProvider(uri.getAuthority(), context);
  }

  private static ContentProvider getProvider(String authority, Context context) {
    synchronized (providers) {
      if (!providers.containsKey(authority)) {
        ProviderInfo providerInfo =
            context.getPackageManager().resolveContentProvider(authority, 0);
        if (providerInfo != null) {
          ContentProvider contentProvider = createAndInitialize(providerInfo);
          for (String auth : Splitter.on(';').split(providerInfo.authority)) {
            providers.put(auth, contentProvider);
          }
        }
      }
      return providers.get(authority);
    }
  }

  /**
   * Internal-only method, do not use!
   *
   * <p>Instead, use
   *
   * <pre>
   * ProviderInfo info = new ProviderInfo();
   * info.authority = authority;
   * Robolectric.buildContentProvider(ContentProvider.class).create(info);
   * </pre>
   */
  public static void registerProviderInternal(String authority, ContentProvider provider) {
    providers.put(authority, provider);
  }

  public static Status getStatus(Account account, String authority) {
    return getStatus(account, authority, false);
  }

  /**
   * Retrieve information on the status of the given account.
   *
   * @param account the account
   * @param authority the authority
   * @param create whether to create if no such account is found
   * @return the account's status
   */
  public static Status getStatus(Account account, String authority, boolean create) {
    Map<Account, Status> map = syncableAccounts.get(authority);
    if (map == null) {
      map = new HashMap<>();
      syncableAccounts.put(authority, map);
    }
    Status status = map.get(account);
    if (status == null && create) {
      status = new Status();
      map.put(account, status);
    }
    return status;
  }

  /**
   * @deprecated This method affects all calls, and does not work with {@link
   *     android.content.ContentResolver#acquireContentProviderClient}. Instead, use {@link
   *     org.robolectric.Robolectric#setupContentProvider(Class, String)} to install a test-specific
   *     ContentProvider that can return any Cursor.
   */
  @Deprecated
  @SuppressWarnings({"unused", "WeakerAccess"})
  public void setNextDatabaseIdForInserts(int nextId) {
    nextDatabaseIdForInserts = nextId;
  }

  /**
   * Returns the list of {@link InsertStatement}s, {@link UpdateStatement}s, and {@link
   * DeleteStatement}s invoked on this {@link ContentResolver}.
   *
   * @return a list of statements
   * @deprecated This method does not work with {@link
   *     android.content.ContentResolver#acquireContentProviderClient}. Instead, use {@link
   *     org.robolectric.Robolectric#setupContentProvider(Class, String)} to install a test-specific
   *     ContentProvider that can return any Cursor.
   */
  @Deprecated
  @SuppressWarnings({"unused", "WeakerAccess"})
  public List<Statement> getStatements() {
    return statements;
  }

  /**
   * Returns the list of {@link InsertStatement}s for corresponding calls to {@link
   * ContentResolver#insert(Uri, ContentValues)} or {@link ContentResolver#bulkInsert(Uri,
   * ContentValues[])}.
   *
   * @return a list of insert statements
   * @deprecated This method does not work with {@link
   *     android.content.ContentResolver#acquireContentProviderClient}. Instead, use {@link
   *     org.robolectric.Robolectric#setupContentProvider(Class, String)} to install a test-specific
   *     ContentProvider that can return any Cursor.
   */
  @Deprecated
  @SuppressWarnings({"unused", "WeakerAccess"})
  public List<InsertStatement> getInsertStatements() {
    return insertStatements;
  }

  /**
   * Returns the list of {@link UpdateStatement}s for corresponding calls to {@link
   * ContentResolver#update(Uri, ContentValues, String, String[])}.
   *
   * @return a list of update statements
   * @deprecated This method does not work with {@link
   *     android.content.ContentResolver#acquireContentProviderClient}. Instead, use {@link
   *     org.robolectric.Robolectric#setupContentProvider(Class, String)} to install a test-specific
   *     ContentProvider that can return any Cursor.
   */
  @Deprecated
  @SuppressWarnings({"unused", "WeakerAccess"})
  public List<UpdateStatement> getUpdateStatements() {
    return updateStatements;
  }

  /**
   * @deprecated Use {@link org.robolectric.Robolectric#setupContentProvider(Class, String)} to
   *     install a test-specific ContentProvider that can return any Cursor instead.
   */
  @Deprecated
  @SuppressWarnings({"unused", "WeakerAccess"})
  public List<Uri> getDeletedUris() {
    List<Uri> uris = new ArrayList<>();
    for (DeleteStatement deleteStatement : deleteStatements) {
      uris.add(deleteStatement.getUri());
    }
    return uris;
  }

  /**
   * Returns the list of {@link DeleteStatement}s for corresponding calls to {@link
   * ContentResolver#delete(Uri, String, String[])}.
   *
   * @return a list of delete statements
   * @deprecated Use {@link org.robolectric.Robolectric#setupContentProvider(Class, String)} to
   *     install a test-specific ContentProvider that can return any Cursor instead.
   */
  @Deprecated
  @SuppressWarnings({"unused", "WeakerAccess"})
  public List<DeleteStatement> getDeleteStatements() {
    return deleteStatements;
  }

  /**
   * @deprecated Use {@link org.robolectric.Robolectric#setupContentProvider(Class, String)} to
   *     install a test-specific ContentProvider that can return any Cursor instead.
   */
  @Deprecated
  @SuppressWarnings({"unused", "WeakerAccess"})
  public List<NotifiedUri> getNotifiedUris() {
    return notifiedUris;
  }

  /**
   * @deprecated Use {@link org.robolectric.Robolectric#setupContentProvider(Class, String)} to
   *     install a test-specific ContentProvider that can return any Cursor instead.
   */
  @Deprecated
  public List<ContentProviderOperation> getContentProviderOperations(String authority) {
    List<ContentProviderOperation> operations = contentProviderOperations.get(authority);
    if (operations == null) {
      return new ArrayList<>();
    }
    return operations;
  }

  private final Map<Uri, RuntimeException> registerContentProviderExceptions = new HashMap<>();

  /** Makes {@link #registerContentObserver} throw the specified exception for the specified URI. */
  public void setRegisterContentProviderException(Uri uri, RuntimeException exception) {
    registerContentProviderExceptions.put(uri, exception);
  }

  /**
   * Clears an exception previously set with {@link #setRegisterContentProviderException(Uri,
   * RuntimeException)}.
   */
  public void clearRegisterContentProviderException(Uri uri) {
    registerContentProviderExceptions.remove(uri);
  }

  @Implementation
  protected void registerContentObserver(
      Uri uri, boolean notifyForDescendants, ContentObserver observer) {
    if (uri == null || observer == null) {
      throw new NullPointerException();
    }
    if (registerContentProviderExceptions.containsKey(uri)) {
      throw registerContentProviderExceptions.get(uri);
    }
    contentObservers.add(new ContentObserverEntry(uri, notifyForDescendants, observer));
  }

  @Implementation
  protected void registerContentObserver(
      Uri uri, boolean notifyForDescendants, ContentObserver observer, int userHandle) {
    registerContentObserver(uri, notifyForDescendants, observer);
  }

  @Implementation
  protected void unregisterContentObserver(ContentObserver observer) {
    synchronized (contentObservers) {
      for (ContentObserverEntry entry : contentObservers) {
        if (entry.observer == observer) {
          contentObservers.remove(entry);
        }
      }
    }
  }

  @Implementation
  protected static SyncAdapterType[] getSyncAdapterTypes() {
    return syncAdapterTypes;
  }

  /** Sets the SyncAdapterType array which will be returned by {@link #getSyncAdapterTypes()}. */
  public static void setSyncAdapterTypes(SyncAdapterType[] syncAdapterTypes) {
    ShadowContentResolver.syncAdapterTypes = syncAdapterTypes;
  }

  /**
   * Returns the content observers registered for updates under the given URI.
   *
   * <p>Will be empty if no observer is registered.
   *
   * @param uri Given URI
   * @return The content observers, or null
   */
  public Collection<ContentObserver> getContentObservers(Uri uri) {
    ArrayList<ContentObserver> observers = new ArrayList<>(1);
    for (ContentObserverEntry entry : contentObservers) {
      if (entry.matches(uri)) {
        observers.add(entry.observer);
      }
    }
    return observers;
  }

  @Implementation(minSdk = Q)
  protected static void onDbCorruption(String tag, String message, Throwable stacktrace) {
    // No-op.
  }

  private static ContentProvider createAndInitialize(ProviderInfo providerInfo) {
    try {
      ContentProvider provider =
          Class.forName(providerInfo.name)
              .asSubclass(ContentProvider.class)
              .getDeclaredConstructor()
              .newInstance();
      provider.attachInfo(RuntimeEnvironment.application, providerInfo);
      return provider;
    } catch (InstantiationException
        | ClassNotFoundException
        | IllegalAccessException
        | NoSuchMethodException
        | InvocationTargetException e) {
      throw new RuntimeException("Error instantiating class " + providerInfo.name, e);
    }
  }

  private static boolean isBundleEqual(Bundle bundle1, Bundle bundle2) {
    if (bundle1 == null || bundle2 == null) {
      return false;
    }
    if (bundle1.size() != bundle2.size()) {
      return false;
    }
    for (String key : bundle1.keySet()) {
      if (!bundle1.get(key).equals(bundle2.get(key))) {
        return false;
      }
    }
    return true;
  }

  /** A statement used to modify content in a {@link ContentProvider}. */
  public static class Statement {
    private final Uri uri;
    private final ContentProvider contentProvider;

    Statement(Uri uri, ContentProvider contentProvider) {
      this.uri = uri;
      this.contentProvider = contentProvider;
    }

    public Uri getUri() {
      return uri;
    }

    @SuppressWarnings({"unused", "WeakerAccess"})
    public ContentProvider getContentProvider() {
      return contentProvider;
    }
  }

  /** A statement used to insert content into a {@link ContentProvider}. */
  public static class InsertStatement extends Statement {
    private final ContentValues[] bulkContentValues;

    InsertStatement(Uri uri, ContentProvider contentProvider, ContentValues contentValues) {
      super(uri, contentProvider);
      this.bulkContentValues = new ContentValues[] {contentValues};
    }

    InsertStatement(Uri uri, ContentProvider contentProvider, ContentValues[] bulkContentValues) {
      super(uri, contentProvider);
      this.bulkContentValues = bulkContentValues;
    }

    @SuppressWarnings({"unused", "WeakerAccess"})
    public ContentValues getContentValues() {
      if (bulkContentValues.length != 1) {
        throw new ArrayIndexOutOfBoundsException("bulk insert, use getBulkContentValues() instead");
      }
      return bulkContentValues[0];
    }

    @SuppressWarnings({"unused", "WeakerAccess"})
    public ContentValues[] getBulkContentValues() {
      return bulkContentValues;
    }
  }

  /** A statement used to update content in a {@link ContentProvider}. */
  public static class UpdateStatement extends Statement {
    private final ContentValues values;
    private final String where;
    private final String[] selectionArgs;

    UpdateStatement(
        Uri uri,
        ContentProvider contentProvider,
        ContentValues values,
        String where,
        String[] selectionArgs) {
      super(uri, contentProvider);
      this.values = values;
      this.where = where;
      this.selectionArgs = selectionArgs;
    }

    @SuppressWarnings({"unused", "WeakerAccess"})
    public ContentValues getContentValues() {
      return values;
    }

    @SuppressWarnings({"unused", "WeakerAccess"})
    public String getWhere() {
      return where;
    }

    @SuppressWarnings({"unused", "WeakerAccess"})
    public String[] getSelectionArgs() {
      return selectionArgs;
    }
  }

  /** A statement used to delete content in a {@link ContentProvider}. */
  public static class DeleteStatement extends Statement {
    private final String where;
    private final String[] selectionArgs;

    DeleteStatement(
        Uri uri, ContentProvider contentProvider, String where, String[] selectionArgs) {
      super(uri, contentProvider);
      this.where = where;
      this.selectionArgs = selectionArgs;
    }

    @SuppressWarnings({"unused", "WeakerAccess"})
    public String getWhere() {
      return where;
    }

    @SuppressWarnings({"unused", "WeakerAccess"})
    public String[] getSelectionArgs() {
      return selectionArgs;
    }
  }

  private static class UnregisteredInputStream extends InputStream implements NamedStream {
    private final Uri uri;

    UnregisteredInputStream(Uri uri) {
      this.uri = uri;
    }

    @Override
    public int read() throws IOException {
      throw new UnsupportedOperationException(
          "You must use ShadowContentResolver.registerInputStream() in order to call read()");
    }

    @Override
    public int read(@Nonnull byte[] b) throws IOException {
      throw new UnsupportedOperationException(
          "You must use ShadowContentResolver.registerInputStream() in order to call read()");
    }

    @Override
    public int read(@Nonnull byte[] b, int off, int len) throws IOException {
      throw new UnsupportedOperationException(
          "You must use ShadowContentResolver.registerInputStream() in order to call read()");
    }

    @Override
    public String toString() {
      return "stream for " + uri;
    }
  }

  @ForType(ContentResolver.class)
  interface ContentResolverReflector {
    @Accessor("mContext")
    Context getContext();

    @Direct
    InputStream openInputStream(Uri uri) throws FileNotFoundException;

    @Direct
    OutputStream openOutputStream(Uri uri) throws FileNotFoundException;

    @Direct
    OutputStream openOutputStream(Uri uri, String mode) throws FileNotFoundException;

    @Direct
    Uri insert(Uri url, ContentValues values);

    @Direct
    int update(Uri uri, ContentValues values, String where, String[] selectionArgs);

    @Direct
    Cursor query(
        Uri uri, String[] projection, Bundle queryArgs, CancellationSignal cancellationSignal);

    @Direct
    Cursor query(
        Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder);

    @Direct
    Cursor query(
        Uri uri,
        String[] projection,
        String selection,
        String[] selectionArgs,
        String sortOrder,
        CancellationSignal cancellationSignal);

    @Direct
    String getType(Uri uri);

    @Direct
    Bundle call(Uri uri, String method, String arg, Bundle extras);

    @Direct
    ContentProviderClient acquireContentProviderClient(String name);

    @Direct
    ContentProviderClient acquireContentProviderClient(Uri uri);

    @Direct
    ContentProviderClient acquireUnstableContentProviderClient(String name);

    @Direct
    ContentProviderClient acquireUnstableContentProviderClient(Uri uri);

    @Direct
    IContentProvider acquireProvider(String name);

    @Direct
    IContentProvider acquireProvider(Uri uri);

    @Direct
    IContentProvider acquireUnstableProvider(String name);

    @Direct
    IContentProvider acquireUnstableProvider(Uri uri);

    @Direct
    int delete(Uri url, String where, String[] selectionArgs);

    @Direct
    int bulkInsert(Uri url, ContentValues[] values);

    @Direct
    ContentProviderResult[] applyBatch(
        String authority, ArrayList<ContentProviderOperation> operations)
        throws RemoteException, OperationApplicationException;
  }
}
