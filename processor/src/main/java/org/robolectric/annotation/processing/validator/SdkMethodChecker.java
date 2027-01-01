package org.robolectric.annotation.processing.validator;

import static org.robolectric.annotation.processing.validator.ImplementsValidator.RETURN_TYPE_MISMATCH;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.TreeSet;
import javax.annotation.processing.Messager;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.tools.Diagnostic.Kind;
import org.robolectric.annotation.Filter;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.processing.validator.ImplementsValidator.SdkCheckMode;

/** Checks that {@link Implementation} and {@link Filter} methods match the SDKs they apply to. */
class SdkMethodChecker {

  private final Messager messager;
  private final SdkCheckMode sdkCheckMode;
  private final Kind checkKind;
  private final SdkStore sdkStore;
  private final boolean allowInDev;

  SdkMethodChecker(
      Messager messager, SdkCheckMode sdkCheckMode, SdkStore sdkStore, boolean allowInDev) {
    this.messager = messager;
    this.sdkCheckMode = sdkCheckMode;
    this.checkKind = sdkCheckMode == SdkCheckMode.WARN ? Kind.WARNING : Kind.ERROR;
    this.sdkStore = sdkStore;
    this.allowInDev = allowInDev;
  }

  void check(
      String sdkClassName, ExecutableElement methodElement, int classMinSdk, int classMaxSdk) {
    if (sdkCheckMode == SdkCheckMode.OFF) {
      return;
    }

    Implementation implementation = methodElement.getAnnotation(Implementation.class);
    Filter filter = methodElement.getAnnotation(Filter.class);

    if (implementation != null || filter != null) {
      Problems problems = new Problems(checkKind);
      List<SdkStore.Sdk> sdks;

      if (implementation != null) {
        sdks = sdkStore.sdksMatching(implementation, classMinSdk, classMaxSdk);
      } else {
        sdks = sdkStore.sdksMatching(filter, classMinSdk, classMaxSdk);
      }

      for (SdkStore.Sdk sdk : sdks) {
        String problem = sdk.verifyMethod(sdkClassName, methodElement, allowInDev);
        if (problem != null) {
          problems.add(problem, sdk.sdkInfo.apiLevel);
        }
      }

      if (problems.any()) {
        problems.recount(messager, methodElement);
      }
      verifyReturnTypeMismatchSuppression(sdkClassName, methodElement, sdks);
    }
  }

  /**
   * Reports a {@code @SuppressWarnings("robolectric.ShadowReturnTypeMismatch")} that suppresses
   * nothing, because the method matches the SDK method on every SDK, or that suppresses a mismatch
   * on every SDK, where the method's signature is simply wrong. The suppression is only for a
   * method whose SDK signature changed between the SDKs it applies to.
   */
  private void verifyReturnTypeMismatchSuppression(
      String sdkClassName, ExecutableElement methodElement, List<SdkStore.Sdk> sdks) {
    SuppressWarnings suppressWarnings = methodElement.getAnnotation(SuppressWarnings.class);
    if (suppressWarnings == null
        || !Arrays.asList(suppressWarnings.value()).contains(RETURN_TYPE_MISMATCH)) {
      return;
    }
    int sdksWithMethod = 0;
    int sdksWithMismatch = 0;
    for (SdkStore.Sdk sdk : sdks) {
      if (sdk.hasMethod(sdkClassName, methodElement)) {
        sdksWithMethod++;
        if (sdk.signatureMismatch(sdkClassName, methodElement) != null) {
          sdksWithMismatch++;
        }
      }
    }
    if (sdksWithMethod == 0) {
      return;
    }
    if (sdksWithMismatch == 0) {
      messager.printMessage(
          checkKind,
          "Unnecessary @SuppressWarnings(\""
              + RETURN_TYPE_MISMATCH
              + "\"): "
              + methodElement.getSimpleName()
              + " matches the SDK method on every SDK",
          methodElement);
    } else if (sdksWithMismatch == sdksWithMethod) {
      messager.printMessage(
          checkKind,
          methodElement.getSimpleName()
              + " differs from the SDK method on every SDK; fix its signature instead of"
              + " suppressing "
              + RETURN_TYPE_MISMATCH,
          methodElement);
    }
  }

  static class Problems {
    private final Kind kind;
    private final Map<String, Set<Integer>> problems = new HashMap<>();

    public Problems(Kind kind) {
      this.kind = kind;
    }

    void add(String problem, int sdkInt) {
      Set<Integer> sdks = problems.computeIfAbsent(problem, k -> new TreeSet<>());
      sdks.add(sdkInt);
    }

    boolean any() {
      return !problems.isEmpty();
    }

    void recount(Messager messager, Element element) {
      for (Entry<String, Set<Integer>> e : problems.entrySet()) {
        String problem = e.getKey();
        Set<Integer> sdks = e.getValue();

        StringBuilder buf = new StringBuilder();
        buf.append(problem).append(" for ").append(sdks.size() == 1 ? "SDK " : "SDKs ");

        Integer previousSdk = null;
        Integer lastSdk = null;
        for (Integer sdk : sdks) {
          if (previousSdk == null) {
            buf.append(sdk);
          } else {
            if (previousSdk != sdk - 1) {
              buf.append("-").append(previousSdk);
              buf.append("/").append(sdk);
              lastSdk = null;
            } else {
              lastSdk = sdk;
            }
          }

          previousSdk = sdk;
        }

        if (lastSdk != null) {
          buf.append("-").append(lastSdk);
        }

        messager.printMessage(kind, buf.toString(), element);
      }
    }
  }
}
