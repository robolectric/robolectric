package org.robolectric.shadows;

import static com.google.common.truth.Truth.assertThat;

import android.os.Build.VERSION_CODES;
import android.system.SystemCleaner;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.lang.ref.Cleaner;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

/** Tests for {@link ShadowSystemCleaner}. */
@RunWith(AndroidJUnit4.class)
@Config(minSdk = VERSION_CODES.TIRAMISU)
public final class ShadowSystemCleanerTest {

  @Test
  public void cleaner_runsTheActionOnce() {
    AtomicInteger runs = new AtomicInteger();
    Cleaner.Cleanable cleanable =
        SystemCleaner.cleaner().register(new Object(), runs::incrementAndGet);

    cleanable.clean();
    cleanable.clean();

    assertThat(runs.get()).isEqualTo(1);
  }

  @Test
  public void cleaner_isShared() {
    assertThat(SystemCleaner.cleaner()).isSameInstanceAs(SystemCleaner.cleaner());
  }
}
