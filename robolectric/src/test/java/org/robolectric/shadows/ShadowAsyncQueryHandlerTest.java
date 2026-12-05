package org.robolectric.shadows;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.shadows.ShadowLooper.shadowMainLooper;

import android.content.AsyncQueryHandler;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.function.BooleanSupplier;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.junit.rules.SetSystemPropertyRule;
import org.robolectric.shadows.testing.CursorProvider;

/** Unit tests for {@link ShadowAsyncQueryHandler}. */
@RunWith(AndroidJUnit4.class)
public final class ShadowAsyncQueryHandlerTest {

  private static final Uri FAKE_URI =
      Uri.parse("content://robolectric").buildUpon().appendPath("fakepath").build();

  private static final int TOKEN = 22;
  private static final Object COOKIE = new Object();

  @Rule public SetSystemPropertyRule setSystemPropertyRule = new SetSystemPropertyRule();

  private ContentResolver contentResolver;

  @Before
  public void setUp() {
    contentResolver = ApplicationProvider.getApplicationContext().getContentResolver();
  }

  @Test
  public void startQuery_callbackIsCalled() {
    FakeAsyncQueryHandler asyncQueryHandler = new FakeAsyncQueryHandler(contentResolver);
    Cursor expectedCursor = new MatrixCursor(new String[0]);
    CursorProvider provider = new CursorProvider(expectedCursor);
    ShadowContentResolver.registerProviderInternal(FAKE_URI.getAuthority(), provider);

    asyncQueryHandler.startQuery(
        TOKEN,
        COOKIE,
        FAKE_URI,
        null /* projection */,
        null /* selection */,
        null /* selectionArgs */,
        null /* orderBy */);

    assertThat(asyncQueryHandler.token).isEqualTo(TOKEN);
    assertThat(asyncQueryHandler.cookie).isEqualTo(COOKIE);
    assertThat(asyncQueryHandler.cursor).isSameInstanceAs(expectedCursor);
    assertThat(provider.lastUri).isEqualTo(FAKE_URI);
  }

  @Test
  public void startInsert_callbackIsCalled() {
    FakeAsyncQueryHandler asyncQueryHandler = new FakeAsyncQueryHandler(contentResolver);

    asyncQueryHandler.startInsert(TOKEN, COOKIE, FAKE_URI, null /* initialValues */);

    assertThat(asyncQueryHandler.token).isEqualTo(TOKEN);
    assertThat(asyncQueryHandler.cookie).isEqualTo(COOKIE);
    assertThat(asyncQueryHandler.uri).isEqualTo(ContentUris.withAppendedId(FAKE_URI, 1));
  }

  @Test
  public void startUpdate_callbackIsCalled() {
    FakeAsyncQueryHandler asyncQueryHandler = new FakeAsyncQueryHandler(contentResolver);
    contentResolver.insert(FAKE_URI, new ContentValues());

    asyncQueryHandler.startUpdate(
        TOKEN, COOKIE, FAKE_URI, null /* values */, null /* selection */, null /* selectionArgs */);

    assertThat(asyncQueryHandler.token).isEqualTo(TOKEN);
    assertThat(asyncQueryHandler.cookie).isEqualTo(COOKIE);
    assertThat(asyncQueryHandler.result).isEqualTo(1);
  }

  @Test
  public void startDelete_callbackIsCalled() {
    FakeAsyncQueryHandler asyncQueryHandler = new FakeAsyncQueryHandler(contentResolver);
    contentResolver.insert(FAKE_URI, new ContentValues());

    asyncQueryHandler.startDelete(
        TOKEN, COOKIE, FAKE_URI, null /* selection */, null /* selectionArgs */);

    assertThat(asyncQueryHandler.token).isEqualTo(TOKEN);
    assertThat(asyncQueryHandler.cookie).isEqualTo(COOKIE);
    assertThat(asyncQueryHandler.result).isEqualTo(1);
  }

  @Test
  public void startQuery_withRealAsyncQueryHandler_callsBackOnTheLooperLater() throws Exception {
    setSystemPropertyRule.set("robolectric.useRealAsyncQueryHandler", "true");
    FakeAsyncQueryHandler asyncQueryHandler = new FakeAsyncQueryHandler(contentResolver);
    Cursor expectedCursor = new MatrixCursor(new String[0]);
    ShadowContentResolver.registerProviderInternal(
        FAKE_URI.getAuthority(), new CursorProvider(expectedCursor));

    asyncQueryHandler.startQuery(
        TOKEN,
        COOKIE,
        FAKE_URI,
        null /* projection */,
        null /* selection */,
        null /* selectionArgs */,
        null /* orderBy */);

    assertThat(asyncQueryHandler.cookie).isNull();
    idleUntil(() -> asyncQueryHandler.cookie != null);
    assertThat(asyncQueryHandler.token).isEqualTo(TOKEN);
    assertThat(asyncQueryHandler.cookie).isEqualTo(COOKIE);
    assertThat(asyncQueryHandler.cursor).isSameInstanceAs(expectedCursor);
  }

  @Test
  public void startInsert_withRealAsyncQueryHandler_callsBackOnTheLooperLater() throws Exception {
    setSystemPropertyRule.set("robolectric.useRealAsyncQueryHandler", "true");
    FakeAsyncQueryHandler asyncQueryHandler = new FakeAsyncQueryHandler(contentResolver);

    asyncQueryHandler.startInsert(TOKEN, COOKIE, FAKE_URI, null /* initialValues */);

    assertThat(asyncQueryHandler.cookie).isNull();
    idleUntil(() -> asyncQueryHandler.cookie != null);
    assertThat(asyncQueryHandler.uri).isEqualTo(ContentUris.withAppendedId(FAKE_URI, 1));
  }

  /** Idles the main looper until the worker thread's reply has been handled. */
  private static void idleUntil(BooleanSupplier condition) throws InterruptedException {
    long deadline = System.currentTimeMillis() + 5_000;
    while (!condition.getAsBoolean() && System.currentTimeMillis() < deadline) {
      shadowMainLooper().idle();
      Thread.sleep(5);
    }
    assertThat(condition.getAsBoolean()).isTrue();
  }

  private static class FakeAsyncQueryHandler extends AsyncQueryHandler {

    int token;
    Object cookie;
    Cursor cursor;
    Uri uri;
    int result;

    FakeAsyncQueryHandler(ContentResolver contentResolver) {
      super(contentResolver);
    }

    @Override
    protected void onQueryComplete(int token, Object cookie, Cursor cursor) {
      this.token = token;
      this.cookie = cookie;
      this.cursor = cursor;
    }

    @Override
    protected void onInsertComplete(int token, Object cookie, Uri uri) {
      this.token = token;
      this.cookie = cookie;
      this.uri = uri;
    }

    @Override
    protected void onUpdateComplete(int token, Object cookie, int result) {
      this.token = token;
      this.cookie = cookie;
      this.result = result;
    }

    @Override
    protected void onDeleteComplete(int token, Object cookie, int result) {
      this.token = token;
      this.cookie = cookie;
      this.result = result;
    }
  }
}
