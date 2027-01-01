package org.robolectric.annotation.processing.generator;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.robolectric.annotation.processing.ShadowInfo;

/** Tests for {@link ShadowProviderGenerator} */
@RunWith(JUnit4.class)
public class ShadowProviderGeneratorTest {

  @Test
  public void resettersAreOnlyCalledIfSdkMatches() {
    String source =
        generate(
            shadow("Shadow1").setMinSdk(19).setMaxSdk(20).setResetters(ImmutableList.of("reset1")),
            shadow("Shadow2").setMaxSdk(18).setResetters(ImmutableList.of("reset2")),
            shadow("Shadow3").setMinSdk(21).setResetters(ImmutableList.of("reset3")),
            shadow("Shadow4").setResetters(ImmutableList.of("reset4")));

    assertThat(source)
        .contains(
            "if (org.robolectric.RuntimeEnvironment.getApiLevel() >= 19 &&"
                + " org.robolectric.RuntimeEnvironment.getApiLevel() <= 20)"
                + " Shadow1.reset1();");
    assertThat(source)
        .contains("if (org.robolectric.RuntimeEnvironment.getApiLevel() <= 18) Shadow2.reset2();");
    assertThat(source)
        .contains("if (org.robolectric.RuntimeEnvironment.getApiLevel() >= 21) Shadow3.reset3();");
    assertThat(source).contains("      Shadow4.reset4();");
  }

  @Test
  public void resetterOfNestedClasses_usesBinaryNamesToCheckIfLoaded() {
    String source = generate(shadow("Shadow$Inner").setResetters(ImmutableList.of("reset")));

    assertThat(source)
        .contains(
            "if (classTracker.isClassLoaded(\"Shadow$Inner\") ||"
                + " classTracker.isClassLoaded(\"com.example.Outer$Thing\"))");
    assertThat(source).contains("      Inner.reset();");
  }

  @Test
  public void shadowOf_isGeneratedOncePerClass() {
    String source =
        generate(
            shadow("Shadow1").setHasShadowOf(true).setDeprecated(true),
            shadow("Shadow2").setHasShadowOf(true));

    assertThat(source).contains("  @Deprecated\n  public static Shadow1 shadowOf(Thing actual)");
    assertThat(source).doesNotContain("Shadow2 shadowOf(");
  }

  @Test
  public void classesWithTheSameSimpleName_areNotBothImported() {
    String source =
        generate(
            shadow("a.ShadowThing").setActualBinaryName("a.Thing").setHasShadowOf(true),
            shadow("b.ShadowThing").setActualBinaryName("b.Thing").setHasShadowOf(true));

    assertThat(source).contains("import a.Thing;");
    assertThat(source).doesNotContain("import b.Thing;");
    assertThat(source).contains("public static ShadowThing shadowOf(Thing actual)");
    assertThat(source).contains("public static b.ShadowThing shadowOf(b.Thing actual)");
  }

  @Test
  public void conflictingPickers_areRejected() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            generate(
                shadow("Shadow1").setPickerBinaryName("Picker1"),
                shadow("Shadow2").setPickerBinaryName("Picker2")));
  }

  @Test
  public void priority_isAnnotated() {
    assertThat(
            new ShadowProviderGenerator(
                    ImmutableList.of(), ImmutableMap.of(), "the.package", true, 1)
                .generate())
        .contains("@javax.annotation.Priority(1)");
    assertThat(generate()).doesNotContain("Priority");
  }

  private static ShadowInfo.Builder shadow(String name) {
    return ShadowInfo.builder()
        .setShadowBinaryName(name)
        .setActualBinaryName("com.example.Outer$Thing");
  }

  private static String generate(ShadowInfo.Builder... shadows) {
    ImmutableList.Builder<ShadowInfo> infos = ImmutableList.builder();
    for (ShadowInfo.Builder shadow : shadows) {
      infos.add(shadow.build());
    }
    return new ShadowProviderGenerator(infos.build(), ImmutableMap.of(), "the.package", true, 0)
        .generate();
  }
}
