package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.P;
import static android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM;
import static com.google.common.truth.Truth.assertThat;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.Assume.assumeFalse;

import android.graphics.ImageDecoder;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.OsUtil;

/**
 * Checks that several threads can decode the first images of a sandbox at once. This is a separate
 * class because an earlier decode in the same sandbox would hide the problem.
 */
@Config(minSdk = P)
@RunWith(RobolectricTestRunner.class)
public class NativeImageDecoderConcurrencyTest {
  private static final int THREADS = 3;

  @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();

  @Test
  public void decodeBitmap_firstDecodesOnSeveralThreads() throws Exception {
    // From V, the native runtime does not support file sources on Windows.
    assumeFalse(OsUtil.isWindows() && RuntimeEnvironment.getApiLevel() >= VANILLA_ICE_CREAM);
    File file = temporaryFolder.newFile("image.png");
    try (InputStream image =
        RuntimeEnvironment.getApplication().getResources().openRawResource(R.drawable.png_test)) {
      Files.copy(image, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
    CyclicBarrier barrier = new CyclicBarrier(THREADS);
    ExecutorService executor = Executors.newFixedThreadPool(THREADS);
    try {
      List<Future<Integer>> widths = new ArrayList<>();
      for (int i = 0; i < THREADS; i++) {
        widths.add(
            executor.submit(() -> {
              barrier.await();
              return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)).getWidth();
            }));
      }
      for (Future<Integer> width : widths) {
        assertThat(width.get(30, SECONDS)).isEqualTo(640);
      }
    } finally {
      executor.shutdownNow();
    }
  }
}
