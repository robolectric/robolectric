package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Looper.getMainLooper;
import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.MediaStore.MediaColumns;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

/** Unit tests for ShadowMediaScannerConnection */
@RunWith(AndroidJUnit4.class)
public class ShadowMediaScannerConnectionTest {
  private static final String[] paths = {"a", "b"};
  private static final String[] mimeTypes = {"c", "d"};

  @Test
  public void scanFile_validParameters_shouldContainsSamePaths() {
    ShadowMediaScannerConnection.scanFile(null, paths, mimeTypes, null);

    assertThat(ShadowMediaScannerConnection.getSavedPaths()).containsExactlyElementsIn(paths);
    assertThat(ShadowMediaScannerConnection.getSavedMimeTypes())
        .containsExactlyElementsIn(mimeTypes);
  }

  @Test
  public void scanFile_nullParameters_shouldContainsSamePaths() {
    int pathsSize = ShadowMediaScannerConnection.getSavedPaths().size();
    int mimeTypesSize = ShadowMediaScannerConnection.getSavedMimeTypes().size();

    ShadowMediaScannerConnection.scanFile(null, null, null, null);

    assertThat(ShadowMediaScannerConnection.getSavedPaths()).hasSize(pathsSize);
    assertThat(ShadowMediaScannerConnection.getSavedMimeTypes()).hasSize(mimeTypesSize);
  }

  @Test
  @Config(minSdk = Q)
  public void scanFile_scansTheFileIntoMediaStore() throws Exception {
    File file = newExternalFile("Pictures", "photo.jpg");
    List<Uri> uris = new ArrayList<>();

    ShadowMediaScannerConnection.scanFile(
        context(), new String[] {file.getPath()}, null, (path, uri) -> uris.add(uri));
    assertThat(uris).isEmpty();
    shadowOf(getMainLooper()).idle();

    assertThat(uris).hasSize(1);
    Uri uri = uris.get(0);
    assertThat(uri.getAuthority()).isEqualTo(MediaStore.AUTHORITY);
    try (Cursor cursor =
        context()
            .getContentResolver()
            .query(
                uri,
                new String[] {MediaColumns.DATA, MediaColumns.DISPLAY_NAME, MediaColumns.MIME_TYPE},
                null,
                null,
                null)) {
      assertThat(cursor.moveToFirst()).isTrue();
      assertThat(cursor.getString(0)).isEqualTo(file.getAbsolutePath());
      assertThat(cursor.getString(1)).isEqualTo("photo.jpg");
      assertThat(cursor.getString(2)).isEqualTo("image/jpeg");
    }
  }

  @Test
  @Config(minSdk = Q)
  public void scanFile_samePathTwice_sameRow() throws Exception {
    String path = newExternalFile("Download", "report.pdf").getPath();
    List<Uri> uris = new ArrayList<>();

    ShadowMediaScannerConnection.scanFile(
        context(), new String[] {path}, null, (p, uri) -> uris.add(uri));
    ShadowMediaScannerConnection.scanFile(
        context(), new String[] {path}, null, (p, uri) -> uris.add(uri));
    shadowOf(getMainLooper()).idle();

    assertThat(uris).hasSize(2);
    assertThat(uris.get(0)).isEqualTo(uris.get(1));
  }

  @Test
  @Config(minSdk = Q)
  public void scanFile_doesNotReuseTheRowOfAnInsertedItem() throws Exception {
    ContentValues values = new ContentValues();
    values.put(MediaColumns.DISPLAY_NAME, "inserted.jpg");
    Uri inserted =
        context().getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
    List<Uri> uris = new ArrayList<>();

    ShadowMediaScannerConnection.scanFile(
        context(),
        new String[] {newExternalFile("Pictures", "scanned.jpg").getPath()},
        null,
        (p, uri) -> uris.add(uri));
    shadowOf(getMainLooper()).idle();

    assertThat(ContentUris.parseId(uris.get(0))).isNotEqualTo(ContentUris.parseId(inserted));
  }

  @Test
  @Config(maxSdk = P)
  public void scanFile_withoutMediaProvider_completesWithNull() {
    List<Uri> uris = new ArrayList<>();

    ShadowMediaScannerConnection.scanFile(null, paths, mimeTypes, (p, uri) -> uris.add(uri));
    shadowOf(getMainLooper()).idle();

    assertThat(uris).containsExactly(null, null);
  }

  @Test
  public void scanFile_withSetUri_completesWithIt() {
    Uri set = Uri.parse("content://media/external/images/media/42");
    ShadowMediaScannerConnection.setScannedUri("a", set);
    ShadowMediaScannerConnection.setScannedUri("b", null);
    List<Uri> uris = new ArrayList<>();

    ShadowMediaScannerConnection.scanFile(null, paths, mimeTypes, (p, uri) -> uris.add(uri));
    shadowOf(getMainLooper()).idle();

    assertThat(uris).containsExactly(set, null).inOrder();
  }

  private static Context context() {
    return ApplicationProvider.getApplicationContext();
  }

  private static File newExternalFile(String directory, String name) throws IOException {
    File dir = new File(Environment.getExternalStorageDirectory(), directory);
    dir.mkdirs();
    File file = new File(dir, name);
    Files.write(file.toPath(), new byte[] {1, 2, 3});
    return file;
  }
}
