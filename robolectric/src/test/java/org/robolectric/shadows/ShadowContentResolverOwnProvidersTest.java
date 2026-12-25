package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.Q;
import static com.google.common.truth.Truth.assertThat;

import android.content.ContentProvider;
import android.content.ContentProviderClient;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.IContentProvider;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

/**
 * Tests that a {@link ContentResolver} of the test's own, such as {@code
 * android.test.mock.MockContentResolver}, answers from the providers added to it.
 */
@RunWith(AndroidJUnit4.class)
public class ShadowContentResolverOwnProvidersTest {

  private static final String AUTHORITY = "own.authority";
  private static final Uri URI = Uri.parse("content://" + AUTHORITY + "/item");

  private Context context;

  @Before
  public void setUp() {
    context = ApplicationProvider.getApplicationContext();
  }

  @Test
  public void query_answersFromTheResolversOwnProvider() {
    MapContentResolver resolver = new MapContentResolver(context);
    resolver.addProvider(AUTHORITY, new ValueProvider("own"));

    try (Cursor cursor = resolver.query(URI, null, null, null, null)) {
      assertThat(cursor.moveToFirst()).isTrue();
      assertThat(cursor.getString(0)).isEqualTo("own");
    }
  }

  @Test
  public void query_ownProvider_winsOverTheRegisteredOne() {
    ProviderInfo info = new ProviderInfo();
    info.authority = AUTHORITY;
    Robolectric.buildContentProvider(GlobalValueProvider.class).create(info);
    MapContentResolver resolver = new MapContentResolver(context);
    resolver.addProvider(AUTHORITY, new ValueProvider("own"));

    try (Cursor cursor = resolver.query(URI, null, null, null, null)) {
      assertThat(cursor.moveToFirst()).isTrue();
      assertThat(cursor.getString(0)).isEqualTo("own");
    }
    try (Cursor cursor = context.getContentResolver().query(URI, null, null, null, null)) {
      assertThat(cursor.moveToFirst()).isTrue();
      assertThat(cursor.getString(0)).isEqualTo("global");
    }
  }

  @Test
  public void insert_goesToTheResolversOwnProvider() {
    MapContentResolver resolver = new MapContentResolver(context);
    ValueProvider provider = new ValueProvider("own");
    resolver.addProvider(AUTHORITY, provider);

    resolver.insert(URI, new ContentValues());

    assertThat(provider.inserts).isEqualTo(1);
  }

  @Test
  public void unknownAuthority_doesNotFallBackToRegisteredProvider() {
    ProviderInfo info = new ProviderInfo();
    info.authority = AUTHORITY;
    Robolectric.buildContentProvider(GlobalValueProvider.class).create(info);
    MapContentResolver resolver = new MapContentResolver(context);

    assertThat(resolver.query(URI, null, null, null, null)).isNull();
  }

  @Test
  public void customIContentProvider_answersWithoutContentProviderTransport() {
    IContentProvider mockProvider =
        (IContentProvider)
            Proxy.newProxyInstance(
                IContentProvider.class.getClassLoader(),
                new Class<?>[] {IContentProvider.class},
                (proxy, method, args) -> {
                  if ("query".equals(method.getName())) {
                    MatrixCursor cursor = new MatrixCursor(new String[] {"value"});
                    cursor.addRow(new Object[] {"mock"});
                    return cursor;
                  }
                  return null;
                });
    MapContentResolver resolver = new MapContentResolver(context);
    resolver.addIContentProvider(AUTHORITY, mockProvider);

    try (Cursor cursor = resolver.query(URI, null, null, null, null)) {
      assertThat(cursor.moveToFirst()).isTrue();
      assertThat(cursor.getString(0)).isEqualTo("mock");
    }
  }

  @Test
  @Config(minSdk = Q)
  public void wrap_answersFromWrappedProvider() {
    ValueProvider provider = new ValueProvider("wrapped");
    ProviderInfo info = new ProviderInfo();
    info.authority = AUTHORITY;
    provider.attachInfo(context, info);
    ContentResolver resolver = ContentResolver.wrap(provider);

    try (Cursor cursor = resolver.query(URI, null, null, null, null)) {
      assertThat(cursor.moveToFirst()).isTrue();
      assertThat(cursor.getString(0)).isEqualTo("wrapped");
    }
  }

  @Test
  public void contentProviderClient_answersFromResolversOwnProvider() throws Exception {
    MapContentResolver resolver = new MapContentResolver(context);
    ValueProvider provider = new ValueProvider("client");
    resolver.addProvider(AUTHORITY, provider);

    try (ContentProviderClient client = resolver.acquireContentProviderClient(URI)) {
      assertThat(client).isNotNull();
      assertThat(client.getLocalContentProvider()).isSameInstanceAs(provider);
      try (Cursor cursor = client.query(URI, null, null, null, null)) {
        assertThat(cursor.moveToFirst()).isTrue();
        assertThat(cursor.getString(0)).isEqualTo("client");
      }
      client.insert(URI, new ContentValues());
      assertThat(provider.inserts).isEqualTo(1);
    }
  }

  /** A resolver that finds providers in its own map, as {@code MockContentResolver} does. */
  private static class MapContentResolver extends ContentResolver {
    private final Map<String, IContentProvider> providers = new HashMap<>();

    MapContentResolver(Context context) {
      super(context);
    }

    void addProvider(String authority, ContentProvider provider) {
      ProviderInfo info = new ProviderInfo();
      info.authority = authority;
      provider.attachInfo(ApplicationProvider.getApplicationContext(), info);
      providers.put(authority, provider.getIContentProvider());
    }

    void addIContentProvider(String authority, IContentProvider provider) {
      providers.put(authority, provider);
    }

    @Override
    protected IContentProvider acquireProvider(Context context, String name) {
      return providers.get(name);
    }

    @Override
    public boolean releaseProvider(IContentProvider provider) {
      return true;
    }

    @Override
    protected IContentProvider acquireUnstableProvider(Context context, String name) {
      return acquireProvider(context, name);
    }

    @Override
    public boolean releaseUnstableProvider(IContentProvider provider) {
      return true;
    }

    @Override
    public void unstableProviderDied(IContentProvider provider) {}
  }

  /** Answers every query with one row holding {@link #value}, and counts inserts. */
  public static class ValueProvider extends ContentProvider {
    private final String value;
    int inserts;

    public ValueProvider() {
      this("default");
    }

    ValueProvider(String value) {
      this.value = value;
    }

    @Override
    public boolean onCreate() {
      return true;
    }

    @Override
    public Cursor query(
        Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
      MatrixCursor cursor = new MatrixCursor(new String[] {"value"});
      cursor.addRow(new Object[] {value});
      return cursor;
    }

    @Override
    public String getType(Uri uri) {
      return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
      inserts++;
      return uri;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
      return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
      return 0;
    }
  }

  /** The provider registered process-wide for the same authority. */
  public static class GlobalValueProvider extends ValueProvider {
    public GlobalValueProvider() {
      super("global");
    }
  }
}
