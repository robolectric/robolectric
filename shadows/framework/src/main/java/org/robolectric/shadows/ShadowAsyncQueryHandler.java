package org.robolectric.shadows;

import static org.robolectric.util.reflector.Reflector.reflector;

import android.content.AsyncQueryHandler;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;

/**
 * Shadow of {@link android.content.AsyncQueryHandler}, which calls methods synchronously: each
 * {@code start*} call runs the operation and its {@code on*Complete} callback before returning.
 *
 * <p>On a device the operation runs on a worker thread and the callback is posted to the handler's
 * looper later. Set the system property {@code robolectric.useRealAsyncQueryHandler} to {@code
 * true} to run the framework's implementation instead; the callback then arrives when the handler's
 * looper is idled.
 */
@Implements(AsyncQueryHandler.class)
public class ShadowAsyncQueryHandler {

  @RealObject private AsyncQueryHandler asyncQueryHandler;

  private ContentResolver contentResolver;

  @Implementation
  protected void __constructor__(ContentResolver contentResolver) {
    this.contentResolver = contentResolver;
    if (useRealAsyncQueryHandler()) {
      Shadow.invokeConstructor(
          AsyncQueryHandler.class,
          asyncQueryHandler,
          ClassParameter.from(ContentResolver.class, contentResolver));
    }
  }

  private static boolean useRealAsyncQueryHandler() {
    return Boolean.getBoolean("robolectric.useRealAsyncQueryHandler");
  }

  private AsyncQueryHandlerReflector real() {
    return reflector(AsyncQueryHandlerReflector.class, asyncQueryHandler);
  }

  @Implementation
  protected void startDelete(
      int token, Object cookie, Uri uri, String selection, String[] selectionArgs) {
    if (useRealAsyncQueryHandler()) {
      real().startDelete(token, cookie, uri, selection, selectionArgs);
      return;
    }
    int rows = contentResolver.delete(uri, selection, selectionArgs);
    ReflectionHelpers.callInstanceMethod(
        asyncQueryHandler,
        "onDeleteComplete",
        new ClassParameter<>(int.class, token),
        new ClassParameter<>(Object.class, cookie),
        new ClassParameter<>(int.class, rows));
  }

  @Implementation
  protected void startInsert(int token, Object cookie, Uri uri, ContentValues initialValues) {
    if (useRealAsyncQueryHandler()) {
      real().startInsert(token, cookie, uri, initialValues);
      return;
    }
    Uri resultUri = contentResolver.insert(uri, initialValues);
    ReflectionHelpers.callInstanceMethod(
        asyncQueryHandler,
        "onInsertComplete",
        new ClassParameter<>(int.class, token),
        new ClassParameter<>(Object.class, cookie),
        new ClassParameter<>(Uri.class, resultUri));
  }

  @Implementation
  protected void startQuery(
      int token,
      Object cookie,
      Uri uri,
      String[] projection,
      String selection,
      String[] selectionArgs,
      String orderBy) {
    if (useRealAsyncQueryHandler()) {
      real().startQuery(token, cookie, uri, projection, selection, selectionArgs, orderBy);
      return;
    }
    Cursor cursor = contentResolver.query(uri, projection, selection, selectionArgs, orderBy);
    ReflectionHelpers.callInstanceMethod(
        asyncQueryHandler,
        "onQueryComplete",
        new ClassParameter<>(int.class, token),
        new ClassParameter<>(Object.class, cookie),
        new ClassParameter<>(Cursor.class, cursor));
  }

  @Implementation
  protected void startUpdate(
      int token,
      Object cookie,
      Uri uri,
      ContentValues values,
      String selection,
      String[] selectionArgs) {
    if (useRealAsyncQueryHandler()) {
      real().startUpdate(token, cookie, uri, values, selection, selectionArgs);
      return;
    }
    int rows = contentResolver.update(uri, values, selection, selectionArgs);
    ReflectionHelpers.callInstanceMethod(
        asyncQueryHandler,
        "onUpdateComplete",
        new ClassParameter<>(int.class, token),
        new ClassParameter<>(Object.class, cookie),
        new ClassParameter<>(int.class, rows));
  }

  @Implementation
  protected final void cancelOperation(int token) {
    if (useRealAsyncQueryHandler()) {
      real().cancelOperation(token);
    }
  }

  @ForType(AsyncQueryHandler.class)
  interface AsyncQueryHandlerReflector {
    @Direct
    void startDelete(int token, Object cookie, Uri uri, String selection, String[] selectionArgs);

    @Direct
    void startInsert(int token, Object cookie, Uri uri, ContentValues initialValues);

    @Direct
    void startQuery(
        int token,
        Object cookie,
        Uri uri,
        String[] projection,
        String selection,
        String[] selectionArgs,
        String orderBy);

    @Direct
    void startUpdate(
        int token,
        Object cookie,
        Uri uri,
        ContentValues values,
        String selection,
        String[] selectionArgs);

    @Direct
    void cancelOperation(int token);
  }
}
