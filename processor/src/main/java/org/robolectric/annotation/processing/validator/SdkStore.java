package org.robolectric.annotation.processing.validator;

import static com.google.auto.common.MoreElements.isAnnotationPresent;
import static org.robolectric.annotation.Implementation.DEFAULT_SDK;
import static org.robolectric.annotation.processing.validator.ImplementsValidator.CONSTRUCTOR_METHOD_NAME;
import static org.robolectric.annotation.processing.validator.ImplementsValidator.RETURN_TYPE_MISMATCH;
import static org.robolectric.annotation.processing.validator.ImplementsValidator.STATIC_INITIALIZER_METHOD_NAME;

import com.google.common.collect.ImmutableList;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.signature.SignatureReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.util.TraceSignatureVisitor;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Filter;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.InDevelopment;
import org.robolectric.versioning.VersionCalculator;
import org.robolectric.versioning.VersionCalculator.SdkInfo;

/** Encapsulates a collection of Android framework jars. */
public class SdkStore {

  private static final String VALID_CLASS_NAME_ANNOTATION_CHARS = "^\\[?[a-zA-Z0-9_$.]+;?$";

  private final Set<Sdk> sdks = new TreeSet<>();
  private boolean loaded = false;

  /** Should only ever be needed for android platform development */
  private final boolean loadFromClasspath;

  private final String overrideSdkLocation;
  private final SdkInfo overrideSdkInfo;
  private final String sdksFile;

  /** */
  public SdkStore(
      String sdksFile,
      boolean loadFromClasspath,
      String overrideSdkLocation,
      SdkInfo overrideSdkInfo) {
    this.sdksFile = sdksFile;
    this.loadFromClasspath = loadFromClasspath;
    this.overrideSdkLocation = overrideSdkLocation;
    this.overrideSdkInfo = overrideSdkInfo;
  }

  /**
   * Used to look up matching sdks for a declared shadow class. Needed to then find the class from
   * the underlying sdks for comparison in the ImplementsValidator.
   */
  List<Sdk> sdksMatching(int classMinSdk, int classMaxSdk) {
    loadSdksOnce();
    List<Sdk> matchingSdks = new ArrayList<>();
    for (Sdk sdk : sdks) {
      int sdkInt = sdk.sdkInfo.apiLevel;
      if (sdkInt >= classMinSdk && (sdkInt <= classMaxSdk || classMaxSdk == -1)) {
        matchingSdks.add(sdk);
      }
    }
    return matchingSdks;
  }

  /** Returns whether any of the SDKs has the class with this binary name. */
  boolean hasClass(String binaryName) {
    loadSdksOnce();
    return sdks.stream().anyMatch(sdk -> sdk.getClassInfo(binaryName) != null);
  }

  List<Sdk> sdksMatching(Implementation implementation, int classMinSdk, int classMaxSdk) {
    loadSdksOnce();
    int minSdk = implementation == null ? DEFAULT_SDK : implementation.minSdk();
    int maxSdk = implementation == null ? -1 : implementation.maxSdk();
    return sdksMatching(minSdk, maxSdk, classMinSdk, classMaxSdk);
  }

  List<Sdk> sdksMatching(Filter filter, int classMinSdk, int classMaxSdk) {
    loadSdksOnce();
    int minSdk = filter == null ? DEFAULT_SDK : filter.minSdk();
    int maxSdk = filter == null ? -1 : filter.maxSdk();
    return sdksMatching(minSdk, maxSdk, classMinSdk, classMaxSdk);
  }

  private List<Sdk> sdksMatching(int minSdk, int maxSdk, int classMinSdk, int classMaxSdk) {
    if (minSdk == DEFAULT_SDK) {
      minSdk = 0;
    }
    if (classMinSdk > minSdk) {
      minSdk = classMinSdk;
    }

    if (maxSdk == -1) {
      maxSdk = Integer.MAX_VALUE;
    }
    if (classMaxSdk != -1 && classMaxSdk < maxSdk) {
      maxSdk = classMaxSdk;
    }

    List<Sdk> matchingSdks = new ArrayList<>();
    for (Sdk sdk : sdks) {
      int sdkInt = sdk.sdkInfo.apiLevel;
      if (sdkInt >= minSdk && sdkInt <= maxSdk) {
        matchingSdks.add(sdk);
      }
    }
    return matchingSdks;
  }

