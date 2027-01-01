package org.robolectric.annotation.processing.validator;

import static com.google.common.truth.Truth.assertAbout;
import static com.google.testing.compile.CompilationSubject.assertThat;
import static com.google.testing.compile.Compiler.javac;
import static com.google.testing.compile.JavaFileObjects.forResource;
import static org.robolectric.annotation.processing.Utils.DEFAULT_OPTS;
import static org.robolectric.annotation.processing.Utils.SHADOW_CLASSTRACKER_SOURCE;
import static org.robolectric.annotation.processing.Utils.SHADOW_EXTRACTOR_SOURCE;
import static org.robolectric.annotation.processing.Utils.SHADOW_PROVIDER_SOURCE;
import static org.robolectric.annotation.processing.validator.SingleClassSubject.singleClass;

import com.example.objects.DummyBinder;
import com.google.common.collect.ImmutableMap;
import com.google.testing.compile.Compilation;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.robolectric.annotation.processing.RobolectricProcessor;
import org.robolectric.annotation.processing.Utils;
import org.robolectric.versioning.VersionCalculator.SdkInfo;

/** Tests for {@link ImplementsBinderValidator}. */
@RunWith(JUnit4.class)
public class ImplementsBinderValidatorTest {
  private static final String SHADOWS_PACKAGE = "org.robolectric.annotation.processing.shadows.";
  private static final SdkInfo UNRELEASED = new SdkInfo(10000, false);
  private static final ImmutableMap<String, String> SDK_CHECK_OPTIONS =
      ImmutableMap.of(
          "org.robolectric.annotation.processing.sdkCheckMode", "ERROR",
          "org.robolectric.annotation.processing.validateCompileSdk", "true");

  @Test
  public void matchingSignature_shouldCompile() {
    assertAbout(
            singleClass(SDK_CHECK_OPTIONS, Utils.getClassRootDir(DummyBinder.class), UNRELEASED))
        .that(SHADOWS_PACKAGE + "DummyBinderImpl")
        .compilesWithoutError();
  }

  @Test
  public void wrongSignature_shouldNotCompile() {
    assertAbout(
            singleClass(SDK_CHECK_OPTIONS, Utils.getClassRootDir(DummyBinder.class), UNRELEASED))
        .that(SHADOWS_PACKAGE + "DummyBinderImplWithWrongSignature")
        .failsToCompile()
        .withErrorContaining(
            "No method call(int,java.lang.String) in com.example.objects.DummyBinder for SDK 10000")
        .onLine(10);
  }

  @Test
  public void classValue_shouldNotCompile() {
    assertAbout(singleClass())
        .that(SHADOWS_PACKAGE + "ImplementsBinderOfClass")
        .failsToCompile()
        .withErrorContaining("@ImplementsBinder: <value> must be an interface")
        .onLine(6);
  }

  @Test
  public void generatedProvider_listsBinderImplementation() {
    Compilation compilation =
        javac()
            .withProcessors(new RobolectricProcessor(DEFAULT_OPTS))
            .compile(
                SHADOW_PROVIDER_SOURCE,
                SHADOW_CLASSTRACKER_SOURCE,
                SHADOW_EXTRACTOR_SOURCE,
                forResource("org/robolectric/annotation/processing/shadows/DummyBinderImpl.java"));

    assertThat(compilation).succeeded();
    assertThat(compilation)
        .generatedSourceFile("org.robolectric.Shadows")
        .contentsAsUtf8String()
        .contains(
            "new AbstractMap.SimpleImmutableEntry<>(\"com.example.objects.DummyBinder\","
                + " \"org.robolectric.annotation.processing.shadows.DummyBinderImpl\")");
  }
}
