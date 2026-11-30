package org.robolectric.fakes;

import static com.google.common.base.Preconditions.checkState;
import static java.util.Objects.requireNonNull;
import static org.robolectric.fakes.MediaUriMatcher.AUDIO_ALBUMART;
import static org.robolectric.fakes.MediaUriMatcher.AUDIO_ALBUMART_FILE_ID;
import static org.robolectric.fakes.MediaUriMatcher.AUDIO_ALBUMART_ID;
import static org.robolectric.fakes.MediaUriMatcher.AUDIO_GENRES;
import static org.robolectric.fakes.MediaUriMatcher.AUDIO_GENRES_ID;
import static org.robolectric.fakes.MediaUriMatcher.AUDIO_GENRES_ID_MEMBERS;
import static org.robolectric.fakes.MediaUriMatcher.AUDIO_MEDIA;
import static org.robolectric.fakes.MediaUriMatcher.AUDIO_MEDIA_ID;
import static org.robolectric.fakes.MediaUriMatcher.AUDIO_MEDIA_ID_GENRES;
import static org.robolectric.fakes.MediaUriMatcher.AUDIO_MEDIA_ID_GENRES_ID;
import static org.robolectric.fakes.MediaUriMatcher.AUDIO_PLAYLISTS;
import static org.robolectric.fakes.MediaUriMatcher.AUDIO_PLAYLISTS_ID;
import static org.robolectric.fakes.MediaUriMatcher.AUDIO_PLAYLISTS_ID_MEMBERS;
import static org.robolectric.fakes.MediaUriMatcher.AUDIO_PLAYLISTS_ID_MEMBERS_ID;
import static org.robolectric.fakes.MediaUriMatcher.DOWNLOADS;
import static org.robolectric.fakes.MediaUriMatcher.DOWNLOADS_ID;
import static org.robolectric.fakes.MediaUriMatcher.FILES_ID;
import static org.robolectric.fakes.MediaUriMatcher.IMAGES_MEDIA;
import static org.robolectric.fakes.MediaUriMatcher.IMAGES_MEDIA_ID;
import static org.robolectric.fakes.MediaUriMatcher.IMAGES_THUMBNAILS;
import static org.robolectric.fakes.MediaUriMatcher.IMAGES_THUMBNAILS_ID;
import static org.robolectric.fakes.MediaUriMatcher.VIDEO_MEDIA;
import static org.robolectric.fakes.MediaUriMatcher.VIDEO_MEDIA_ID;
import static org.robolectric.fakes.MediaUriMatcher.VIDEO_THUMBNAILS;
import static org.robolectric.fakes.MediaUriMatcher.VIDEO_THUMBNAILS_ID;

import android.content.ClipDescription;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Intent;
import android.content.UriMatcher;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteQueryBuilder;
import android.net.Uri;
import android.os.Build.VERSION_CODES;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.UserHandle;
import android.provider.MediaStore;
import android.provider.MediaStore.Audio;
import android.provider.MediaStore.Downloads;
import android.provider.MediaStore.Files.FileColumns;
import android.provider.MediaStore.Images;
import android.provider.MediaStore.MediaColumns;
import android.provider.MediaStore.Video;
import android.text.TextUtils;
import android.util.Log;
import android.webkit.MimeTypeMap;
import com.google.common.base.Preconditions;
import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import com.google.common.collect.ImmutableSet;
import com.google.common.io.Files;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Paths;
import java.text.Collator;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;

/**
 * A fake implementation of the content provider in MediaStore. The provider is functional and can
 * be used to populate the android media store in tests.
 *
 * <p>It currently is a very simplistic implementation compared to the real <a
 * href="https://cs.android.com/android/platform/superproject/main/+/main:packages/providers/MediaProvider/src/com/android/providers/media/MediaProvider.java">MediaProvider</a>
 *
 * <p>Among other limitations, it:
 *
 * <ul>
 *   <li>Only supports media content queries
 *   <li>Only supports single external storage volume
 *   <li>Does not support monitoring for file system changes
 *   <li>Only supports single user
 * </ul>
 */
public final class FakeMediaProvider extends ContentProvider {

  private static final String TABLE_NAME = "files";