  private synchronized void loadSdksOnce() {
    if (!loaded) {
      sdks.addAll(
          validateSdks(
              loadFromSources(loadFromClasspath, sdksFile, overrideSdkLocation, overrideSdkInfo)));
      loaded = true;
    }
  }

  private static List<Sdk> validateSdks(List<Sdk> sdks) {
    Set<Integer> sdkInts = new HashSet<>();
    for (Sdk sdk : sdks) {
      if (sdkInts.contains(sdk.sdkInfo.apiLevel)) {
        throw new RuntimeException(
            "Duplicate API level found in list of SDKs: " + sdk.sdkInfo.apiLevel);
      }
      sdkInts.add(sdk.sdkInfo.apiLevel);
    }
    return sdks;
  }

  /**
   * @return a list of sdk_int's to jar locations as a string, one tuple per line.
   */
  @Override
  public String toString() {
    loadSdksOnce();
    StringBuilder builder = new StringBuilder();
    builder.append("SdkStore [");
    for (Sdk sdk : sdks.stream().sorted().collect(Collectors.toList())) {
      builder
          .append("    ")
          .append(sdk.sdkInfo.apiLevel)
          .append(" : ")
          .append(sdk.path)
          .append("\n");
    }
    builder.append("]");
    return builder.toString();
  }

  /**
   * Scans the jvm properties for the command that executed it, in this command will be the
   * classpath. <br>
   * <br>
   * Scans all jars on the classpath for the first one with a /build.prop on resource. This is
   * assumed to be the sdk that the processor is running with.
   *
   * @return the detected sdk location.
   */
  private static String compilationSdkTarget() {
    String cmd = System.getProperty("sun.java.command");
    Pattern pattern = Pattern.compile("((-cp)|(-classpath))\\s(?<cp>[a-zA-Z-_0-9\\-:/.]*)");
    Matcher matcher = pattern.matcher(cmd);
    if (matcher.find()) {
      String classpathString = matcher.group("cp");
      String[] cp = classpathString.split(":", 0);
      for (String fileStr : cp) {
        try (JarFile jarFile = new JarFile(fileStr)) {
          ZipEntry entry = jarFile.getEntry("build.prop");
          if (entry != null) {
            return fileStr;
          }
        } catch (IOException ioe) {
          System.out.println("Error detecting compilation SDK: " + ioe.getMessage());
          ioe.printStackTrace();
        }
      }
    }
    return null;
  }

  /**
   * Returns a list of sdks to process, either the compilation's classpaths sdk in a list of size
   * one, or the list of sdks in a sdkFile. This should not be needed unless building in the android
   * codebase. Otherwise, should prefer using the sdks.txt and the released jars.
   *
   * @param localSdk validate sdk found in compile time classpath, takes precedence over sdkFile
   * @param sdkFileName the sdkFile name, may be null, or empty
   * @param overrideSdkLocation if provided overrides the default lookup of the localSdk, iff
   *     localSdk is on.
   * @return a list of sdks to check with annotation processing validators.
   */
  private static ImmutableList<Sdk> loadFromSources(
      boolean localSdk, String sdkFileName, String overrideSdkLocation, SdkInfo overrideSdkInfo) {
    if (localSdk) {
      if (overrideSdkLocation != null) {
        Sdk sdk = new Sdk(overrideSdkLocation, overrideSdkInfo);
        return ImmutableList.of(sdk);
      } else {
        String target = compilationSdkTarget();
        if (target != null) {
          Sdk sdk = new Sdk(target);
          // We don't want to test released versions in Android source tree.
          return sdk.sdkInfo.isReleased ? ImmutableList.of() : ImmutableList.of(sdk);
        }
      }
    }
    if (sdkFileName == null || Files.notExists(Paths.get(sdkFileName))) {
      return ImmutableList.of();
    }
    try (InputStream resIn = Files.newInputStream(Paths.get(sdkFileName))) {
      BufferedReader in =
          new BufferedReader(new InputStreamReader(resIn, Charset.defaultCharset()));
      List<Sdk> sdks = new ArrayList<>();
      String line;
      while ((line = in.readLine()) != null) {
        if (!line.startsWith("#")) {
          sdks.add(new Sdk(line));
        }
      }
      return ImmutableList.copyOf(sdks);
    } catch (IOException e) {
      throw new RuntimeException("failed reading " + sdkFileName, e);
    }
  }

