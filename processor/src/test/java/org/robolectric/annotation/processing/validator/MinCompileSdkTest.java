package org.robolectric.annotation.processing.validator;

import static com.google.common.truth.Truth.assertAbout;
import static com.google.testing.compile.JavaSourcesSubjectFactory.javaSources;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.robolectric.annotation.processing.Utils.SHADOW_EXTRACTOR_SOURCE;

import com.example.objects.Dummy;
import com.example.objects.DummyClassName;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.io.ByteStreams;
import com.google.testing.compile.CompileTester;
import com.google.testing.compile.JavaFileObjects;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.robolectric.annotation.processing.RobolectricProcessor;

/**
 * Tests that {@link ImplementsValidator} and {@link ClassNameValidator} take the oldest supported
 * {@code compileSdk} into account. {@link Dummy} is missing from SDK 30 here, but not from SDK 35.
 */
@RunWith(JUnit4.class)
public class MinCompileSdkTest {
  private static final String USE_CLASS_NAME =
      "com.example.objects.Dummy isn't in the android.jar of the oldest supported" + " compileSdk";
  // The SDKs in these tests don't have the shadow methods, so this keeps them from being looked up.
  private static final String IGNORED_FILTER = "@Filter(maxSdk = 1) ";
  private static final String USE_DIRECTLY = "Use com.example.objects.Dummy directly";

  @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();
  private File sdksFile;
  private File androidJarWithoutDummy;
  private File androidJarWithDummy;

  @Before
  public void setUp() throws IOException {
    File sdk30 = createSdk(30, DummyClassName.class);
    File sdk35 =
        createSdk(35, DummyClassName.class, DummyClassName.PublicNested.class, Dummy.class);
    sdksFile = temporaryFolder.newFile("sdks.txt");
    Files.write(sdksFile.toPath(), ImmutableList.of(sdk30.getPath(), sdk35.getPath()));
    androidJarWithoutDummy = createJar("without-dummy.jar", DummyClassName.class);
    androidJarWithDummy =
        createJar(
            "with-dummy.jar", DummyClassName.class, DummyClassName.PublicNested.class, Dummy.class);
  }

  @Test
  public void directParameter_missingFromSdkAndCompileSdk_shouldNotCompile() {
    compile(androidJarWithoutDummy, "", "@Filter protected void method(Dummy dummy) {}")
        .failsToCompile()
        .withErrorContaining(
            USE_CLASS_NAME
                + ", so make this parameter a @ClassName Object. It is missing for SDK 30");
  }

  @Test
  public void directReturnType_missingFromSdkAndCompileSdk_shouldNotCompile() {
    compile(androidJarWithoutDummy, "", "@Implementation protected Dummy method() { return null; }")
        .failsToCompile()
        .withErrorContaining(USE_CLASS_NAME + ", so return a @ClassName Object");
  }

  @Test
  public void directParameter_notOnShadowMethod_shouldSuggestPlainObject() {
    compile(androidJarWithoutDummy, "", "public void helper(Dummy dummy) {}")
        .failsToCompile()
        .withErrorContaining(USE_CLASS_NAME + ", so make this parameter an Object");
  }

  @Test
  public void directReturnType_notOnShadowMethod_shouldSuggestPlainObject() {
    compile(androidJarWithoutDummy, "", "public Dummy helper() { return null; }")
        .failsToCompile()
        .withErrorContaining(USE_CLASS_NAME + ", so return an Object");
  }

  @Test
  public void privateMethod_missingFromSdkAndCompileSdk_shouldNotCompile() {
    compile(androidJarWithoutDummy, "", "private static void method(Dummy dummy) {}")
        .failsToCompile()
        .withErrorContaining(USE_CLASS_NAME);
  }

  @Test
  public void array_missingFromSdkAndCompileSdk_shouldNotCompile() {
    compile(androidJarWithoutDummy, "", "protected void method(Dummy[][] dummies) {}")
        .failsToCompile()
        .withErrorContaining(USE_CLASS_NAME);
  }

  @Test
  public void typeVariable_missingFromSdkAndCompileSdk_shouldNotCompile() {
    compile(androidJarWithoutDummy, "", "protected <T extends Dummy> void method(T dummy) {}")
        .failsToCompile()
        .withErrorContaining(USE_CLASS_NAME);
  }

  @Test
  public void field_missingFromSdkAndCompileSdk_shouldNotCompile() {
    compile(androidJarWithoutDummy, "", "private Dummy dummy;")
        .failsToCompile()
        .withErrorContaining(USE_CLASS_NAME + ", so make this field an Object");
  }

