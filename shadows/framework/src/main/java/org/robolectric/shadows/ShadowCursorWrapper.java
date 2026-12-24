package org.robolectric.shadows;

import android.content.ContentResolver;
import android.database.CharArrayBuffer;
import android.database.ContentObserver;
import android.database.Cursor;
import android.database.CursorWrapper;
import android.database.DataSetObserver;
import android.net.Uri;
import android.os.Bundle;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/**
 * Shadow for {@link CursorWrapper}.
 *
 * @deprecated This only forwards calls to the wrapped {@link Cursor}, which is what the real {@link
 *     CursorWrapper} does. Use {@link CursorWrapper} directly instead.
 */
@Deprecated
@Implements(CursorWrapper.class)
public class ShadowCursorWrapper implements Cursor {
  private Cursor wrappedCursor;

  @Implementation
  protected void __constructor__(Cursor c) {
    wrappedCursor = c;
  }

  @Deprecated
  @Override
  @Implementation
  public int getCount() {
    return wrappedCursor.getCount();
  }

  @Deprecated
  @Override
  @Implementation
  public int getPosition() {
    return wrappedCursor.getPosition();
  }

  @Deprecated
  @Override
  @Implementation
  public boolean move(int i) {
    return wrappedCursor.move(i);
  }

  @Deprecated
  @Override
  @Implementation
  public boolean moveToPosition(int i) {
    return wrappedCursor.moveToPosition(i);
  }

  @Deprecated
  @Override
  @Implementation
  public boolean moveToFirst() {
    return wrappedCursor.moveToFirst();
  }

  @Deprecated
  @Override
  @Implementation
  public boolean moveToLast() {
    return wrappedCursor.moveToLast();
  }

  @Deprecated
  @Override
  @Implementation
  public boolean moveToNext() {
    return wrappedCursor.moveToNext();
  }

  @Deprecated
  @Override
  @Implementation
  public boolean moveToPrevious() {
    return wrappedCursor.moveToPrevious();
  }

  @Deprecated
  @Override
  @Implementation
  public boolean isFirst() {
    return wrappedCursor.isFirst();
  }

  @Deprecated
  @Override
  @Implementation
  public boolean isLast() {
    return wrappedCursor.isLast();
  }

  @Deprecated
  @Override
  @Implementation
  public boolean isBeforeFirst() {
    return wrappedCursor.isBeforeFirst();
  }

  @Deprecated
  @Override
  @Implementation
  public boolean isAfterLast() {
    return wrappedCursor.isAfterLast();
  }

  @Deprecated
  @Override
  @Implementation
  public int getColumnIndex(String s) {
    return wrappedCursor.getColumnIndex(s);
  }

  @Deprecated
  @Override
  @Implementation
  public int getColumnIndexOrThrow(String s) throws IllegalArgumentException {
    return wrappedCursor.getColumnIndexOrThrow(s);
  }

  @Deprecated
  @Override
  @Implementation
  public String getColumnName(int i) {
    return wrappedCursor.getColumnName(i);
  }

  @Deprecated
  @Override
  @Implementation
  public String[] getColumnNames() {
    return wrappedCursor.getColumnNames();
  }

  @Deprecated
  @Override
  @Implementation
  public int getColumnCount() {
    return wrappedCursor.getColumnCount();
  }

  @Deprecated
  @Override
  @Implementation
  public byte[] getBlob(int i) {
    return wrappedCursor.getBlob(i);
  }

  @Deprecated
  @Override
  @Implementation
  public String getString(int i) {
    return wrappedCursor.getString(i);
  }

  @Deprecated
  @Override
  @Implementation
  public void copyStringToBuffer(int i, CharArrayBuffer charArrayBuffer) {
    wrappedCursor.copyStringToBuffer(i, charArrayBuffer);
  }

  @Deprecated
  @Override
  @Implementation
  public short getShort(int i) {
    return wrappedCursor.getShort(i);
  }

  @Deprecated
  @Override
  @Implementation
  public int getInt(int i) {
    return wrappedCursor.getInt(i);
  }

  @Deprecated
  @Override
  @Implementation
  public long getLong(int i) {
    return wrappedCursor.getLong(i);
  }

  @Deprecated
  @Override
  @Implementation
  public float getFloat(int i) {
    return wrappedCursor.getFloat(i);
  }

  @Deprecated
  @Override
  @Implementation
  public double getDouble(int i) {
    return wrappedCursor.getDouble(i);
  }

  @Deprecated
  @Override
  @Implementation
  public boolean isNull(int i) {
    return wrappedCursor.isNull(i);
  }

  @Deprecated
  @Override
  @Implementation
  public void deactivate() {
    wrappedCursor.deactivate();
  }

  @Deprecated
  @Override
  @Implementation
  public boolean requery() {
    return wrappedCursor.requery();
  }

  @Deprecated
  @Override
  @Implementation
  public void close() {
    wrappedCursor.close();
  }

  @Deprecated
  @Override
  @Implementation
  public boolean isClosed() {
    return wrappedCursor.isClosed();
  }

  @Deprecated
  @Override
  @Implementation
  public void registerContentObserver(ContentObserver contentObserver) {
    wrappedCursor.registerContentObserver(contentObserver);
  }

  @Deprecated
  @Override
  @Implementation
  public void unregisterContentObserver(ContentObserver contentObserver) {
    wrappedCursor.unregisterContentObserver(contentObserver);
  }

  @Deprecated
  @Override
  @Implementation
  public void registerDataSetObserver(DataSetObserver dataSetObserver) {
    wrappedCursor.registerDataSetObserver(dataSetObserver);
  }

  @Deprecated
  @Override
  @Implementation
  public void unregisterDataSetObserver(DataSetObserver dataSetObserver) {
    wrappedCursor.unregisterDataSetObserver(dataSetObserver);
  }

  @Deprecated
  @Override
  @Implementation
  public void setNotificationUri(ContentResolver contentResolver, Uri uri) {
    wrappedCursor.setNotificationUri(contentResolver, uri);
  }

  @Deprecated
  @Override
  @Implementation
  public Uri getNotificationUri() {
    return wrappedCursor.getNotificationUri();
  }

  @Deprecated
  @Override
  @Implementation
  public boolean getWantsAllOnMoveCalls() {
    return wrappedCursor.getWantsAllOnMoveCalls();
  }

  @Deprecated
  @Override
  @Implementation
  public void setExtras(Bundle extras) {
    wrappedCursor.setExtras(extras);
  }

  @Deprecated
  @Override
  @Implementation
  public Bundle getExtras() {
    return wrappedCursor.getExtras();
  }

  @Deprecated
  @Override
  @Implementation
  public Bundle respond(Bundle bundle) {
    return wrappedCursor.respond(bundle);
  }

  @Deprecated
  @Override
  @Implementation
  public int getType(int columnIndex) {
    return wrappedCursor.getType(columnIndex);
  }

  @Implementation
  protected Cursor getWrappedCursor() {
    return wrappedCursor;
  }
}