  private static String canonicalize(TypeMirror typeMirror) {
    if (typeMirror instanceof TypeVariable) {
      return ((TypeVariable) typeMirror).getUpperBound().toString();
    } else if (typeMirror instanceof ArrayType) {
      return canonicalize(((ArrayType) typeMirror).getComponentType()) + "[]";
    } else {
      return typeMirror.toString();
    }
  }

  private static String typeWithoutGenerics(String paramType) {
    return paramType.replaceAll("<.*", "");
  }

  static class Sdk implements Comparable<Sdk> {
    private static final ClassInfo NULL_CLASS_INFO = new ClassInfo();

    private final String path;
    private final JarFile jarFile;
    final VersionCalculator.SdkInfo sdkInfo;
    private final Map<String, ClassInfo> classInfos = new HashMap<>();
    private static File tempDir;

    Sdk(String path) {
      this(path, null);
    }

    Sdk(String path, SdkInfo overrideSdkInfo) {
      this.path = path;
      if (path.startsWith("classpath:") || path.endsWith(".jar")) {
        this.jarFile = ensureJar();
      } else {
        this.jarFile = null;
      }
      if (overrideSdkInfo != null) {
        this.sdkInfo = overrideSdkInfo;
      } else {
        this.sdkInfo = new VersionCalculator().calculateSdkInfo(Objects.requireNonNull(jarFile));
      }
    }

    /**
     * Matches an {@code @Implementation} method against the framework method for this SDK.
     *
     * @param sdkClassName the framework class being shadowed
     * @param methodElement the {@code @Implementation} method declaration to check
     * @param allowInDev whether to allow development-only SDK APIs
     * @return a string describing any problems with this method, or null if it checks out.
     */
    public String verifyMethod(
        String sdkClassName, ExecutableElement methodElement, boolean allowInDev) {
      ClassInfo classInfo = getClassInfo(sdkClassName);

      // Probably should not be reachable
      if (classInfo == null
          && !suppressWarnings(methodElement.getEnclosingElement(), null, allowInDev)) {
        return null;
      }

      MethodExtraInfo sdkMethod = classInfo.findMethod(methodElement);
      if (sdkMethod == null && !suppressWarnings(methodElement, null, allowInDev)) {
        return "No method " + methodElement + " in " + sdkClassName;
      }
      if (sdkMethod != null) {
        String mismatch = signatureMismatch(methodElement, sdkMethod);
        // A static method can't stand in for an instance method or vice versa on any SDK, since
        // binding the shadow method fails, so that mismatch can't be suppressed.
        if (mismatch != null
            && (new MethodExtraInfo(methodElement).isStatic != sdkMethod.isStatic
                || !suppressWarnings(methodElement, RETURN_TYPE_MISMATCH, allowInDev))) {
          return mismatch;
        }
      }

      return null;
    }

    /**
     * Returns how an {@code @Implementation} method's signature differs from the framework method's
     * for this SDK, regardless of any suppression, or null if the signatures match or this SDK has
     * no such method.
     */
    String signatureMismatch(String sdkClassName, ExecutableElement methodElement) {
      ClassInfo classInfo = getClassInfo(sdkClassName);
      MethodExtraInfo sdkMethod = classInfo == null ? null : classInfo.findMethod(methodElement);
      return sdkMethod == null ? null : signatureMismatch(methodElement, sdkMethod);
    }

    /** Returns whether this SDK's framework class has the method {@code methodElement} shadows. */
    boolean hasMethod(String sdkClassName, ExecutableElement methodElement) {
      ClassInfo classInfo = getClassInfo(sdkClassName);
      return classInfo != null && classInfo.findMethod(methodElement) != null;
    }

