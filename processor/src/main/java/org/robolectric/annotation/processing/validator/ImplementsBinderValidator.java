package org.robolectric.annotation.processing.validator;

import com.google.auto.common.MoreElements;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import org.robolectric.annotation.processing.Helpers;
import org.robolectric.annotation.processing.RobolectricModel;
import org.robolectric.annotation.processing.validator.ImplementsValidator.SdkCheckMode;

/** Validator that checks usages of {@link org.robolectric.annotation.ImplementsBinder}. */
public class ImplementsBinderValidator extends Validator {

  static final String IMPLEMENTS_BINDER_CLASS = "org.robolectric.annotation.ImplementsBinder";

  private final SdkMethodChecker sdkMethodChecker;

  public ImplementsBinderValidator(
      RobolectricModel model,
      ProcessingEnvironment env,
      SdkCheckMode sdkCheckMode,
      SdkStore sdkStore,
      boolean allowInDev) {
    super(model, env, IMPLEMENTS_BINDER_CLASS);
    this.sdkMethodChecker = new SdkMethodChecker(messager, sdkCheckMode, sdkStore, allowInDev);
  }

  @Override
  public Void visitType(TypeElement implementation, Element parent) {
    if (implementation.getEnclosingElement().getKind() == ElementKind.CLASS
        && !implementation.getModifiers().contains(Modifier.STATIC)) {
      error("inner @ImplementsBinder classes must be static");
    }

    AnnotationMirror annotation = getCurrentAnnotation();
    TypeMirror value =
        Helpers.getAnnotationTypeMirrorValue(
            Helpers.getAnnotationTypeMirrorValue(annotation, "value"));
    if (value == null) {
      // The interface couldn't be resolved, which the compiler reports.
      return null;
    }
    Element binderInterface = types.asElement(value);
    if (binderInterface == null || binderInterface.getKind() != ElementKind.INTERFACE) {
      error("@ImplementsBinder: <value> must be an interface");
      return null;
    }

    TypeElement interfaceType = MoreElements.asType(binderInterface);
    model.addBinderImplementation(interfaceType, implementation);

    String interfaceName = elements.getBinaryName(interfaceType).toString();
    int minSdk = getSdk(annotation, "minSdk");
    int maxSdk = getSdk(annotation, "maxSdk");
    for (ExecutableElement method : ElementFilter.methodsIn(implementation.getEnclosedElements())) {
      sdkMethodChecker.check(interfaceName, method, minSdk, maxSdk);
    }
    return null;
  }

  private static int getSdk(AnnotationMirror annotation, String name) {
    AnnotationValue value = Helpers.getAnnotationTypeMirrorValue(annotation, name);
    return value == null ? -1 : Helpers.getAnnotationIntValue(value);
  }
}
