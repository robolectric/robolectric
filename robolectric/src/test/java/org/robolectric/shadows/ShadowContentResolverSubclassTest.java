package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.O;
import static com.google.common.truth.Truth.assertThat;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.IContentProvider;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/** Tests that a subclass of {@link ShadowContentResolver} can route calls to its own provider. */
@RunWith(AndroidJUnit4.class)
@Config(shadows = ShadowContentResolverSubclassTest.RoutingContentResolverShadow.class)
public class ShadowContentResolverSubclassTest {

  private static final Uri URI = Uri.parse("content://routed.authority/item");

  @Test
  @Config(minSdk = O)
  public void query_withBundle_isRoutedBySubclass() {
    ContentResolver resolver = ApplicationProvider.getApplicationContext().getContentResolver();

    try (Cursor cursor = resolver.query(URI, null, new Bundle(), null)) {
      assertThat(cursor).isNotNull();
      assertThat(cursor.moveToFirst()).isTrue();
      assertThat(cursor.getString(0)).isEqualTo("routed");
    }
  }

  @Test
  public void openFileDescriptor_isRoutedBySubclass() throws Exception {
    ContentResolver resolver = ApplicationProvider.getApplicationContext().getContentResolver();

    try (ParcelFileDescriptor descriptor = resolver.openFileDescriptor(URI, "r")) {
      assertThat(descriptor).isNotNull();
    }
  }

  /**
   * A resolver shadow that answers one authority from its own provider, not the global registry.
   */
  @Implements(ContentResolver.class)
  public static class RoutingContentResolverShadow extends ShadowContentResolver {
    private static final RoutedProvider provider = new RoutedProvider();

    @Implementation(minSdk = O)
    @Override
    protected Cursor query(
        Uri uri, String[] projection, Bundle queryArgs, CancellationSignal cancellationSignal) {
      if (URI.getAuthority().equals(uri.getAuthority())) {
        return provider.query(uri, projection, queryArgs, cancellationSignal);
      }
      return super.query(uri, projection, queryArgs, cancellationSignal);
    }

    @Implementation
    @Override
    protected IContentProvider acquireUnstableProvider(Uri uri) {
      if (URI.getAuthority().equals(uri.getAuthority())) {
        if (provider.getContext() == null) {
          ProviderInfo info = new ProviderInfo();
          info.authority = URI.getAuthority();
          provider.attachInfo(ApplicationProvider.getApplicationContext(), info);
        }
        return provider.getIContentProvider();
      }
      return super.acquireUnstableProvider(uri);
    }
  }

  /** Answers every query with one row, and opens a temporary file for any Uri. */
  public static class RoutedProvider extends ContentProvider {
    @Override
    public boolean onCreate() {
      return true;
    }

    @Override
    public Cursor query(
        Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
      MatrixCursor cursor = new MatrixCursor(new String[] {"value"});
      cursor.addRow(new Object[] {"routed"});
      return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
      try {
        File file = File.createTempFile("routed", ".txt");
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
      } catch (IOException e) {
        throw new FileNotFoundException(e.getMessage());
      }
    }

    @Override
    public String getType(Uri uri) {
      return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
      return null;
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
}