    private static String signatureMismatch(
        ExecutableElement methodElement, MethodExtraInfo sdkMethod) {
      MethodExtraInfo implMethod = new MethodExtraInfo(methodElement);
      if (sdkMethod.equals(implMethod)) {
        return null;
      }
      String annotationName =
          isAnnotationPresent(methodElement, Filter.class) ? "@Filter" : "@Implementation";
      if (implMethod.isStatic != sdkMethod.isStatic) {
        return annotationName
            + " for "
            + methodElement.getSimpleName()
            + " is "
            + (implMethod.isStatic ? "static" : "not static")
            + " unlike the SDK method";
      }
      if (!implMethod.returnType.equals(sdkMethod.returnType)
          // @Filter methods are allowed to return void regardless of SDK return type.
          && !(isAnnotationPresent(methodElement, Filter.class)
              && Objects.equals(implMethod.returnType, "void"))) {
        return annotationName
            + " for "
            + methodElement.getSimpleName()
            + " has a return type of "
            + implMethod.returnType
            + ", not "
            + sdkMethod.returnType
            + " as in the SDK method";
      }
      return null;
    }

    /**
     * Warnings (or potentially Errors, depending on processing flags) can be suppressed in one of
     * two ways, either with @SuppressWarnings("robolectric.<warningName>"), or with
     * the @InDevelopment annotation, if and only the target Sdk is in development.
     *
     * @param annotatedElement element to inspect for annotations
     * @param warningName the name of the warning, if null, @InDevelopment will still be honored.
     * @return true if the warning should be suppressed, else false
     */
    boolean suppressWarnings(Element annotatedElement, String warningName, boolean allowInDev) {
      SuppressWarnings[] suppressWarnings =
          annotatedElement.getAnnotationsByType(SuppressWarnings.class);
      for (SuppressWarnings suppression : suppressWarnings) {
        for (String name : suppression.value()) {
          if (warningName != null && warningName.equals(name)) {
            return true;
          }
        }
      }
      InDevelopment[] inDev = annotatedElement.getAnnotationsByType(InDevelopment.class);
      // Marked in development, sdk is not released, or is the last release (which may still be
      // marked unreleased in g/main aosp/main.
      return allowInDev && inDev.length > 0 && !sdkInfo.isReleased;
    }

    /**
     * Load and analyze bytecode for the specified class, with caching.
     *
     * @param name the name of the class to analyze
     * @return information about the methods in the specified class
     */
    synchronized ClassInfo getClassInfo(String name) {
      ClassInfo classInfo = classInfos.get(name);
      if (classInfo == null) {
        ClassNode classNode = loadClassNode(name);

        if (classNode == null) {
          classInfos.put(name, NULL_CLASS_INFO);
        } else {
          classInfo = new ClassInfo(classNode);
          classInfos.put(name, classInfo);
        }
      }

      return classInfo == NULL_CLASS_INFO ? null : classInfo;
    }

    private JarFile ensureJar() {
      try {
        if (path.startsWith("classpath:")) {
          return new JarFile(copyResourceToFile(URI.create(path).getSchemeSpecificPart()));
        } else {
          return new JarFile(path);
        }

      } catch (IOException e) {
        throw new RuntimeException("failed to open SDK at " + path, e);
      }
    }

    private static File copyResourceToFile(String resourcePath) throws IOException {
      if (tempDir == null) {
        File tempFile = File.createTempFile("prefix", "suffix");
        tempFile.deleteOnExit();
        tempDir = tempFile.getParentFile();
      }
      try (InputStream jarIn = SdkStore.class.getClassLoader().getResourceAsStream(resourcePath)) {
        if (jarIn == null) {
          throw new RuntimeException("SDK " + resourcePath + " not found");
        }
        File outFile = new File(tempDir, new File(resourcePath).getName());
        outFile.deleteOnExit();
        try (FileOutputStream jarOut = new FileOutputStream(outFile)) {
          byte[] buffer = new byte[4096];
          int len;
          while ((len = jarIn.read(buffer)) != -1) {
            jarOut.write(buffer, 0, len);
          }
        }

        return outFile;
      }
    }

