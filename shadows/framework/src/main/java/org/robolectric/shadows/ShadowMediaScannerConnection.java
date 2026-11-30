package org.robolectric.shadows;

import android.content.ContentProvider;
import android.content.Context;
import android.content.Intent;
import android.media.MediaScannerConnection;
import android.media.MediaScannerConnection.OnScanCompletedListener;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import javax.annotation.concurrent.GuardedBy;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Resetter;
import org.robolectric.fakes.FakeMediaProvider;

/**
 * Shadow of {@link MediaScannerConnection}.
 *
 * <p>{@link MediaScannerConnection#scanFile(Context, String[], String[], OnScanCompletedListener)}
 * calls its listener back once per path on the main looper, with the {@link Uri} the scan gives.
 * Where Robolectric's {@link FakeMediaProvider} is installed (SDK 29+ by default), the file is
 * scanned into it as the media provider does, so the {@link Uri} is the file's row and the file
 * appears in {@code MediaStore} queries; otherwise the scan completes with null, as a failed scan
 * does on a device. A test can set the {@link Uri} a path completes with.
 */
@Implements(MediaScannerConnection.class)
public class ShadowMediaScannerConnection {
  private static final Object lock = new Object();

  @GuardedBy("lock")
  private static final Set<String> savedPaths = new HashSet<>();

  @GuardedBy("lock")
  private static final Set<String> savedMimeTypes = new HashSet<>();

  @GuardedBy("lock")
  private static final Map<String, Uri> scannedUris = new HashMap<>();

  @Implementation
  protected static void scanFile(
      Context context, String[] paths, String[] mimeTypes, OnScanCompletedListener callback) {
    synchronized (lock) {
      if (paths != null) {
        Collections.addAll(savedPaths, paths);
      }
      if (mimeTypes != null) {
        Collections.addAll(savedMimeTypes, mimeTypes);
      }
    }
    if (paths == null) {
      return;
    }
    // A device scans on a background thread and calls back once per path, with the file's
    // MediaStore Uri, or null if the scan failed. Here each path is scanned now and completes on
    // the main looper, so a test sees it when it idles.
    Handler handler = new Handler(Looper.getMainLooper());
    for (String path : paths) {
      Uri uri = scannedUriFor(path);
      if (callback != null) {
        handler.post(() -> callback.onScanCompleted(path, uri));
      }
    }
  }

  /**
   * The Uri {@code path} completes with: one a test set, or else its row in the installed {@link
   * FakeMediaProvider}, or else null.
   */
  @Nullable
  private static Uri scannedUriFor(String path) {
    synchronized (lock) {
      if (scannedUris.containsKey(path)) {
        return scannedUris.get(path);
      }
    }
    if (path == null) {
      return null;
    }
    ContentProvider provider =
        ShadowContentResolver.getProvider(MediaStore.Files.getContentUri("external"));
    if (!(provider instanceof FakeMediaProvider)) {
      return null;
    }
    Bundle result = provider.call(MediaStore.SCAN_FILE_CALL, path, null);
    return result == null ? null : result.getParcelable(Intent.EXTRA_STREAM);
  }

  /**
   * Sets the Uri that {@link OnScanCompletedListener#onScanCompleted} receives when {@code path} is
   * scanned, in place of the scan's own; set null to have it complete as a failed scan does on a
   * device.
   */
  public static void setScannedUri(String path, @Nullable Uri uri) {
    synchronized (lock) {
      scannedUris.put(path, uri);
    }
  }

  @Resetter
  public static void reset() {
    synchronized (lock) {
      savedPaths.clear();
      savedMimeTypes.clear();
      scannedUris.clear();
    }
  }

  /** Return the set of file paths scanned by scanFile() */
  public static Set<String> getSavedPaths() {
    synchronized (lock) {
      return new HashSet<>(savedPaths);
    }
  }

  /** Return the set of file mimeTypes scanned by scanFile() */
  public static Set<String> getSavedMimeTypes() {
    synchronized (lock) {
      return new HashSet<>(savedMimeTypes);
    }
  }
}
