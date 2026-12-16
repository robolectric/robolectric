package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.Q;
import static android.os.Looper.getMainLooper;
import static com.google.common.truth.Truth.assertThat;
import static java.util.concurrent.TimeUnit.SECONDS;

import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.MediaStore.Files.FileColumns;
import android.provider.MediaStore.MediaColumns;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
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
    MediaScannerConnection.scanFile(context(), paths, mimeTypes, null);

    assertThat(ShadowMediaScannerConnection.getSavedPaths()).containsExactlyElementsIn(paths);
    assertThat(ShadowMediaScannerConnection.getSavedMimeTypes())
        .containsExactlyElementsIn(mimeTypes);
  }

  @Test
  public void scanFile_nullParameters_shouldContainsSamePaths() {
    int pathsSize = ShadowMediaScannerConnection.getSavedPaths().size();
    int mimeTypesSize = ShadowMediaScannerConnection.getSavedMimeTypes().size();

    MediaScannerConnection.scanFile(context(), null, null, null);

    assertThat(ShadowMediaScannerConnection.getSavedPaths()).hasSize(pathsSize);
    assertThat(ShadowMediaScannerConnection.getSavedMimeTypes()).hasSize(mimeTypesSize);
  }

  @Test
  @Config(minSdk = Q)
  public void scanFile_scansTheFileIntoMediaStore() throws Exception {
    File file = newExternalFile("Pictures", "photo.jpg");

    List<Uri> uris = scan(file.getPath());

    assertThat(uris).hasSize(1);
    Uri uri = uris.get(0);
    assertThat(uri.toString())
        .startsWith(MediaStore.Images.Media.EXTERNAL_CONTENT_URI.toString() + "/");
    try (Cursor cursor =
        context()
            .getContentResolver()
            .query(
                uri,
                new String[] {
                  MediaColumns.DATA,
                  MediaColumns.DISPLAY_NAME,
                  MediaColumns.MIME_TYPE,
                  FileColumns.MEDIA_TYPE,
                  MediaColumns.SIZE
                },
                null,
                null,
                null)) {
      assertThat(cursor.moveToFirst()).isTrue();
      assertThat(cursor.getString(0)).isEqualTo(file.getCanonicalPath());
      assertThat(cursor.getString(1)).isEqualTo("photo.jpg");
      assertThat(cursor.getString(2)).isEqualTo("image/jpeg");
      assertThat(cursor.getInt(3)).isEqualTo(FileColumns.MEDIA_TYPE_IMAGE);
      assertThat(cursor.getLong(4)).isEqualTo(3);
    }
  }

  @Test
  @Config(minSdk = Q)
  public void scanFile_uriIsInTheCollectionOfTheFilesType() throws Exception {
    List<Uri> uris =
        scan(
            newExternalFile("Movies", "clip.mp4").getPath(),
            newExternalFile("Music", "song.mp3").getPath(),
            newExternalFile("Download", "report.pdf").getPath());

    assertThat(uris).hasSize(3);
    assertThat(uris.get(0).toString())
        .startsWith(MediaStore.Video.Media.EXTERNAL_CONTENT_URI.toString() + "/");
    assertThat(uris.get(1).toString())
        .startsWith(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI.toString() + "/");
    assertThat(uris.get(2).toString())
        .startsWith(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL).toString() + "/");
  }

  @Test
  @Config(minSdk = Q)
  public void scanFile_samePathTwice_sameRow() throws Exception {
    String path = newExternalFile("Download", "report.pdf").getPath();

    List<Uri> uris = scan(path, path);

    assertThat(uris).hasSize(2);
    assertThat(uris.get(0)).isEqualTo(uris.get(1));
  }

  @Test
  @Config(minSdk = Q)
  public void scanFile_pathsToTheSameFile_sameRow() throws Exception {
    File file = newExternalFile("Pictures", "photo.jpg");
    String indirect =
        new File(file.getParentFile(), "../Pictures/" + file.getName()).getAbsolutePath();

    List<Uri> uris = scan(file.getPath(), indirect);

    assertThat(uris).hasSize(2);
    assertThat(uris.get(0)).isEqualTo(uris.get(1));
  }

  @Test
  @Config(minSdk = Q)
  public void scanFile_noFile_completesWithNullAndRemovesItsRow() throws Exception {
    File file = newExternalFile("Pictures", "photo.jpg");
    Uri scanned = scan(file.getPath()).get(0);
    assertThat(file.delete()).isTrue();

    List<Uri> uris = scan(file.getPath());

    assertThat(uris).containsExactly((Uri) null);
    try (Cursor cursor =
        context()
            .getContentResolver()
            .query(scanned, new String[] {MediaColumns._ID}, null, null)) {
      assertThat(cursor.getCount()).isEqualTo(0);
    }
  }

  @Test
  @Config(minSdk = Q)
  public void scanFile_doesNotReuseTheRowOfAnInsertedItem() throws Exception {
    ContentValues values = new ContentValues();
    values.put(MediaColumns.DISPLAY_NAME, "inserted.jpg");
    Uri inserted =
        context().getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);

    List<Uri> uris = scan(newExternalFile("Pictures", "scanned.jpg").getPath());

    assertThat(ContentUris.parseId(uris.get(0))).isNotEqualTo(ContentUris.parseId(inserted));
  }

  @Test
  public void scanFile_callsBackOffTheMainThread() throws Exception {
    AtomicReference<Thread> callbackThread = new AtomicReference<>();
    CountDownLatch done = new CountDownLatch(1);

    MediaScannerConnection.scanFile(
        context(),
        new String[] {"a"},
        null,
        (p, uri) -> {
          callbackThread.set(Thread.currentThread());
          done.countDown();
        });

    assertThat(done.await(5, SECONDS)).isTrue();
    assertThat(callbackThread.get()).isNotEqualTo(getMainLooper().getThread());
  }

  @Test
  @Config(maxSdk = P)
  public void scanFile_withoutMediaProvider_completesWithNull() throws Exception {
    assertThat(scan(paths)).containsExactly(null, null);
  }

  /**
   * Scans {@code paths} and waits for the listener, which is called on a background thread as on a
   * device, returning the Uris it got in order.
   */
  private static List<Uri> scan(String... paths) throws InterruptedException {
    List<Uri> uris = Collections.synchronizedList(new ArrayList<>());
    CountDownLatch done = new CountDownLatch(paths.length);
    MediaScannerConnection.scanFile(
        context(),
        paths,
        null,
        (p, uri) -> {
          uris.add(uri);
          done.countDown();
        });
    assertThat(done.await(5, SECONDS)).isTrue();
    return new ArrayList<>(uris);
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