    private ClassNode loadClassNode(String name) {
      String classFileName = name.replace('.', '/') + ".class";
      Supplier<InputStream> inputStreamSupplier = null;

      if (jarFile != null) {
        // working with a jar file.
        ZipEntry entry = jarFile.getEntry(classFileName);
        if (entry == null) {
          return null;
        }
        inputStreamSupplier =
            () -> {
              try {
                return jarFile.getInputStream(entry);
              } catch (IOException ioe) {
                throw new RuntimeException("could not read zip entry", ioe);
              }
            };
      } else {
        // working with an exploded path location.
        Path working = Path.of(path, classFileName);
        File classFile = working.toFile();
        if (classFile.isFile()) {
          inputStreamSupplier =
              () -> {
                try {
                  return Files.newInputStream(classFile.toPath());
                } catch (IOException ioe) {
                  throw new RuntimeException("could not read file in path " + working, ioe);
                }
              };
        }
      }
      if (inputStreamSupplier == null) {
        return null;
      }
      try (InputStream inputStream = inputStreamSupplier.get()) {
        ClassReader classReader = new ClassReader(inputStream);
        ClassNode classNode = new ClassNode();
        classReader.accept(
            classNode, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return classNode;
      } catch (IOException e) {
        throw new RuntimeException("failed to analyze " + classFileName + " in " + path, e);
      }
    }

    @Override
    public int compareTo(Sdk sdk) {
      return sdk.sdkInfo.apiLevel - sdkInfo.apiLevel;
    }
  }

  static class ClassInfo {
    private final Map<MethodInfo, MethodExtraInfo> methods = new HashMap<>();
    private final String signature;
    private final int access;

    private ClassInfo() {
      signature = "";
      access = 0;
    }

    public ClassInfo(ClassNode classNode) {
      access = getAccess(classNode);
      if (classNode.signature != null) {
        TraceSignatureVisitor signatureVisitor = new TraceSignatureVisitor(0);
        new SignatureReader(classNode.signature).accept(signatureVisitor);
        signature = stripExtends(signatureVisitor.getDeclaration());
      } else {
        signature = "";
      }
      for (MethodNode method : classNode.methods) {
        MethodInfo methodInfo = new MethodInfo(method);
        MethodExtraInfo methodExtraInfo = new MethodExtraInfo(method);
        methods.put(methodInfo, methodExtraInfo);
      }
    }

    /**
     * In order to compare typeMirror derived strings of Type parameters, ie `{@code Clazz<X extends
     * Y>}` from a class definition, with a asm bytecode read string of the same, any extends info
     * is not supplied by type parameters, but is by asm class readers `{@code Clazz<X extends Y>
     * extends Clazz1}`.
     *
     * <p>This method can strip any extra information `{@code extends Clazz1}`, from a Generics type
     * parameter string provided by asm byte code readers.
     */
    private static String stripExtends(String asmTypeSuffix) {
      int count = 0;
      for (int loc = 0; loc < asmTypeSuffix.length(); loc++) {
        char c = asmTypeSuffix.charAt(loc);
        if (c == '<') {
          count += 1;
        } else if (c == '>') {
          count -= 1;
        }
        if (count == 0) {
          return asmTypeSuffix.substring(0, loc + 1).trim();
        }
      }
      return "";
    }

    /**
     * Returns the access flags of a class. For nested classes, the flags are read from the {@code
     * InnerClasses} attribute, because the class file flags don't contain {@code private} and
     * {@code protected}.
     */
    private static int getAccess(ClassNode classNode) {
      for (InnerClassNode innerClass : classNode.innerClasses) {
        if (innerClass.name.equals(classNode.name)) {
          return innerClass.access;
        }
      }
      return classNode.access;
    }

    int getAccess() {
      return access;
    }

    MethodExtraInfo findMethod(ExecutableElement methodElement) {
      MethodInfo methodInfo = new MethodInfo(methodElement);

      MethodExtraInfo methodExtraInfo = methods.get(methodInfo);
      return methodExtraInfo;
    }

    String getSignature() {
      return signature;
    }
  }

  static class MethodInfo {
    private final String name;
    private final List<String> paramTypes = new ArrayList<>();

    /** Create a MethodInfo from ASM in-memory representation (an Android framework method). */
    public MethodInfo(MethodNode method) {
      this.name = method.name;
      for (Type type : Type.getArgumentTypes(method.desc)) {
        paramTypes.add(normalize(type));
      }
    }

