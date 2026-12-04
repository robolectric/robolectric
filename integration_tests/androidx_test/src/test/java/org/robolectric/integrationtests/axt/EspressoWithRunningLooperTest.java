package org.robolectric.integrationtests.axt;

import static android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
import static androidx.test.espresso.Espresso.onIdle;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static com.google.common.truth.Truth.assertThat;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.Assert.assertThrows;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.Choreographer;
import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.IdlingRegistry;
import androidx.test.espresso.IdlingResource;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.android.internal.IdlingResourceTimeoutException;
import org.robolectric.android.internal.LocalUiController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.integration.axt.R;

/**
 * Tests that Espresso {@link IdlingResource} checks complete in a short duration in {@link
 * LooperMode.Mode#RUNNING}.
 */
@RunWith(AndroidJUnit4.class)
@LooperMode(LooperMode.Mode.RUNNING)
@Config(minSdk = UPSIDE_DOWN_CAKE)
public final class EspressoWithRunningLooperTest {

  private static final Duration SHORT_DURATION = Duration.ofSeconds(5);

  private final IdlingRegistry idlingRegistry = IdlingRegistry.getInstance();

  @After
  public void tearDown() {
    for (IdlingResource resource : idlingRegistry.getResources()) {
      idlingRegistry.unregister(resource);
    }
    for (Looper looper : idlingRegistry.getLoopers()) {
      idlingRegistry.unregisterLooperAsIdlingResource(looper);
    }
    LocalUiController.setIdlingResourceTimeout(26, SECONDS);
  }

  @Test
  public void click_withDelayedMainThreadIdlingResource_completesInShortDuration() {
    SimpleIdlingResource idlingResource = new SimpleIdlingResource("delayed_click", true);
    idlingRegistry.register(idlingResource);

    try (ActivityScenario<EspressoActivity> scenario =
        ActivityScenario.launch(EspressoActivity.class)) {
      scenario.onActivity(activity ->
          activity.button.setOnClickListener(view -> {
            idlingResource.setIdle(false);
            view.postDelayed(
                () -> {
                  activity.editText.setText("done");
                  idlingResource.setIdle(true);
                },
                50);
          }));

      long startNanos = System.nanoTime();
      onView(withId(R.id.button)).perform(click());
      Duration elapsed = Duration.ofNanos(System.nanoTime() - startNanos);

      onView(withId(R.id.edit_text)).check(matches(withText("done")));
      assertThat(elapsed).isLessThan(SHORT_DURATION);
    }
  }

  @Test
  public void onIdle_withChoreographerIdlingResource_completesInShortDuration() {
    SimpleIdlingResource idlingResource =
        new SimpleIdlingResource("choreographer_animation", false);
    idlingRegistry.register(idlingResource);

    InstrumentationRegistry.getInstrumentation()
        .runOnMainSync(() -> postRemainingFrames(10, idlingResource));

    long startNanos = System.nanoTime();
    onIdle();
    Duration elapsed = Duration.ofNanos(System.nanoTime() - startNanos);

    assertThat(idlingResource.isIdleNow()).isTrue();
    assertThat(elapsed).isLessThan(SHORT_DURATION);
  }

  @Test
  public void onIdle_withBackgroundThreadIdlingResource_completesInShortDuration() {
    SimpleIdlingResource idlingResource = new SimpleIdlingResource("background_work", false);
    idlingRegistry.register(idlingResource);
    AtomicBoolean mainThreadCallbackRan = new AtomicBoolean(false);

    Thread worker =
        new Thread(
            () -> {
              try {
                Thread.sleep(30);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              new Handler(Looper.getMainLooper())
                  .post(() -> {
                    mainThreadCallbackRan.set(true);
                    idlingResource.setIdle(true);
                  });
            },
            "EspressoWithRunningLooperTest-worker");
    worker.start();

    long startNanos = System.nanoTime();
    onIdle();
    Duration elapsed = Duration.ofNanos(System.nanoTime() - startNanos);

    assertThat(mainThreadCallbackRan.get()).isTrue();
    assertThat(idlingResource.isIdleNow()).isTrue();
    assertThat(elapsed).isLessThan(SHORT_DURATION);
  }

  @Test
  public void onIdle_withRegisteredBackgroundLooper_completesInShortDuration() {
    HandlerThread handlerThread = new HandlerThread("EspressoBackgroundLooper");
    handlerThread.start();
    try {
      AtomicBoolean mainThreadPosted = new AtomicBoolean(false);
      Handler backgroundHandler = new Handler(handlerThread.getLooper());
      backgroundHandler.post(() -> {
        try {
          Thread.sleep(30);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
        new Handler(Looper.getMainLooper()).post(() -> mainThreadPosted.set(true));
      });
      idlingRegistry.registerLooperAsIdlingResource(handlerThread.getLooper());

      long startNanos = System.nanoTime();
      onIdle();
      Duration elapsed = Duration.ofNanos(System.nanoTime() - startNanos);

      assertThat(mainThreadPosted.get()).isTrue();
      assertThat(elapsed).isLessThan(SHORT_DURATION);
    } finally {
      handlerThread.quitSafely();
    }
  }

  @Test
  public void onIdle_whenIdlingResourceNeverIdles_throwsIdlingResourceTimeoutException() {
    LocalUiController.setIdlingResourceTimeout(200, MILLISECONDS);
    SimpleIdlingResource neverIdle = new SimpleIdlingResource("never_idle", false);
    idlingRegistry.register(neverIdle);

    long startNanos = System.nanoTime();
    RuntimeException thrown = assertThrows(RuntimeException.class, () -> onIdle());
    Duration elapsed = Duration.ofNanos(System.nanoTime() - startNanos);

    assertThat(thrown)
        .hasCauseThat()
        .hasCauseThat()
        .isInstanceOf(IdlingResourceTimeoutException.class);
    assertThat(thrown).hasCauseThat().hasCauseThat().hasMessageThat().contains("never_idle");
    assertThat(elapsed).isAtLeast(Duration.ofMillis(180));
    assertThat(elapsed).isLessThan(SHORT_DURATION);
  }

  private static void postRemainingFrames(int remainingFrames, SimpleIdlingResource resource) {
    Choreographer.getInstance()
        .postFrameCallback(frameTimeNanos -> {
          if (remainingFrames <= 1) {
            resource.setIdle(true);
          } else {
            postRemainingFrames(remainingFrames - 1, resource);
          }
        });
  }

  private static final class SimpleIdlingResource implements IdlingResource {
    private final String name;
    private boolean isIdle;
    private ResourceCallback callback;

    SimpleIdlingResource(String name, boolean isIdle) {
      this.name = name;
      this.isIdle = isIdle;
    }

    @Override
    public String getName() {
      return name;
    }

    @Override
    public synchronized boolean isIdleNow() {
      return isIdle;
    }

    synchronized void setIdle(boolean idle) {
      boolean transitionedToIdle = !this.isIdle && idle;
      this.isIdle = idle;
      if (transitionedToIdle && callback != null) {
        callback.onTransitionToIdle();
      }
    }

    @Override
    public synchronized void registerIdleTransitionCallback(ResourceCallback callback) {
      this.callback = callback;
    }
  }
}
