package org.robolectric.annotation.processing;

import static java.util.stream.Collectors.joining;

import com.google.auto.common.MoreElements;
import com.google.auto.common.MoreTypes;
import com.google.common.collect.ImmutableList;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import org.robolectric.annotation.Implements;

/** Collects the shadows that the validators find, as {@link ShadowInfo}s. */
public class RobolectricModel {
  private final Helpers helpers;
  private final Map<TypeElement, ShadowInfo.Builder> shadows = new HashMap<>();
  private final Map<TypeElement, String> resetters = new HashMap<>();
  private final Map<String, String> binderImplementations = new HashMap<>();

  RobolectricModel(ProcessingEnvironment environment) {
    this.helpers = new Helpers(environment);
  }

  /** Adds a shadow of a public class in the current SDK. */
  public void addShadowType(
      TypeElement shadowType, TypeElement actualType, @Nullable TypeElement pickerType) {
    List<String> typeParameters = new ArrayList<>();
    for (TypeParameterElement typeParam : actualType.getTypeParameters()) {
      List<TypeMirror> bounds = helpers.getExplicitBounds(typeParam);
      typeParameters.add(
          typeParam
              + (bounds.isEmpty() ? "" : " extends ")
              + bounds.stream().map(TypeMirror::toString).collect(joining(" & ")));
    }
    addShadow(shadowType, helpers.getBinaryName(actualType), pickerType)
        .setActualPackage(helpers.getPackageOf(actualType))
        .setHasShadowOf(hasShadowOf(shadowType))
        .setTypeParameters(asList(typeParameters))
        .setTypeArguments(asList(actualType.getTypeParameters()));
  }

  /** Adds a shadow of a class that may not be public or in the current SDK. */
  public void addExtraShadow(
      TypeElement shadowType, String actualBinaryName, @Nullable TypeElement pickerType) {
    addShadow(shadowType, actualBinaryName, pickerType);
  }

  public void addResetter(TypeElement shadowType, ExecutableElement resetter) {
    resetters.put(shadowType, resetter.getSimpleName().toString());
  }

  public void addBinderImplementation(TypeElement binderInterface, TypeElement implementation) {
    binderImplementations.put(
        helpers.getBinaryName(implementation), helpers.getBinaryName(binderInterface));
  }

  /** Returns the {@code @ImplementsBinder} classes, and the binder interface each implements. */
  Map<String, String> getBinderImplementations() {
    return binderImplementations;
  }

  ImmutableList<ShadowInfo> getShadows() {
    resetters.forEach((shadowType, resetter) -> {
      ShadowInfo.Builder shadow = shadows.get(shadowType);
      if (shadow != null) {
        shadow.setResetters(ImmutableList.of(resetter));
      }
    });
    return shadows.values().stream()
        .map(ShadowInfo.Builder::build)
        .collect(ImmutableList.toImmutableList());
  }

  private ShadowInfo.Builder addShadow(
      TypeElement shadowType, String actualBinaryName, @Nullable TypeElement pickerType) {
    Implements implementsAnnotation = shadowType.getAnnotation(Implements.class);
    ShadowInfo.Builder shadow =
        ShadowInfo.builder()
            .setShadowBinaryName(helpers.getBinaryName(shadowType))
            .setActualBinaryName(actualBinaryName)
            .setPickerBinaryName(helpers.getBinaryName(pickerType))
            .setMinSdk(implementsAnnotation.minSdk())
            .setMaxSdk(implementsAnnotation.maxSdk())
            .setDeprecated(MoreElements.isAnnotationPresent(shadowType, Deprecated.class));
    shadows.put(shadowType, shadow);
    return shadow;
  }

  private static String asList(List<?> typeParameters) {
    return typeParameters.isEmpty()
        ? ""
        : typeParameters.stream().map(Object::toString).collect(joining(",", "<", ">"));
  }

  private static boolean hasShadowOf(TypeElement shadowType) {
    // ShadowWindowManager is a special case. It's an empty class and the shadowed class,
    // WindowManager, is an interface. ShadowWindowManager only exists to provide
    // shadowOf(WindowManager), which returns a ShadowWindowManagerImpl. This will be removed in a
    // future version of Robolectric.
    return shadowType.getAnnotation(Implements.class).isInAndroidSdk()
        && (hasPublicMethods(shadowType)
            || shadowType.getQualifiedName().toString().endsWith("ShadowWindowManager"));
  }

  private static boolean hasPublicMethods(TypeElement type) {
    while (!type.getQualifiedName().contentEquals("java.lang.Object")) {
      for (ExecutableElement method : ElementFilter.methodsIn(type.getEnclosedElements())) {
        if (method.getModifiers().contains(Modifier.PUBLIC)
            && !method.getModifiers().contains(Modifier.STATIC)) {
          return true;
        }
      }
      if (type.getSuperclass().getKind() != TypeKind.DECLARED) {
        return false;
      }
      type = MoreTypes.asTypeElement(type.getSuperclass());
    }
    return false;
  }
}
