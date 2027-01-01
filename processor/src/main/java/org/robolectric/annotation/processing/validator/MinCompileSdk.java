package org.robolectric.annotation.processing.validator;

import static com.google.common.collect.ImmutableSet.toImmutableSet;

import com.google.common.collect.ImmutableSet;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import org.jspecify.annotations.Nullable;

/**
 * The public classes of the oldest {@code compileSdk} that projects using Robolectric may have.
 *
 * <p>When a test's SDK doesn't have a class, Robolectric takes it from the project's {@code
 * android.jar}. A shadow can therefore refer directly to a class that is missing from some of its
 * SDKs, as long as every supported {@code android.jar} has it.
 */
public final class MinCompileSdk {
  private final @Nullable ImmutableSet<String> classFiles;

  /**
   * @param androidJar the path of the oldest supported {@code android.jar}, or null to not check
   *     for it
   */
  public MinCompileSdk(@Nullable String androidJar) {
    if (androidJar == null) {
      classFiles = null;
      return;
    }
    try (JarFile jar = new JarFile(androidJar)) {
      classFiles =
          jar.stream()
              .map(ZipEntry::getName)
              .filter(name -> name.endsWith(".class"))
              // These are always the JDK's.
              .filter(name -> !name.startsWith("java/") && !name.startsWith("javax/"))
              .collect(toImmutableSet());
    } catch (IOException e) {
      throw new UncheckedIOException("Failed to read " + androidJar, e);
    }
  }

  /** Returns whether there is an {@code android.jar} to check. */
  boolean isAvailable() {
    return classFiles != null;
  }

  /** Returns whether {@code android.jar} has the class with this binary name. */
  boolean hasClass(String binaryName) {
    return classFiles != null && classFiles.contains(binaryName.replace('.', '/') + ".class");
  }
}