    /** Create a MethodInfo from AST (an @Implementation method in a shadow class). */
    public MethodInfo(ExecutableElement methodElement) {
      this.name = cleanMethodName(methodElement);

      for (VariableElement variableElement : methodElement.getParameters()) {
        TypeMirror varTypeMirror = variableElement.asType();
        String paramType = canonicalize(varTypeMirror);

        // If parameter is annotated with @ClassName, then use the indicated type instead.
        ClassName className = variableElement.getAnnotation(ClassName.class);
        if (className != null) {
          if (!className.value().matches(VALID_CLASS_NAME_ANNOTATION_CHARS)) {
            throw new RuntimeException(
                "Invalid @ClassName annotation '"
                    + paramType
                    + "' in "
                    + methodElement.getEnclosingElement().getSimpleName()
                    + "."
                    + methodElement.getSimpleName());
          }
          paramType = className.value();
          if (paramType.startsWith("[")) {
            // Convert an array type descriptor to a Java class name.
            // e.g. '[java.lang.String;'-> 'java.lang.String[]'
            paramType = Type.getType(paramType).getClassName();
          }
          paramType = paramType.replace('$', '.');
        }

        String paramTypeWithoutGenerics = typeWithoutGenerics(paramType);
        paramTypes.add(paramTypeWithoutGenerics);
      }
    }

    private static String cleanMethodName(ExecutableElement methodElement) {
      String name = methodElement.getSimpleName().toString();
      if (CONSTRUCTOR_METHOD_NAME.equals(name)) {
        return "<init>";
      } else if (STATIC_INITIALIZER_METHOD_NAME.equals(name)) {
        return "<clinit>";
      } else {
        Implementation implementation = methodElement.getAnnotation(Implementation.class);
        Filter filter = methodElement.getAnnotation(Filter.class);
        String methodName = "";
        if (implementation != null) {
          methodName = implementation.methodName();
        } else if (filter != null) {
          methodName = filter.methodName();
        }
        methodName = methodName == null ? "" : methodName.trim();
        if (methodName.isEmpty()) {
          return name;
        } else {
          return methodName;
        }
      }
    }

    @Override
    public boolean equals(Object o) {
      if (this == o) {
        return true;
      }
      if (!(o instanceof MethodInfo)) {
        return false;
      }
      MethodInfo that = (MethodInfo) o;
      return Objects.equals(name, that.name) && Objects.equals(paramTypes, that.paramTypes);
    }

    @Override
    public int hashCode() {
      return Objects.hash(name, paramTypes);
    }

    @Override
    public String toString() {
      return "MethodInfo{name='" + name + "', paramTypes=" + paramTypes + '}';
    }
  }

  private static String normalize(Type type) {
    return type.getClassName().replace('$', '.');
  }

  static class MethodExtraInfo {
    private final boolean isStatic;
    private final String returnType;

    /** Create a MethodExtraInfo from ASM in-memory representation (an Android framework method). */
    public MethodExtraInfo(MethodNode method) {
      this.isStatic = (method.access & Opcodes.ACC_STATIC) != 0;
      this.returnType = typeWithoutGenerics(normalize(Type.getReturnType(method.desc)));
    }

    /** Create a MethodExtraInfo from AST (an @Implementation method in a shadow class). */
    public MethodExtraInfo(ExecutableElement methodElement) {
      this.isStatic = methodElement.getModifiers().contains(Modifier.STATIC);

      TypeMirror rtType = methodElement.getReturnType();
      String rt = canonicalize(rtType);
      // If return type is annotated with @ClassName, then use the indicated type instead.
      List<? extends AnnotationMirror> annotationMirrors = rtType.getAnnotationMirrors();
      for (AnnotationMirror am : annotationMirrors) {
        if (am.getAnnotationType().toString().equals(ClassName.class.getName())) {
          Map<? extends ExecutableElement, ? extends AnnotationValue> annotationEntries =
              am.getElementValues();
          Set<? extends ExecutableElement> keys = annotationEntries.keySet();
          for (ExecutableElement key : keys) {
            if ("value()".equals(key.toString())) {
              AnnotationValue annotationValue = annotationEntries.get(key);
              rt = annotationValue.getValue().toString().replace('$', '.');
              break;
            }
          }
          break;
        }
      }
      this.returnType = typeWithoutGenerics(rt);
    }

    @Override
    public boolean equals(Object o) {
      if (this == o) {
        return true;
      }
      if (!(o instanceof MethodExtraInfo)) {
        return false;
      }
      MethodExtraInfo that = (MethodExtraInfo) o;
      return isStatic == that.isStatic && Objects.equals(returnType, that.returnType);
    }

    @Override
    public int hashCode() {
      return Objects.hash(isStatic, returnType);
    }
  }
}
