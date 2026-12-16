package android.content;

import static com.google.common.truth.Truth.assertThat;

import android.database.ContentObserver;
import android.net.Uri;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.integrationtests.ctesque.EmptyContentProvider;

/**
 * Which observers {@link ContentResolver#notifyChange(Uri, ContentObserver)} reaches.
 *
 * <p>A device delivers changes asynchronously, so a test that expects an observer not to hear about
 * a change then notifies a URI that the observer does hear about, and checks that it is the first
 * change the observer receives: a device delivers one observer's changes in order.
 */
@RunWith(AndroidJUnit4.class)
public final class ContentResolverObserverTest {
  private static final Uri ROOT = Uri.parse("content://" + EmptyContentProvider.AUTHORITY);

  private final ContentResolver contentResolver =
      ApplicationProvider.getApplicationContext().getContentResolver();
  private final RecordingObserver observer = new RecordingObserver();

  @After
  public void tearDown() {
    contentResolver.unregisterContentObserver(observer);
  }

  @Test
  public void notifyChange_reachesObserversOnTheSameUri() throws Exception {
    Uri events = child(ROOT, "events");
    contentResolver.registerContentObserver(events, false, observer);

    contentResolver.notifyChange(events, null);

    assertThat(observer.nextChange()).isEqualTo(events);
  }

  @Test
  public void notifyChange_reachesObserversBelowTheChangedUri() throws Exception {
    contentResolver.registerContentObserver(child(ROOT, "events"), false, observer);

    contentResolver.notifyChange(ROOT, null);

    assertThat(observer.nextChange()).isEqualTo(ROOT);
  }

  @Test
  public void notifyChange_reachesObserversAboveTheChangedUri_withNotifyForDescendants()
      throws Exception {
    contentResolver.registerContentObserver(ROOT, true, observer);
    Uri event = child(ROOT, "events", "1");

    contentResolver.notifyChange(event, null);

    assertThat(observer.nextChange()).isEqualTo(event);
  }

  @Test
  public void notifyChange_doesNotReachObserversAboveTheChangedUri_withoutNotifyForDescendants()
      throws Exception {
    contentResolver.registerContentObserver(ROOT, false, observer);

    contentResolver.notifyChange(child(ROOT, "events"), null);
    contentResolver.notifyChange(ROOT, null);

    assertThat(observer.nextChange()).isEqualTo(ROOT);
  }

  @Test
  public void notifyChange_comparesWholePathSegments() throws Exception {
    Uri event = child(ROOT, "event");
    contentResolver.registerContentObserver(event, true, observer);

    contentResolver.notifyChange(child(ROOT, "events2"), null);
    contentResolver.notifyChange(event, null);

    assertThat(observer.nextChange()).isEqualTo(event);
  }

  private static Uri child(Uri uri, String... segments) {
    Uri.Builder builder = uri.buildUpon();
    for (String segment : segments) {
      builder.appendPath(segment);
    }
    return builder.build();
  }

  private static final class RecordingObserver extends ContentObserver {
    private final BlockingQueue<Uri> changes = new LinkedBlockingQueue<>();

    RecordingObserver() {
      super(null);
    }

    @Override
    public void onChange(boolean selfChange, Uri uri) {
      changes.add(uri);
    }

    Uri nextChange() throws InterruptedException {
      return changes.poll(10, TimeUnit.SECONDS);
    }
  }
}
