package org.robolectric.annotation.processing;

import com.google.common.annotations.VisibleForTesting;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.Filer;
import javax.annotation.processing.ProcessingEnvironment;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.annotation.processing.SupportedOptions;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.TypeElement;
import javax.tools.FileObject;
import javax.tools.StandardLocation;
import org.robolectric.annotation.processing.generator.ShadowProviderGenerator;
import org.robolectric.annotation.processing.validator.ClassNameValidator;
import org.robolectric.annotation.processing.validator.FilterValidator;
import org.robolectric.annotation.processing.validator.ImplementationValidator;
import org.robolectric.annotation.processing.validator.ImplementsValidator;
import org.robolectric.annotation.processing.validator.ImplementsValidator.SdkCheckMode;
import org.robolectric.annotation.processing.validator.MinCompileSdk;
import org.robolectric.annotation.processing.validator.RealObjectValidator;
import org.robolectric.annotation.processing.validator.ResetterValidator;
import org.robolectric.annotation.processing.validator.SdkStore;
import org.robolectric.annotation.processing.validator.Validator;
import org.robolectric.versioning.VersionCalculator.SdkInfo;

/** Annotation processor entry point for Robolectric annotations. */
@SupportedOptions({
  RobolectricProcessor.PACKAGE_OPT,
  RobolectricProcessor.SHOULD_INSTRUMENT_PKG_OPT
})
@SupportedAnnotationTypes("org.robolectric.annotation.*")
public class RobolectricProcessor extends AbstractProcessor {
  static final String PACKAGE_OPT = "org.robolectric.annotation.processing.shadowPackage";
  static final String SHOULD_INSTRUMENT_PKG_OPT =
      "org.robolectric.annotation.processing.shouldInstrumentPackage";
  static final String SDK_CHECK_MODE = "org.robolectric.annotation.processing.sdkCheckMode";
  private static final String SDKS_FILE = "org.robolectric.annotation.processing.sdks";
  private static final String DISABLE_INDEVELOPMENT =
      "org.robolectric.annotation.processing.disableInDevelopment";

  /**
   * The {@code android.jar} of the oldest {@code compileSdk} that the shadows have to work with.
   */
  private static final String MIN_COMPILE_SDK_JAR =
      "org.robolectric.annotation.processing.minCompileSdkJar";

  /** required for Android Development. */
  private static final String VALIDATE_COMPILE_SDKS =
      "org.robolectric.annotation.processing.validateCompileSdk";

  private static final String PRIORITY = "org.robolectric.annotation.processing.priority";

  private RobolectricModel model;
  private String shadowPackage;
  private boolean shouldInstrumentPackages;
  private int priority;
  private String minCompileSdkJar;
  private ImplementsValidator.SdkCheckMode sdkCheckMode;
  private String sdksFile;
  private Map<String, String> options;
  private boolean generated = false;
  private final Map<TypeElement, Validator> elementValidators = new HashMap<>(13);
  private boolean validateCompiledSdk;
  private boolean allowInDev;
  private String overrideSdkLocation;
  private SdkInfo overrideSdkInfo;

  /** Default constructor. */
  public RobolectricProcessor() {}

  /**
   * Constructor to use for testing passing options in. Only necessary until compile-testing
   * supports passing options in.
   *
   * @param options simulated options that would ordinarily be passed in the {@link
   *     ProcessingEnvironment}.
   */
  @VisibleForTesting
  public RobolectricProcessor(Map<String, String> options) {
    this(options, null, null);
  }

  public RobolectricProcessor(
      Map<String, String> options, String overrideSdkLocation, SdkInfo overrideSdkInfo) {
    processOptions(options);
    this.overrideSdkLocation = overrideSdkLocation;
    this.overrideSdkInfo = overrideSdkInfo;
  }

  @Override
  public synchronized void init(ProcessingEnvironment environment) {
    super.init(environment);
    processOptions(environment.getOptions());
    model = new RobolectricModel(environment);

    SdkStore sdkStore =
        new SdkStore(sdksFile, validateCompiledSdk, overrideSdkLocation, overrideSdkInfo);

    MinCompileSdk minCompileSdk = new MinCompileSdk(minCompileSdkJar);

    addValidator(new ClassNameValidator(model, environment, sdkStore, minCompileSdk));
    addValidator(new ImplementationValidator(model, environment));
    addValidator(new FilterValidator(model, environment));
    addValidator(
        new ImplementsValidator(
            model, environment, sdkCheckMode, sdkStore, minCompileSdk, allowInDev));
    addValidator(new RealObjectValidator(model, environment));
    addValidator(new ResetterValidator(model, environment));
  }

  @Override
  public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
    for (TypeElement annotation : annotations) {
      Validator validator = elementValidators.get(annotation);
      if (validator != null) {
        for (Element elem : roundEnv.getElementsAnnotatedWith(annotation)) {
          validator.visit(elem, elem.getEnclosingElement());
        }
      }
    }

    if (!generated) {
      ShadowProviderGenerator generator =
          new ShadowProviderGenerator(
              model.getShadows(), shadowPackage, shouldInstrumentPackages, priority);
      Filer filer = processingEnv.getFiler();
      try {
        write(
            filer.createSourceFile(shadowPackage + '.' + ShadowProviderGenerator.GEN_CLASS),
            generator.generate());
        write(
            filer.createResource(
                StandardLocation.CLASS_OUTPUT, "", ShadowProviderGenerator.SERVICE_FILE),
            generator.generateServiceFile());
      } catch (IOException e) {
        throw new UncheckedIOException("Failed to write the shadow provider", e);
      }
      generated = true;
    }
    return false;
  }

  private static void write(FileObject file, String content) throws IOException {
    try (Writer writer = file.openWriter()) {
      writer.write(content);
    }
  }

  private void addValidator(Validator v) {
    elementValidators.put(v.getAnnotationType(), v);
  }

  private void processOptions(Map<String, String> options) {
    if (this.options == null) {
      this.options = options;
      this.shadowPackage = options.get(PACKAGE_OPT);
      this.shouldInstrumentPackages =
          !"false".equalsIgnoreCase(options.get(SHOULD_INSTRUMENT_PKG_OPT));
      this.sdkCheckMode =
          SdkCheckMode.valueOf(
              options.getOrDefault(SDK_CHECK_MODE, "WARN").toUpperCase(Locale.ROOT));
      this.validateCompiledSdk =
          "true".equalsIgnoreCase(options.getOrDefault(VALIDATE_COMPILE_SDKS, "false"));
      this.sdksFile = getSdksFile(options, SDKS_FILE);
      this.priority = Integer.parseInt(options.getOrDefault(PRIORITY, "0"));
      this.minCompileSdkJar = options.get(MIN_COMPILE_SDK_JAR);
      this.allowInDev =
          !"true".equalsIgnoreCase(options.getOrDefault(DISABLE_INDEVELOPMENT, "false"));
      if (this.shadowPackage == null) {
        throw new IllegalArgumentException("no package specified for " + PACKAGE_OPT);
      }
    }
  }

  /**
   * Extendable to support Bazel environments, where the sdks file is generated as a build artifact.
   */
  protected String getSdksFile(Map<String, String> options, String sdksFileParam) {
    return options.get(sdksFileParam);
  }

  @Override
  public SourceVersion getSupportedSourceVersion() {
    return SourceVersion.latest();
  }
}
