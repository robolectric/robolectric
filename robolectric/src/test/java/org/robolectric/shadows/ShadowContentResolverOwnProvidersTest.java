package org.robolectric.shadows;

import static com.google.common.truth.Truth.assertThat;

import android.content.ContentProvider;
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
import java.util.HashMap;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;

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
  public void unknownAuthority_fallsBackToTheRegisteredProvider() {
    ProviderInfo info = new ProviderInfo();
    info.authority = AUTHORITY;
    Robolectric.buildContentProvider(GlobalValueProvider.class).create(info);
    MapContentResolver resolver = new MapContentResolver(context);

    try (Cursor cursor = resolver.query(URI, null, null, null, null)) {
      assertThat(cursor.moveToFirst()).isTrue();
      assertThat(cursor.getString(0)).isEqualTo("global");
    }
  }

  /** A resolver that finds providers in its own map, as {@code MockContentResolver} does. */
  private static class MapContentResolver extends ContentResolver {
    private final Map<String, ContentProvider> providers = new HashMap<>();

    MapContentResolver(Context context) {
      super(context);
    }

    void addProvider(String authority, ContentProvider provider) {
      ProviderInfo info = new ProviderInfo();
      info.authority = authority;
      provider.attachInfo(ApplicationProvider.getApplicationContext(), info);
      providers.put(authority, provider);
    }

    @Override
    protected IContentProvider acquireProvider(Context context, String name) {
      ContentProvider provider = providers.get(name);
      return provider == null ? null : provider.getIContentProvider();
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
