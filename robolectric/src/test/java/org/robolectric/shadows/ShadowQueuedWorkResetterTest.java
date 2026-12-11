package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.O;
import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.app.QueuedWork;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runner.Runner;
import org.junit.runner.notification.Failure;
import org.junit.runner.notification.RunListener;
import org.junit.runner.notification.RunNotifier;
import org.junit.runners.JUnit4;
import org.junit.runners.model.InitializationError;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowQueuedWork.QueuedWorkReflector;

/** A specialized test for verifying that QueuedWork state is cleared properly between tests. */
@RunWith(JUnit4.class)
public class ShadowQueuedWorkResetterTest {
  private final RunNotifier runNotifier = new RunNotifier();

  @Before
  public void setup() {
    runNotifier.addListener(
        new RunListener() {
          @Override
          public void testFailure(Failure failure) throws Exception {
            throw new AssertionError("Unexpected test failure: " + failure, failure.getException());
          }
        });
  }

  /**
   * Basic test class that interacts with QueuedWork in two different tests, to ensure QueuedWork
   * remains functional after reset and doesn't leak threads/loopers.
   */
  public static class BasicQueuedWorkTest {

    private void doPostToQueuedWorkTest() {
      AtomicBoolean wasRun = new AtomicBoolean(false);
      if (RuntimeEnvironment.getApiLevel() < O) {
        reflector(QueuedWorkReflector.class).add(() -> wasRun.set(true));
      } else {
        QueuedWork.addFinisher(() -> wasRun.set(true));
      }
      QueuedWork.waitToFinish();

      assertThat(wasRun.get()).isTrue();
      // Only QueuedWork's own looper: the set of all loopers is weakly held, so loopers other
      // tests left behind drop out of it whenever the garbage collector runs.
      assertThat(queuedWorkLoopers()).isAtMost(1);
    }

    private static long queuedWorkLoopers() {
      return ShadowLooper.getAllLoopers().stream()
          .filter(looper -> QUEUED_WORK_LOOPER.equals(looper.getThread().getName()))
          .count();
    }

    /** The name QueuedWork gives its handler thread. */
    private static final String QUEUED_WORK_LOOPER = "queued-work-looper";

    @Test
    public void postToQueuedTest() {
      doPostToQueuedWorkTest();
    }

    @Test
    public void anotherPostToQueuedWorkTest() {
      doPostToQueuedWorkTest();
    }
  }

  @Test
  public void basicPostAndRun() throws InitializationError {
    Runner runner = new RobolectricTestRunner(BasicQueuedWorkTest.class);

    // run and assert no failures
    runner.run(runNotifier);
  }
}
