package org.robolectric.shadows;

import static org.robolectric.util.reflector.Reflector.reflector;

import android.content.ContentProvider;
import android.content.ContentProviderClient;
import android.content.ContentProviderOperation;
import android.content.ContentProviderResult;
import android.content.ContentValues;
import android.content.OperationApplicationException;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.Direct;
import org.robolectric.util.reflector.ForType;

@Implements(ContentProviderClient.class)
public class ShadowContentProviderClient {
  @RealObject private ContentProviderClient realContentProviderClient;

  private ContentProvider provider;

  @Implementation
  protected Bundle call(String method, String arg, Bundle extras) throws RemoteException {
    if (provider == null) {
      return reflector(ContentProviderClientReflector.class, realContentProviderClient)
          .call(method, arg, extras);
    }
    return provider.call(method, arg, extras);
  }

  @Implementation
  protected String getType(Uri uri) throws RemoteException {
    if (provider == null) {
      return reflector(ContentProviderClientReflector.class, realContentProviderClient)
          .getType(uri);
    }
    return provider.getType(uri);
  }

  @Implementation
  protected String[] getStreamTypes(Uri uri, String mimeTypeFilter) throws RemoteException {
    if (provider == null) {
      return reflector(ContentProviderClientReflector.class, realContentProviderClient)
          .getStreamTypes(uri, mimeTypeFilter);
    }
    return provider.getStreamTypes(uri, mimeTypeFilter);
  }

  @Implementation
  protected Cursor query(
      Uri url, String[] projection, String selection, String[] selectionArgs, String sortOrder)
      throws RemoteException {
    if (provider == null) {
      return reflector(ContentProviderClientReflector.class, realContentProviderClient)
          .query(url, projection, selection, selectionArgs, sortOrder);
    }
    return provider.query(url, projection, selection, selectionArgs, sortOrder);
  }

  @Implementation
  protected Cursor query(
      Uri url,
      String[] projection,
      String selection,
      String[] selectionArgs,
      String sortOrder,
      CancellationSignal cancellationSignal)
      throws RemoteException {
    if (provider == null) {
      return reflector(ContentProviderClientReflector.class, realContentProviderClient)
          .query(url, projection, selection, selectionArgs, sortOrder, cancellationSignal);
    }
    return provider.query(url, projection, selection, selectionArgs, sortOrder, cancellationSignal);
  }

  @Implementation
  protected Uri insert(Uri url, ContentValues initialValues) throws RemoteException {
    if (provider == null) {
      return reflector(ContentProviderClientReflector.class, realContentProviderClient)
          .insert(url, initialValues);
    }
    return provider.insert(url, initialValues);
  }

  @Implementation
  protected int bulkInsert(Uri url, ContentValues[] initialValues) throws RemoteException {
    if (provider == null) {
      return reflector(ContentProviderClientReflector.class, realContentProviderClient)
          .bulkInsert(url, initialValues);
    }
    return provider.bulkInsert(url, initialValues);
  }

  @Implementation
  protected int delete(Uri url, String selection, String[] selectionArgs) throws RemoteException {
    if (provider == null) {
      return reflector(ContentProviderClientReflector.class, realContentProviderClient)
          .delete(url, selection, selectionArgs);
    }
    return provider.delete(url, selection, selectionArgs);
  }

  @Implementation
  protected int update(Uri url, ContentValues values, String selection, String[] selectionArgs)
      throws RemoteException {
    if (provider == null) {
      return reflector(ContentProviderClientReflector.class, realContentProviderClient)
          .update(url, values, selection, selectionArgs);
    }
    return provider.update(url, values, selection, selectionArgs);
  }

  @Implementation
  protected ParcelFileDescriptor openFile(Uri url, String mode)
      throws RemoteException, FileNotFoundException {
    if (provider == null) {
      return reflector(ContentProviderClientReflector.class, realContentProviderClient)
          .openFile(url, mode);
    }
    return provider.openFile(url, mode);
  }

  @Implementation
  protected AssetFileDescriptor openAssetFile(Uri url, String mode)
      throws RemoteException, FileNotFoundException {
    if (provider == null) {
      return reflector(ContentProviderClientReflector.class, realContentProviderClient)
          .openAssetFile(url, mode);
    }
    return provider.openAssetFile(url, mode);
  }

  @Implementation
  protected AssetFileDescriptor openTypedAssetFileDescriptor(Uri uri, String mimeType, Bundle opts)
      throws RemoteException, FileNotFoundException {
    if (provider == null) {
      return reflector(ContentProviderClientReflector.class, realContentProviderClient)
          .openTypedAssetFileDescriptor(uri, mimeType, opts);
    }
    return provider.openTypedAssetFile(uri, mimeType, opts);
  }

  @Implementation
  protected ContentProviderResult[] applyBatch(ArrayList<ContentProviderOperation> operations)
      throws RemoteException, OperationApplicationException {
    if (provider == null) {
      return reflector(ContentProviderClientReflector.class, realContentProviderClient)
          .applyBatch(operations);
    }
    return provider.applyBatch(operations);
  }

  @Implementation
  protected ContentProvider getLocalContentProvider() {
    if (provider == null) {
      return reflector(ContentProviderClientReflector.class, realContentProviderClient)
          .getLocalContentProvider();
    }
    return ContentProvider.coerceToLocalContentProvider(provider.getIContentProvider());
  }

  public boolean isStable() {
    return reflector(ContentProviderClientReflector.class, realContentProviderClient).getStable();
  }

  public boolean isReleased() {
    return reflector(ContentProviderClientReflector.class, realContentProviderClient)
        .getClosed()
        .get();
  }

  void setContentProvider(ContentProvider provider) {
    this.provider = provider;
  }

  @ForType(ContentProviderClient.class)
  interface ContentProviderClientReflector {

    @Accessor("mStable")
    boolean getStable();

    @Accessor("mClosed")
    AtomicBoolean getClosed();

    @Direct
    Bundle call(String method, String arg, Bundle extras) throws RemoteException;

    @Direct
    String getType(Uri uri) throws RemoteException;

    @Direct
    String[] getStreamTypes(Uri uri, String mimeTypeFilter) throws RemoteException;

    @Direct
    Cursor query(
        Uri url, String[] projection, String selection, String[] selectionArgs, String sortOrder)
        throws RemoteException;

    @Direct
    Cursor query(
        Uri url,
        String[] projection,
        String selection,
        String[] selectionArgs,
        String sortOrder,
        CancellationSignal cancellationSignal)
        throws RemoteException;

    @Direct
    Uri insert(Uri url, ContentValues initialValues) throws RemoteException;

    @Direct
    int bulkInsert(Uri url, ContentValues[] initialValues) throws RemoteException;

    @Direct
    int delete(Uri url, String selection, String[] selectionArgs) throws RemoteException;

    @Direct
    int update(Uri url, ContentValues values, String selection, String[] selectionArgs)
        throws RemoteException;

    @Direct
    ParcelFileDescriptor openFile(Uri url, String mode)
        throws RemoteException, FileNotFoundException;

    @Direct
    AssetFileDescriptor openAssetFile(Uri url, String mode)
        throws RemoteException, FileNotFoundException;

    @Direct
    AssetFileDescriptor openTypedAssetFileDescriptor(Uri uri, String mimeType, Bundle opts)
        throws RemoteException, FileNotFoundException;

    @Direct
    ContentProviderResult[] applyBatch(ArrayList<ContentProviderOperation> operations)
        throws RemoteException, OperationApplicationException;

    @Direct
    ContentProvider getLocalContentProvider();
  }
}
