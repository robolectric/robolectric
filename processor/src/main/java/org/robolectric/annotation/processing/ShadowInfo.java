package org.robolectric.annotation.processing;

import com.google.auto.value.AutoValue;
import com.google.common.collect.ImmutableList;
import java.util.List;
import javax.annotation.Nullable;

/**
 * What the generated {@code Shadows} class needs to know about a shadow. It has no compiler types,
 * so the javac and KSP processors can share it.
 */
@AutoValue
public abstract class ShadowInfo {
  public abstract String shadowBinaryName();

  public abstract String actualBinaryName();

  @Nullable
  public abstract String pickerBinaryName();

  /** The package to instrument for this shadow, or null if there is none. */
  @Nullable
  public abstract String actualPackage();

  public abstract int minSdk();

  public abstract int maxSdk();

  /** Whether to generate a {@code shadowOf()} method. */
  public abstract boolean hasShadowOf();

  public abstract boolean deprecated();

  /** Type parameters with their bounds, such as {@code <T extends java.lang.Number>}, or empty. */
  public abstract String typeParameters();

  /** Type parameters without their bounds, such as {@code <T>}, or empty. */
  public abstract String typeArguments();

  /** Names of the static {@code @Resetter} methods. */
  public abstract ImmutableList<String> resetters();

  public String shadowName() {
    return shadowBinaryName().replace('$', '.');
  }

  public String actualName() {
    return actualBinaryName().replace('$', '.');
  }

  public static Builder builder() {
    return new AutoValue_ShadowInfo.Builder()
        .setMinSdk(-1)
        .setMaxSdk(-1)
        .setHasShadowOf(false)
        .setDeprecated(false)
        .setTypeParameters("")
        .setTypeArguments("")
        .setResetters(ImmutableList.of());
  }

  /** Builder for {@link ShadowInfo}. */
  @AutoValue.Builder
  public abstract static class Builder {
    public abstract Builder setShadowBinaryName(String name);

    public abstract Builder setActualBinaryName(String name);

    public abstract Builder setPickerBinaryName(@Nullable String name);

    public abstract Builder setActualPackage(@Nullable String name);

    public abstract Builder setMinSdk(int minSdk);

    public abstract Builder setMaxSdk(int maxSdk);

    public abstract Builder setHasShadowOf(boolean hasShadowOf);

    public abstract Builder setDeprecated(boolean deprecated);

    public abstract Builder setTypeParameters(String typeParameters);

    public abstract Builder setTypeArguments(String typeArguments);

    public abstract Builder setResetters(List<String> resetters);

    public abstract ShadowInfo build();
  }
}