  private Supplier<SQLiteDatabase> dbSupplier;

  private final Random displayNameRandom = new Random();
  private final MediaUriMatcher uriMatcher = new MediaUriMatcher(MediaStore.AUTHORITY);
  private final AtomicBoolean initialized = new AtomicBoolean();
  private static final String TAG = "FakeMediaProvider";

  @Override
  public boolean onCreate() {
    // currently only Q and above is supported
    Preconditions.checkArgument(RuntimeEnvironment.getApiLevel() >= VERSION_CODES.Q);
    // lazily create the database to avoid the performance hit of loading native sqlite for tests
    // that do not need it
    dbSupplier =
        Suppliers.memoize(() -> {
          SQLiteDatabase db = SQLiteDatabase.create(null);
          db.execSQL(createTableStatement());
          initialized.set(true);
          return db;
        });

    return true;
  }

  @Override
  public Cursor query(
      Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
    return query(uri, projection, selection, selectionArgs, sortOrder, null);
  }

  @Override
  public Cursor query(
      Uri uri,
      String[] projection,
      String selection,
      String[] selectionArgs,
      String sortOrder,
      CancellationSignal cancellationSignal) {
    Bundle queryArgs = new Bundle();
    queryArgs.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection);
    queryArgs.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, selectionArgs);
    queryArgs.putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, sortOrder);
    return query(uri, projection, queryArgs, cancellationSignal);
  }

  @Override
  public Cursor query(
      Uri uri, String[] projection, Bundle queryArgs, CancellationSignal cancellationSignal) {
    requireNonNull(uri);
    if (queryArgs == null) {
      queryArgs = new Bundle();
    }
    final SQLiteQueryBuilder qb = new SQLiteQueryBuilder();

    qb.setTables(TABLE_NAME);

    int uriType = uriMatcher.matchUri(uri);
    switch (uriType) {
      case AUDIO_MEDIA_ID:
      case VIDEO_MEDIA_ID:
      case IMAGES_MEDIA_ID:
      case AUDIO_ALBUMART_ID:
      case VIDEO_THUMBNAILS_ID:
      case IMAGES_THUMBNAILS_ID:
      case AUDIO_PLAYLISTS_ID:
      case FILES_ID:
      case DOWNLOADS_ID:
        qb.appendWhere(MediaStore.MediaColumns._ID + "=" + uri.getLastPathSegment());
        break;
      default:
        break;
    }
    resolveSortOrder(queryArgs);
    resolveLimit(queryArgs);
    // Modified version of android.providers.media.util.SQLiteQueryBuilder#query
    String selection = queryArgs.getString(ContentResolver.QUERY_ARG_SQL_SELECTION);
    String[] selectionArgs = queryArgs.getStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS);
    String groupBy = queryArgs.getString(ContentResolver.QUERY_ARG_SQL_GROUP_BY);
    String having = queryArgs.getString(ContentResolver.QUERY_ARG_SQL_HAVING);
    String sortOrder = queryArgs.getString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER);
    String limit = queryArgs.getString(ContentResolver.QUERY_ARG_SQL_LIMIT);
    Cursor cursor =
        qb.query(
            dbSupplier.get(),
            projection,
            selection,
            selectionArgs,
            groupBy,
            having,
            sortOrder,
            limit,
            cancellationSignal);
    cursor.setNotificationUri(getContext().getContentResolver(), uri);
    return cursor;
  }

  private static void resolveSortOrder(Bundle queryArgs) {
    // Modified version of ContentResolver#createSqlSortClause
    if (queryArgs.containsKey(ContentResolver.QUERY_ARG_SQL_SORT_ORDER)) {
      return;
    }
    if (!queryArgs.containsKey(ContentResolver.QUERY_ARG_SORT_COLUMNS)) {
      return;
    }
    String[] columns = queryArgs.getStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS);
    if (columns.length == 0) {
      return;
    }
    String query = TextUtils.join(", ", columns);
    int collation = queryArgs.getInt(ContentResolver.QUERY_ARG_SORT_COLLATION, Collator.IDENTICAL);
    if (collation == Collator.PRIMARY || collation == Collator.SECONDARY) {
      query += " COLLATE NOCASE";
    }

    int sortDir = queryArgs.getInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, Integer.MIN_VALUE);
    if (sortDir != Integer.MIN_VALUE) {
      switch (sortDir) {
        case ContentResolver.QUERY_SORT_DIRECTION_ASCENDING:
          query += " ASC";
          break;
        case ContentResolver.QUERY_SORT_DIRECTION_DESCENDING:
          query += " DESC";
          break;
        default:
          throw new IllegalArgumentException(
              "Unsupported sort direction value."
                  + " See ContentResolver documentation for details.");
      }
    }
    queryArgs.putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, query);
  }

  private static void resolveLimit(Bundle queryArgs) {
    // Modified version of com.android.providers.media.util.DatabaseUtils#resolveLimit
    if (queryArgs.containsKey(ContentResolver.QUERY_ARG_SQL_LIMIT)) {
      return;
    }
    final int limit = queryArgs.getInt(ContentResolver.QUERY_ARG_LIMIT, Integer.MIN_VALUE);
    if (limit != Integer.MIN_VALUE) {
      String limitString = Integer.toString(limit);
      final int offset = queryArgs.getInt(ContentResolver.QUERY_ARG_OFFSET, Integer.MIN_VALUE);
      if (offset != Integer.MIN_VALUE) {
        limitString += " OFFSET " + offset;
      }
      queryArgs.putString(ContentResolver.QUERY_ARG_SQL_LIMIT, limitString);
    }
  }

  @Override
  public String getType(Uri uri) {
    // copy of MediaProvider#getType

    final int match = uriMatcher.matchUri(uri);
    switch (match) {
      case IMAGES_MEDIA_ID:
      case AUDIO_MEDIA_ID:
      case AUDIO_PLAYLISTS_ID:
      case AUDIO_PLAYLISTS_ID_MEMBERS_ID:
      case VIDEO_MEDIA_ID:
      case DOWNLOADS_ID:
      case FILES_ID:
        return queryForType(uri);

      case IMAGES_MEDIA:
      case IMAGES_THUMBNAILS:
        return Images.Media.CONTENT_TYPE;

      case AUDIO_ALBUMART_ID:
      case AUDIO_ALBUMART_FILE_ID:
      case IMAGES_THUMBNAILS_ID:
      case VIDEO_THUMBNAILS_ID:
        return "image/jpeg";

      case AUDIO_MEDIA:
      case AUDIO_GENRES_ID_MEMBERS:
      case AUDIO_PLAYLISTS_ID_MEMBERS:
        return Audio.Media.CONTENT_TYPE;

      case AUDIO_GENRES:
      case AUDIO_MEDIA_ID_GENRES:
        return Audio.Genres.CONTENT_TYPE;
      case AUDIO_GENRES_ID:
      case AUDIO_MEDIA_ID_GENRES_ID:
        return Audio.Genres.ENTRY_CONTENT_TYPE;
      case AUDIO_PLAYLISTS:
        return Audio.Playlists.CONTENT_TYPE;

      case VIDEO_MEDIA:
        return Video.Media.CONTENT_TYPE;
      case DOWNLOADS:
        return Downloads.CONTENT_TYPE;
      default:
        throw new IllegalStateException("Unknown URI : " + uri);
    }
  }

  private String queryForType(Uri url) {
    try (Cursor cursor =
        queryForSingleItem(url, new String[] {MediaColumns.MIME_TYPE}, null, null)) {
      return cursor.getString(0);
    }
  }

  private Cursor queryForSingleItem(
      Uri uri, String[] projection, String selection, String[] selectionArgs) {
    Cursor c = query(uri, projection, selection, selectionArgs, null);
    if (c == null) {
      throw new IllegalArgumentException("Failed to find single item for uri " + uri);
    }
    if (c.getCount() != 1 || !c.moveToFirst()) {
      c.close();
      throw new IllegalArgumentException("Failed to find single item for uri " + uri);
    }
    return c;
  }

  /**
   * Handles {@code MediaStore}'s {@code scan_file} call, which {@code MediaScannerConnection} and
   * {@code MediaStore.scanFile} use, as the media provider does: adds the file at the given path to
   * the media table, or updates its row if it was scanned before, and returns the row's {@link Uri}
   * in its collection (images, video, audio, playlists, or else files) in {@link
   * Intent#EXTRA_STREAM}. A file that does not exist is removed from the table and returns a null
   * {@link Uri}. Paths are stored canonical, as on a device. The path is the call's argument, or a
   * file {@link Uri} in the extras' {@link Intent#EXTRA_STREAM}.
   */
  @Override
  public Bundle call(String method, @Nullable String arg, @Nullable Bundle extras) {
    if (!MediaStore.SCAN_FILE_CALL.equals(method)) {
      return super.call(method, arg, extras);
    }
    String path = arg;
    if (path == null && extras != null) {
      Uri fileUri = extras.getParcelable(Intent.EXTRA_STREAM);
      path = fileUri != null ? fileUri.getPath() : null;
    }
    Bundle result = new Bundle();
    result.putParcelable(Intent.EXTRA_STREAM, path == null ? null : scanFile(new File(path)));
    return result;
  }

  @Nullable
  private Uri scanFile(File scanned) {
    File file;
    try {
      file = scanned.getCanonicalFile();
    } catch (IOException e) {
      return null;
    }
    String path = file.getPath();
    SQLiteDatabase db = dbSupplier.get();
    String[] whereArgs = new String[] {path};
    if (!file.exists()) {
      db.delete(TABLE_NAME, MediaColumns.DATA + "=?", whereArgs);
      return null;
    }
    String displayName = file.getName();
    String mimeType =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(Files.getFileExtension(displayName));
    ContentValues values = new ContentValues();
    values.put(MediaColumns.SIZE, file.length());
    values.put(MediaColumns.DATE_MODIFIED, file.lastModified() / 1000);
    try (Cursor existing =
        db.query(
            TABLE_NAME,
            new String[] {MediaColumns._ID, MediaColumns.MIME_TYPE},
            MediaColumns.DATA + "=?",
            whereArgs,
            null,
            null,
            null)) {
      if (existing.moveToFirst()) {
        long id = existing.getLong(0);
        db.update(TABLE_NAME, values, MediaColumns._ID + "=" + id, null);
        return collectionUri(existing.getString(1), id);
      }
    }
    values.put(MediaColumns.DATA, path);
    values.put(MediaColumns.DISPLAY_NAME, displayName);
    values.put(MediaColumns.TITLE, Files.getNameWithoutExtension(displayName));
    values.put(MediaColumns.MIME_TYPE, mimeType);
    values.put(FileColumns.MEDIA_TYPE, mediaType(mimeType));
    values.put(MediaColumns.DATE_ADDED, System.currentTimeMillis() / 1000);
    values.put(MediaColumns.IS_PENDING, false);
    File parent = file.getParentFile();
    if (parent != null) {
      values.put(MediaColumns.BUCKET_DISPLAY_NAME, parent.getName());
      String root;
      try {
        root = Environment.getExternalStorageDirectory().getCanonicalPath();
      } catch (IOException e) {
        root = Environment.getExternalStorageDirectory().getAbsolutePath();
      }
      String parentPath = parent.getPath();
      if (parentPath.startsWith(root + File.separator)) {
        values.put(MediaColumns.RELATIVE_PATH, parentPath.substring(root.length() + 1) + "/");
      }
    }
    long rowId = db.insert(TABLE_NAME, null, values);
    return rowId > 0 ? collectionUri(mimeType, rowId) : null;
  }

  /** The media type the media provider gives a file of this MIME type. */
  private static int mediaType(@Nullable String mimeType) {
    if (mimeType == null) {
      return FileColumns.MEDIA_TYPE_NONE;
    } else if (isPlaylistMimeType(mimeType)) {
      return FileColumns.MEDIA_TYPE_PLAYLIST;
    } else if (mimeType.startsWith("audio/")) {
      return FileColumns.MEDIA_TYPE_AUDIO;
    } else if (mimeType.startsWith("video/")) {
      return FileColumns.MEDIA_TYPE_VIDEO;
    } else if (mimeType.startsWith("image/")) {
      return FileColumns.MEDIA_TYPE_IMAGE;
    }
    return FileColumns.MEDIA_TYPE_NONE;
  }

  /** The row's {@link Uri} in its media type's collection, as a scan returns it. */
  private static Uri collectionUri(@Nullable String mimeType, long id) {
    Uri collection;
    switch (mediaType(mimeType)) {
      case FileColumns.MEDIA_TYPE_PLAYLIST:
        collection = MediaStore.Audio.Playlists.getContentUri(MediaStore.VOLUME_EXTERNAL);
        break;
      case FileColumns.MEDIA_TYPE_AUDIO:
        collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL);
        break;
      case FileColumns.MEDIA_TYPE_VIDEO:
        collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL);
        break;
      case FileColumns.MEDIA_TYPE_IMAGE:
        collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL);
        break;
      default:
        collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL);
        break;
    }
    return ContentUris.withAppendedId(collection, id);
  }

  private static boolean isPlaylistMimeType(String mimeType) {
    switch (mimeType) {
      case "application/vnd.apple.mpegurl":
      case "application/vnd.ms-wpl":
      case "application/x-extension-smpl":
      case "application/x-mpegurl":
      case "audio/mpegurl":
      case "audio/x-mpegurl":
      case "audio/x-scpls":
        return true;
      default:
        return false;
    }
  }

  @Override
  public Uri insert(Uri uri, ContentValues originalValues) {
    ContentValues values = new ContentValues(requireNonNull(originalValues));

    final int match = uriMatcher.matchUri(uri);
    checkState(match != UriMatcher.NO_MATCH, "Unrecognized uri %s", uri.toString());

    if (match == AUDIO_PLAYLISTS_ID || match == AUDIO_PLAYLISTS_ID_MEMBERS) {
      // playlist support is deprecated in android, but there are still tests
      // that rely on insert at least not crashing
      Log.w(TAG, "Ignoring insert of unsupported playlist members");
      return null;
    }

    // Give the record reasonable defaults when missing
    String displayName = values.getAsString(MediaColumns.DISPLAY_NAME);
    String mimeType = values.getAsString(MediaColumns.MIME_TYPE);
    // assume mp4 by default
    String currentDisplayExtension = displayName != null ? Files.getFileExtension(displayName) : "";
    if (TextUtils.isEmpty(currentDisplayExtension)
        && TextUtils.isEmpty(mimeType)
        && !TextUtils.isEmpty(displayName)) {
      throw new IllegalArgumentException("Could not determine mime type ");
    }
    if (TextUtils.isEmpty(displayName)) {
      // Real media provider uses System.currentTimeMillis() as default name
      // This could be problematic for Robolectric where clock is fixed, so just use
      // a random number.
      displayName = String.valueOf(displayNameRandom.nextInt());
      values.put(MediaColumns.DISPLAY_NAME, displayName);
    }
    if (TextUtils.isEmpty(mimeType)) {
      if (TextUtils.isEmpty(currentDisplayExtension)) {
        mimeType = getDefaultMimeTypeFromUri(match);
      } else {
        // try to guess from extension
        mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(currentDisplayExtension);
        if (TextUtils.isEmpty(mimeType)) {
          throw new IllegalArgumentException("Could not guess mimeType from name " + displayName);
        }
      }
      values.put(MediaColumns.MIME_TYPE, mimeType);
    }
    validateMimeType(match, mimeType);

    // Check that the current given extension matches the mime type.
    // and if it doesn't, append the correct extension to the display name
    // The logic flows this way to handle mime types like image/jpeg that have multiple valid
    // extensions
    String mimeTypeFromExtension =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(currentDisplayExtension);
    if (mimeTypeFromExtension == null || !mimeTypeFromExtension.equals(mimeType)) {
      String extensionFromMime = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType);
      if (extensionFromMime == null) {
        throw new IllegalArgumentException("Unsupported MIME type " + mimeType);
      }
      displayName += "." + extensionFromMime;
      values.put(MediaColumns.DISPLAY_NAME, displayName);
    }

    // Use default directories when missing
    String relativePath = values.getAsString(MediaColumns.RELATIVE_PATH);
    if (TextUtils.isEmpty(relativePath)) {
      relativePath = getDefaultRelativePath(match);
      values.put(MediaColumns.RELATIVE_PATH, relativePath + "/");
    } else {
      // TODO: support other types
      validateRelativePath(mimeType, relativePath);
    }

    validateRelativePath(relativePath, values.getAsString(MediaColumns.RELATIVE_PATH));
    values.put(MediaStore.MediaColumns.DATE_ADDED, System.currentTimeMillis() / 1000);
    values.put(MediaColumns.BUCKET_DISPLAY_NAME, relativePath.split("/", 0)[0]);

    String baseFileName = Files.getNameWithoutExtension(displayName);
    if (TextUtils.isEmpty(values.getAsString(MediaColumns.TITLE))) {
      // default to display name if not set
      values.put(MediaColumns.TITLE, baseFileName);
    }
    values.remove(FileColumns.MEDIA_TYPE);
    if (!values.containsKey(MediaColumns.IS_PENDING)) {
      values.put(MediaColumns.IS_PENDING, false);
    }
    String dataPath =
        Paths.get(
                Environment.getExternalStorageDirectory().toString(),
                relativePath,
                makeUniqueFileName(baseFileName, Files.getFileExtension(displayName)))
            .toAbsolutePath()
            .toString();
    if (values.containsKey(MediaColumns.DATA)) {
      // technically this is only rejected on SDKs >= 34 but lets just forbid it everywhere
      throw new IllegalArgumentException("Mutation of _data is not allowed");
    }
    values.put(MediaColumns.DATA, dataPath);

    long rowId = dbSupplier.get().insert(TABLE_NAME, null, values);
    return rowId > 0 ? ContentUris.withAppendedId(uri, rowId) : null;
  }

  // guard against two entries with same displayname and relative path being inserted by adding a
  // random number to each entry
  private String makeUniqueFileName(String baseName, String ext) {
    return String.format("%s-%d.%s", baseName, displayNameRandom.nextInt(), ext);
  }

  private String getDefaultRelativePath(int match) {
    switch (match) {
      case AUDIO_MEDIA:
      case AUDIO_MEDIA_ID:
      case AUDIO_PLAYLISTS:
      case AUDIO_PLAYLISTS_ID:
        return Environment.DIRECTORY_MUSIC;
      case VIDEO_MEDIA:
      case VIDEO_MEDIA_ID:
        return Environment.DIRECTORY_MOVIES;
      case IMAGES_MEDIA:
      case IMAGES_MEDIA_ID:
      case AUDIO_ALBUMART:
      case AUDIO_ALBUMART_ID:
      case VIDEO_THUMBNAILS:
      case VIDEO_THUMBNAILS_ID:
      case IMAGES_THUMBNAILS:
      case IMAGES_THUMBNAILS_ID:
        return Environment.DIRECTORY_PICTURES;
      case DOWNLOADS:
      case DOWNLOADS_ID:
      default:
        return Environment.DIRECTORY_DOWNLOADS;
    }
  }

  private String getDefaultMimeTypeFromUri(int match) {
    // stripped copy of MediaProvider#ensureFileColumns
    switch (match) {
      case AUDIO_MEDIA:
      case AUDIO_MEDIA_ID:
        return "audio/mpeg";
      case VIDEO_MEDIA:
      case VIDEO_MEDIA_ID:
        return "video/mp4";
      case IMAGES_MEDIA:
      case IMAGES_MEDIA_ID:
      case AUDIO_ALBUMART:
      case AUDIO_ALBUMART_ID:
      case VIDEO_THUMBNAILS:
      case VIDEO_THUMBNAILS_ID:
      case IMAGES_THUMBNAILS:
      case IMAGES_THUMBNAILS_ID:
        return "image/jpeg";
      case AUDIO_PLAYLISTS:
      case AUDIO_PLAYLISTS_ID:
        return "audio/mpegurl";
      default:
        return ClipDescription.MIMETYPE_UNKNOWN;
    }
  }

  private void validateMimeType(int match, String mimeType) {
    if (match == AUDIO_MEDIA && !mimeType.startsWith("audio")) {
      throw new IllegalArgumentException("Invalid mimeType for uri " + mimeType + " " + match);
    } else if (match == VIDEO_MEDIA && !mimeType.startsWith("video")) {
      throw new IllegalArgumentException("Invalid mimeType for uri " + mimeType + " " + match);
    } else if (match == IMAGES_MEDIA && !mimeType.startsWith("image")) {
      throw new IllegalArgumentException("Invalid mimeType for uri " + mimeType + " " + match);
    }
  }

  private void validateRelativePath(String mimeType, String relativePath) {
    if (mimeType.startsWith("video")) {
      String primaryDir = relativePath.split("/", 0)[0];
      ImmutableSet<String> allowedPaths = ImmutableSet.of("DCIM", "Movies", "Pictures");
      if (!allowedPaths.contains(primaryDir)) {
        throw new IllegalArgumentException(
            String.format(
                "Primary directory %s not allowed for content://media/external/video/media; allowed"
                    + " directories are %s",
                primaryDir, allowedPaths));
      }
    }
  }

  @Override
  public int delete(Uri uri, String selection, String[] selectionArgs) {
    // TODO: also delete the associated file
    SQLiteQueryBuilder qb = new SQLiteQueryBuilder();

    qb.setTables(TABLE_NAME);

    selection =
        selection == null
            ? MediaStore.MediaColumns._ID + " = ?"
            : selection + " AND " + MediaStore.MediaColumns._ID + " = ?";
    selectionArgs =
        selectionArgs == null
            ? new String[] {uri.getLastPathSegment()}
            : appendSelectionArgs(selectionArgs, uri.getLastPathSegment());

    int count = 0;
    try (Cursor cursor =
        qb.query(
            dbSupplier.get(),
            new String[] {MediaStore.MediaColumns._ID},
            selection,
            selectionArgs,
            /* groupBy= */ null,
            /* having= */ null,
            /* sortOrder= */ null)) {
      while (cursor != null && cursor.moveToNext()) {
        long mediaStoreId = cursor.getLong(/* columnIndex= */ 0);

        count +=
            qb.delete(
                dbSupplier.get(),
                MediaStore.MediaColumns._ID + " = ?",
                new String[] {String.valueOf(mediaStoreId)});
      }
    }

    // real Android will just throw SecurityException if it doesn't recognize the id.
    // so just do that
    if (count <= 0) {
      throw new SecurityException("Could not find entries " + uri);
    }
    return count;
  }

  private static String[] appendSelectionArgs(String[] originalArgs, String additionalArgs) {
    int length = originalArgs.length + 1;
    String[] result = Arrays.copyOf(originalArgs, length);
    result[length - 1] = additionalArgs;
    return result;
  }

  @Override
  public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
    selection =
        selection == null
            ? MediaStore.MediaColumns._ID + " = ?"
            : selection + " AND " + MediaStore.MediaColumns._ID + " = ?";
    selectionArgs =
        selectionArgs == null
            ? new String[] {uri.getLastPathSegment()}
            : appendSelectionArgs(selectionArgs, uri.getLastPathSegment());

    return dbSupplier.get().update(TABLE_NAME, values, selection, selectionArgs);
  }

  @Override
  public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
    try (Cursor cursor =
        query(
            uri,
            /* projection= */ new String[] {
              MediaColumns.DATA,
            },
            /* selection= */ null,
            /* selectionArgs= */ null,
            /* sortOrder= */ null)) {
      if (cursor.getCount() == 1 && cursor.moveToFirst()) {
        String data = cursor.getString(0);
        File file = new File(data);
        if (!file.exists()) {
          if (!mode.contains("w")) {
            throw new FileNotFoundException(
                "File does not exist and mode is not write: " + file.getPath() + " " + mode);
          }
          file.getParentFile().mkdirs();
          try {
            // On real MediaProvider, the behavior for opening a non-existing file to write is to
            // proactively create a new one as opposed to throwing exception.
            file.createNewFile();
          } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
          }
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode));
      }
    }
    throw new FileNotFoundException("Can't find file for uri: " + uri);
  }

  private static String createTableStatement() {
    // copy of MediaProvider's DatabaseHelper#createLatestSchema
    return "CREATE TABLE files (_id INTEGER PRIMARY KEY AUTOINCREMENT,"
        + "_data TEXT UNIQUE COLLATE NOCASE,_size INTEGER,format INTEGER,parent INTEGER,"
        + "date_added INTEGER,date_modified INTEGER,mime_type TEXT,title TEXT,"
        + "description TEXT,_display_name TEXT,picasa_id TEXT,orientation INTEGER,"
        + "latitude DOUBLE,longitude DOUBLE,datetaken INTEGER,mini_thumb_magic INTEGER,"
        + "bucket_id TEXT,bucket_display_name TEXT,isprivate INTEGER,title_key TEXT,"
        + "artist_id INTEGER,album_id INTEGER,composer TEXT,track INTEGER,"
        + "year INTEGER CHECK(year!=0),is_ringtone INTEGER,is_music INTEGER,"
        + "is_alarm INTEGER,is_notification INTEGER,is_podcast INTEGER,album_artist TEXT,"
        + "duration INTEGER,bookmark INTEGER,artist TEXT,album TEXT,resolution TEXT,"
        + "tags TEXT,category TEXT,language TEXT,mini_thumb_data TEXT,name TEXT,"
        + "media_type INTEGER,old_id INTEGER,is_drm INTEGER,"
        + "width INTEGER, height INTEGER, title_resource_uri TEXT,"
        + "owner_package_name TEXT DEFAULT NULL,"
        + "color_standard INTEGER, color_transfer INTEGER, color_range INTEGER,"
        + "_hash BLOB DEFAULT NULL, is_pending INTEGER DEFAULT 0,"
        + "is_download INTEGER DEFAULT 0, download_uri TEXT DEFAULT NULL,"
        + "referer_uri TEXT DEFAULT NULL, is_audiobook INTEGER DEFAULT 0,"
        + "date_expires INTEGER DEFAULT NULL,is_trashed INTEGER DEFAULT 0,"
        + "group_id INTEGER DEFAULT NULL,primary_directory TEXT DEFAULT NULL,"
        + "secondary_directory TEXT DEFAULT NULL,document_id TEXT DEFAULT NULL,"
        + "instance_id TEXT DEFAULT NULL,original_document_id TEXT DEFAULT NULL,"
        + "relative_path TEXT DEFAULT NULL,volume_name TEXT DEFAULT NULL,"
        + "artist_key TEXT DEFAULT NULL,album_key TEXT DEFAULT NULL,"
        + "genre TEXT DEFAULT NULL,genre_key TEXT DEFAULT NULL,genre_id INTEGER,"
        + "author TEXT DEFAULT NULL, bitrate INTEGER DEFAULT NULL,"
        + "capture_framerate REAL DEFAULT NULL, cd_track_number TEXT DEFAULT NULL,"
        + "compilation INTEGER DEFAULT NULL, disc_number TEXT DEFAULT NULL,"
        + "is_favorite INTEGER DEFAULT 0, num_tracks INTEGER DEFAULT NULL,"
        + "writer TEXT DEFAULT NULL, exposure_time TEXT DEFAULT NULL,"
        + "f_number TEXT DEFAULT NULL, iso INTEGER DEFAULT NULL,"
        + "scene_capture_type INTEGER DEFAULT NULL, generation_added INTEGER DEFAULT 0,"
        + "generation_modified INTEGER DEFAULT 0, xmp BLOB DEFAULT NULL,"
        + "_transcode_status INTEGER DEFAULT 0, _video_codec_type TEXT DEFAULT NULL,"
        + "_modifier INTEGER DEFAULT 0, is_recording INTEGER DEFAULT 0,"
        + "redacted_uri_id TEXT DEFAULT NULL, _user_id INTEGER DEFAULT "
        + UserHandle.myUserId()
        + ", _special_format INTEGER DEFAULT NULL,"
        + "oem_metadata BLOB DEFAULT NULL,"
        + "inferred_media_date INTEGER,"
        + "bits_per_sample INTEGER DEFAULT NULL, samplerate INTEGER DEFAULT NULL,"
        + "inferred_date INTEGER,"
        // in real mediaprovider thumbnail metadata is stored in a separate table
        // that adds a lot of complexity, so just add some common fields to this 'files' table
        + "kind INTEGER,"
        + "image_id INTEGER"
        + ")";
  }

  @Override
  public void shutdown() {
    if (initialized.get()) {
      dbSupplier.get().close();
    }
  }
}
