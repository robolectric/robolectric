package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.R;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.content.ContentProvider;
import android.content.Context;
import android.content.Intent;
import android.media.MediaScannerConnection;
import android.media.MediaScannerConnection.OnScanCompletedListener;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import com.android.internal.os.BackgroundThread;
import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import javax.annotation.Nullable;
import javax.annotation.concurrent.GuardedBy;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Resetter;
import org.robolectric.fakes.FakeMediaProvider;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;
import org.robolectric.util.reflector.Static;

/**
 * Shadow of {@link MediaScannerConnection}.
 *
 * <p>{@link MediaScannerConnection#scanFile(Context, String[], String[], OnScanCompletedListener)}
 * records the paths and MIME types it is given. On R and later it then runs the framework's own
 * scan, which asks the media provider to scan each file on a background thread and calls the
 * listener there; with Robolectric's {@link FakeMediaProvider} the {@link Uri} is the file's row in
 * its collection, such as {@code images/media/N} for a photo, or null for a path with no file. On a
 * device before R the scan goes to {@code MediaScannerService}, which Robolectric does not run, so
 * here each path is scanned into the {@link FakeMediaProvider} if one is installed (SDK 29), and
 * otherwise completes with null as a failed scan does, again on a background thread.
 */
@Implements(MediaScannerConnection.class)
public class ShadowMediaScannerConnection {
  private static final Object lock = new Object();

  @GuardedBy("lock")
  private static final Set<String> savedPaths = new HashSet<>();

  @GuardedBy("lock")
  private static final Set<String> savedMimeTypes = new HashSet<>();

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
    if (RuntimeEnvironment.getApiLevel() >= R) {
      reflector(MediaScannerConnectionReflector.class)
          .scanFile(context, paths, mimeTypes, callback);
      return;
    }
    BackgroundThread.getHandler()
        .post(() -> {
          for (String path : paths) {
            Uri uri = scanPreR(path);
            if (callback != null) {
              callback.onScanCompleted(path, uri);
            }
          }
        });
  }

  /** Scans {@code path} into the installed {@link FakeMediaProvider}, or returns null. */
  @Nullable
  private static Uri scanPreR(@Nullable String path) {
    if (path == null) {
      return null;
    }
    ContentProvider provider =
        ShadowContentResolver.getProvider(MediaStore.Files.getContentUri("external"));
    if (!(provider instanceof FakeMediaProvider)) {
      return null;
    }
    String canonicalPath;
    try {
      canonicalPath = new File(path).getCanonicalPath();
    } catch (IOException e) {
      return null;
    }
    Bundle result = provider.call(MediaStore.SCAN_FILE_CALL, canonicalPath, null);
    return result == null ? null : result.getParcelable(Intent.EXTRA_STREAM);
  }

  @Resetter
  public static void reset() {
    synchronized (lock) {
      savedPaths.clear();
      savedMimeTypes.clear();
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

  @ForType(MediaScannerConnection.class)
  interface MediaScannerConnectionReflector {
    @Static
    @Direct
    void scanFile(
        Context context, String[] paths, String[] mimeTypes, OnScanCompletedListener callback);
  }
}