  @Test
  public void typeArgument_missingFromSdkAndCompileSdk_shouldCompile() {
    compile(androidJarWithoutDummy, "", "protected void method(java.util.List<Dummy> dummies) {}")
        .compilesWithoutError();
  }

  @Test
  public void directParameter_shadowOnlyForSdksWithTheClass_shouldCompile() {
    compile(androidJarWithoutDummy, ", minSdk = 35", "protected void method(Dummy dummy) {}")
        .compilesWithoutError();
  }

  @Test
  public void directParameter_inCompileSdk_shouldCompile() {
    compile(androidJarWithDummy, "", "protected void method(Dummy dummy) {}")
        .compilesWithoutError();
  }

  @Test
  public void className_missingFromSdkAndCompileSdk_shouldCompile() {
    compile(
            androidJarWithoutDummy,
            "",
            IGNORED_FILTER
                + "protected void method("
                + "@ClassName(\"com.example.objects.Dummy\") Object dummy) {}")
        .compilesWithoutError();
  }

  @Test
  public void className_inCompileSdk_shouldNotCompile() {
    compile(
            androidJarWithDummy,
            "",
            IGNORED_FILTER
                + "protected void method("
                + "@ClassName(\"com.example.objects.Dummy\") Object dummy) {}")
        .failsToCompile()
        .withErrorContaining(USE_DIRECTLY);
  }

  @Test
  public void classNameOfNestedClass_onlyEnclosingClassInSdk_shouldCompile() {
    compile(
            androidJarWithDummy,
            "",
            IGNORED_FILTER
                + "protected void method("
                + "@ClassName(\"com.example.objects.DummyClassName$PublicNested\") Object o) {}")
        .compilesWithoutError();
  }

  @Test
  public void classNameOnPublicMethod_inCompileSdk_shouldNotCompile() {
    compile(
            androidJarWithDummy,
            "",
            IGNORED_FILTER
                + "public @ClassName(\"com.example.objects.Dummy\") "
                + "Object method() { return null; }")
        .failsToCompile()
        .withErrorContaining(USE_DIRECTLY);
  }

  private CompileTester compile(File androidJar, String implementsArguments, String member) {
    ImmutableMap<String, String> options =
        ImmutableMap.of(
            "org.robolectric.annotation.processing.shadowPackage",
            "org.robolectric",
            "org.robolectric.annotation.processing.sdkCheckMode",
            "ERROR",
            "org.robolectric.annotation.processing.sdks",
            sdksFile.getPath(),
            "org.robolectric.annotation.processing.minCompileSdkJar",
            androidJar.getPath());
    return assertAbout(javaSources())
        .that(
            ImmutableList.of(
                JavaFileObjects.forSourceLines(
                    "com.example.ShadowDummyClassName",
                    "package com.example;",
                    "import com.example.objects.Dummy;",
                    "import com.example.objects.DummyClassName;",
                    "import org.robolectric.annotation.ClassName;",
                    "import org.robolectric.annotation.Filter;",
                    "import org.robolectric.annotation.Implementation;",
                    "import org.robolectric.annotation.Implements;",
                    "@Implements(value = DummyClassName.class" + implementsArguments + ")",
                    "public class ShadowDummyClassName {",
                    "  " + member,
                    "}"),
                SHADOW_EXTRACTOR_SOURCE))
        .processedWith(new RobolectricProcessor(options));
  }

  private File createSdk(int apiLevel, Class<?>... classes) throws IOException {
    File jar = temporaryFolder.newFile("sdk" + apiLevel + ".jar");
    try (JarOutputStream out = new JarOutputStream(new FileOutputStream(jar))) {
      out.putNextEntry(new ZipEntry("build.prop"));
      out.write(
          ("ro.build.version.codename=REL\nro.build.version.sdk=" + apiLevel + "\n")
              .getBytes(UTF_8));
      addClasses(out, classes);
    }
    return jar;
  }

  private File createJar(String name, Class<?>... classes) throws IOException {
    File jar = temporaryFolder.newFile(name);
    try (JarOutputStream out = new JarOutputStream(new FileOutputStream(jar))) {
      addClasses(out, classes);
    }
    return jar;
  }

  private static void addClasses(JarOutputStream out, Class<?>... classes) throws IOException {
    for (Class<?> clazz : classes) {
      String path = clazz.getName().replace('.', '/') + ".class";
      out.putNextEntry(new ZipEntry(path));
      try (InputStream in = clazz.getClassLoader().getResourceAsStream(path)) {
        ByteStreams.copy(in, out);
      }
    }
  }
}
