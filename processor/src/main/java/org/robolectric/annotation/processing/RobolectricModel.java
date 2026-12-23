package org.robolectric.annotation.processing;

import static com.google.common.base.Preconditions.checkState;
import static com.google.common.collect.Maps.newHashMap;
import static com.google.common.collect.Maps.newTreeMap;
import static com.google.common.collect.Sets.newTreeSet;

import com.google.auto.common.MoreTypes;
import com.google.common.collect.HashMultimap;
import com.google.common.collect.Iterables;
import com.google.common.collect.Multimaps;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementVisitor;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVisitor;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.SimpleElementVisitor8;
import javax.lang.model.util.SimpleTypeVisitor8;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.ShadowPicker;

/** Model describing the Robolectric source file. */
public class RobolectricModel {

  private final TreeSet<String> imports;

  /** Key: name of shadow class */
  private final TreeMap<String, ShadowInfo> shadowTypes;

  private final TreeMap<String, String> extraShadowTypes;
  private final TreeMap<String, String> extraShadowPickers;

  /** Key: name of system binder class, value: name of the binder interface it implements */
  private final TreeMap<String, String> systemBinders;

  /** Key: name of shadow class */
  private final TreeMap<String, ResetterInfo> resetterMap;

  private final TreeMap<String, DocumentedPackage> documentedPackages;

  public Collection<DocumentedPackage> getDocumentedPackages() {
    return documentedPackages.values();
  }

  public RobolectricModel(
      TreeSet<String> imports,
      TreeMap<String, ShadowInfo> shadowTypes,
      TreeMap<String, String> extraShadowTypes,
      TreeMap<String, String> extraShadowPickers,
      TreeMap<String, String> systemBinders,
      TreeMap<String, ResetterInfo> resetterMap,
      Map<String, DocumentedPackage> documentedPackages) {
    this.imports = new TreeSet<>(imports);
    this.shadowTypes = new TreeMap<>(shadowTypes);
    this.extraShadowTypes = new TreeMap<>(extraShadowTypes);
    this.extraShadowPickers = new TreeMap<>(extraShadowPickers);
    this.systemBinders = new TreeMap<>(systemBinders);
    this.resetterMap = new TreeMap<>(resetterMap);
    this.documentedPackages = new TreeMap<>(documentedPackages);
  }

  private static final ElementVisitor<TypeElement, Void> TYPE_ELEMENT_VISITOR =
      new SimpleElementVisitor8<TypeElement, Void>() {
        @Override
        public TypeElement visitType(TypeElement e, Void p) {
          return e;
        }
      };

  public static class Builder {

    private final Helpers helpers;

    private final TreeSet<String> imports = newTreeSet();
    private final TreeMap<String, ShadowInfo> shadowTypes = newTreeMap();
    private final TreeMap<String, String> extraShadowTypes = newTreeMap();
    private final TreeMap<String, String> extraShadowPickers = newTreeMap();
    private final TreeMap<String, String> systemBinders = newTreeMap();
    private final TreeMap<String, ResetterInfo> resetterMap = newTreeMap();
    private final Map<String, DocumentedPackage> documentedPackages = new TreeMap<>();

    private final Map<TypeElement, TypeElement> importMap = newHashMap();
    private final Map<TypeElement, String> referentMap = newHashMap();
    private HashMultimap<String, TypeElement> typeMap = HashMultimap.create();

    Builder(ProcessingEnvironment environment) {
      this.helpers = new Helpers(environment);
    }

    public void addShadowType(
        TypeElement shadowType, TypeElement actualType, TypeElement shadowPickerType) {
      TypeElement shadowBaseType = null;
      if (shadowPickerType != null) {
        TypeMirror iface = helpers.findInterface(shadowPickerType, ShadowPicker.class);
        if (iface instanceof DeclaredType) {
          TypeMirror first = MoreTypes.asDeclared(iface).getTypeArguments().get(0);
          String baseClassName = first.toString();
          shadowBaseType = helpers.getTypeElement(baseClassName);
        }
      }
      ShadowInfo shadowInfo =
          new ShadowInfo(shadowType, actualType, shadowPickerType, shadowBaseType);

      if (shadowInfo.isInAndroidSdk()) {
        registerType(shadowInfo.shadowType);
        registerType(shadowInfo.actualType);
        registerType(shadowInfo.shadowBaseClass);
      }

      shadowTypes.put(shadowType.getQualifiedName().toString(), shadowInfo);
    }

    public void addExtraShadow(String sdkClassName, String shadowClassName) {
      extraShadowTypes.put(shadowClassName, sdkClassName);
    }

    public void addExtraShadowPicker(String sdkClassName, TypeElement pickerTypeElement) {
      extraShadowPickers.put(sdkClassName, helpers.getBinaryName(pickerTypeElement));
    }

    public void addSystemBinder(TypeElement binderInterface, TypeElement implementation) {
      systemBinders.put(
          helpers.getBinaryName(implementation), helpers.getBinaryName(binderInterface));
    }

    public void addResetter(TypeElement shadowTypeElement, ExecutableElement elem) {
      checkState(
          !resetterMap.containsKey(shadowTypeElement.getQualifiedName().toString()),
          "Trying to register a duplicate resetter on %s",
          shadowTypeElement.getQualifiedName());
      registerType(shadowTypeElement);

      resetterMap.put(
          shadowTypeElement.getQualifiedName().toString(),
          new ResetterInfo(shadowTypeElement, elem));
    }

    public void documentPackage(String name, String documentation) {
      getDocumentedPackage(name).setDocumentation(documentation);
    }

    public void documentType(TypeElement type, String documentation, List<String> imports) {
      DocumentedType documentedType = getDocumentedType(type);
      documentedType.setDocumentation(documentation);
      documentedType.imports = imports;
    }

    public void documentMethod(TypeElement shadowClass, DocumentedMethod documentedMethod) {
      DocumentedType documentedType = getDocumentedType(shadowClass);
      documentedType.methods.put(documentedMethod.getName(), documentedMethod);
    }

    private DocumentedPackage getDocumentedPackage(String name) {
      DocumentedPackage documentedPackage = documentedPackages.get(name);
      if (documentedPackage == null) {
        documentedPackage = new DocumentedPackage(name);
        documentedPackages.put(name, documentedPackage);
      }
      return documentedPackage;
    }

    private DocumentedPackage getDocumentedPackage(TypeElement type) {
      Element pkgElement = type.getEnclosingElement();
      return getDocumentedPackage(pkgElement.toString());
    }

    private DocumentedType getDocumentedType(TypeElement type) {
      DocumentedPackage documentedPackage = getDocumentedPackage(type);
      return documentedPackage.getDocumentedType(type.getQualifiedName().toString());
    }

    RobolectricModel build() {
      prepare();

      return new RobolectricModel(
          imports,
          shadowTypes,
          extraShadowTypes,
          extraShadowPickers,
          systemBinders,
          resetterMap,
          documentedPackages);
    }

    /**
     * Prepares the various derived parts of the model based on the class mappings that have been
     * registered to date.
     */
    void prepare() {
      while (!typeMap.isEmpty()) {
        final HashMultimap<String, TypeElement> nextRound = HashMultimap.create();
        for (Map.Entry<String, Set<TypeElement>> referents : Multimaps.asMap(typeMap).entrySet()) {
          final Set<TypeElement> c = referents.getValue();
          // If there is only one type left with the given simple
          // name, then
          if (c.size() == 1) {
            final TypeElement type = c.iterator().next();
            referentMap.put(type, referents.getKey());
          } else {
            for (TypeElement type : c) {
              ElementVisitor<Void, TypeElement> visitor =
                  new SimpleElementVisitor8<Void, TypeElement>() {
                    @Override
                    public Void visitType(TypeElement parent, TypeElement type) {
                      nextRound.put(parent.getSimpleName() + "." + type.getSimpleName(), type);
                      importMap.put(type, parent);
                      return null;
                    }

                    @Override
                    public Void visitPackage(PackageElement parent, TypeElement type) {
                      referentMap.put(type, type.getQualifiedName().toString());
                      importMap.remove(type);
                      return null;
                    }
                  };
              visitor.visit(importMap.get(type).getEnclosingElement(), type);
            }
          }
        }
        typeMap = nextRound;
      }

      // FIXME: check this type lookup for NPEs (and also the ones in the validators)
      Element javaLang = helpers.getPackageElement("java.lang");

      for (TypeElement imp : importMap.values()) {
        if (imp.getModifiers().contains(Modifier.PUBLIC)
            && !javaLang.equals(imp.getEnclosingElement())) {
          imports.add(imp.getQualifiedName().toString());
        }
      }

      // Other imports that the generated class needs
      imports.add("java.util.AbstractMap");
      imports.add("java.util.ArrayList");
      imports.add("java.util.Collection");
      imports.add("java.util.HashMap");
      imports.add("java.util.List");
      imports.add("java.util.Map");
      imports.add("java.util.Set");
      imports.add("java.util.HashSet");
      imports.add("org.robolectric.internal.ShadowProvider");
      imports.add("org.robolectric.shadow.api.Shadow");

      ReferentResolver referentResolver =
          new ReferentResolver() {
            @Override
            public String getReferentFor(TypeMirror typeMirror) {
              return findReferent.visit(typeMirror);
            }

            @Override
            public String getReferentFor(TypeElement type) {
              return referentMap.get(type);
            }
          };
      shadowTypes.values().forEach(shadowInfo -> shadowInfo.prepare(referentResolver, helpers));
      resetterMap
          .values()
          .forEach(resetterInfo -> {
            ShadowInfo si = shadowTypes.get(resetterInfo.shadowType.getQualifiedName().toString());
            String actualBinaryName = si != null ? si.getActualBinaryName() : null;
            if (actualBinaryName == null) {
              actualBinaryName =
                  extraShadowTypes.get(helpers.getBinaryName(resetterInfo.shadowType));
            }
            if (actualBinaryName == null) {
              actualBinaryName =
                  extraShadowTypes.get(resetterInfo.shadowType.getQualifiedName().toString());
            }
            resetterInfo.prepare(referentResolver, helpers, actualBinaryName);
          });
    }

    private void registerType(TypeElement type) {
      if (type != null && !importMap.containsKey(type)) {
        typeMap.put(type.getSimpleName().toString(), type);
        importMap.put(type, type);
        for (TypeParameterElement typeParam : type.getTypeParameters()) {
          for (TypeMirror bound : typeParam.getBounds()) {
            // FIXME: get rid of cast using a visitor
            TypeElement boundElement = TYPE_ELEMENT_VISITOR.visit(helpers.asElement(bound));
            registerType(boundElement);
          }
        }
      }
    }

    private final TypeVisitor<String, Void> findReferent =
        new SimpleTypeVisitor8<String, Void>() {
          @Override
          public String visitDeclared(DeclaredType t, Void p) {
            return referentMap.get(t.asElement());
          }
        };
  }

  public Collection<ResetterInfo> getResetters() {
    return resetterMap.values();
  }

  public Set<String> getImports() {
    return imports;
  }

  public Collection<ShadowInfo> getAllShadowTypes() {
    return shadowTypes.values();
  }

  public Map<String, String> getExtraShadowTypes() {
    return extraShadowTypes;
  }

  public Map<String, String> getExtraShadowPickers() {
    return extraShadowPickers;
  }

  public Map<String, String> getSystemBinders() {
    return systemBinders;
  }

  public Iterable<ShadowInfo> getVisibleShadowTypes() {
    return Iterables.filter(shadowTypes.values(), ShadowInfo::isInAndroidSdk);
  }

  public TreeMap<String, ShadowInfo> getShadowPickers() {
    TreeMap<String, ShadowInfo> map = new TreeMap<>();
    Iterables.filter(shadowTypes.values(), ShadowInfo::hasShadowPicker)
        .forEach(shadowInfo -> {
          String actualName = shadowInfo.getActualName();
          String shadowPickerClassName = shadowInfo.getShadowPickerBinaryName();
          ShadowInfo otherShadowInfo = map.get(actualName);
          String otherPicker =
              otherShadowInfo == null ? null : otherShadowInfo.getShadowPickerBinaryName();
          if (otherPicker != null && !otherPicker.equals(shadowPickerClassName)) {
            throw new IllegalArgumentException(
                actualName
                    + " has conflicting pickers: "
                    + shadowPickerClassName
                    + " != "
                    + otherPicker);
          } else {
            map.put(actualName, shadowInfo);
          }
        });
    return map;
  }

  public Collection<String> getShadowedPackages() {
    List<String> packages = new ArrayList<>();
    for (ShadowInfo shadowInfo : shadowTypes.values()) {
      String packageName = shadowInfo.getActualPackage();

      // org.robolectric.* should never be instrumented
      if (packageName.matches("org.robolectric(\\..*)?")) {
        continue;
      }

      packages.add(packageName);
    }
    if (packages.isEmpty()) {
      return packages;
    }
    // Remove redundant packages, e.g. remove 'android.os.storage' if 'android.os' is present.
    Collections.sort(packages);
    Iterator<String> iterator = packages.iterator();
    String cur = iterator.next();
    while (iterator.hasNext()) {
      String element = iterator.next();
      if (element.startsWith(cur)) {
        iterator.remove();
      } else {
        cur = element;
      }
    }
    return packages;
  }

  interface ReferentResolver {

    String getReferentFor(TypeMirror typeMirror);

    /**
     * Returns a plain string to be used in the generated source to identify the given type. The
     * returned string will have sufficient level of qualification in order to make the referent
     * unique for the source file.
     */
    String getReferentFor(TypeElement type);
  }

  public static class ShadowInfo {

    private final TypeElement shadowType;
    private final TypeElement actualType;
    private final TypeElement shadowPickerType;
    private final TypeElement shadowBaseClass;

    private String paramDefStr;
    private String paramUseStr;
    private String actualBinaryName;
    private String actualTypeReferent;
    private String shadowTypeReferent;
    private String actualTypePackage;
    private String shadowBinaryName;
    private String shadowPickerBinaryName;
    private String shadowBaseName;
    private boolean hasPublicMethods;

    ShadowInfo(
        TypeElement shadowType,
        TypeElement actualType,
        TypeElement shadowPickerType,
        TypeElement shadowBaseClass) {
      this.shadowType = shadowType;
      this.actualType = actualType;
      this.shadowPickerType = shadowPickerType;
      this.shadowBaseClass = shadowBaseClass;
    }

    void prepare(ReferentResolver referentResolver, Helpers helpers) {
      int paramCount = 0;
      StringBuilder paramDef = new StringBuilder("<");
      StringBuilder paramUse = new StringBuilder("<");
      for (TypeParameterElement typeParam : actualType.getTypeParameters()) {
        if (paramCount > 0) {
          paramDef.append(',');
          paramUse.append(',');
        }
        boolean first = true;
        paramDef.append(typeParam);
        paramUse.append(typeParam);
        for (TypeMirror bound : helpers.getExplicitBounds(typeParam)) {
          if (first) {
            paramDef.append(" extends ");
            first = false;
          } else {
            paramDef.append(" & ");
          }
          paramDef.append(referentResolver.getReferentFor(bound));
        }
        paramCount++;
      }

      this.paramDefStr = "";
      this.paramUseStr = "";
      if (paramCount > 0) {
        paramDefStr = paramDef.append('>').toString();
        paramUseStr = paramUse.append('>').toString();
      }

      actualTypeReferent = referentResolver.getReferentFor(actualType);
      actualTypePackage = helpers.getPackageOf(actualType);
      actualBinaryName = helpers.getBinaryName(actualType);
      shadowTypeReferent = referentResolver.getReferentFor(shadowType);
      shadowBinaryName = helpers.getBinaryName(shadowType);
      shadowPickerBinaryName = helpers.getBinaryName(shadowPickerType);
      shadowBaseName = referentResolver.getReferentFor(shadowBaseClass);
      this.hasPublicMethods = calculateHasPublicMethods(helpers);
    }

    private boolean calculateHasPublicMethods(Helpers helpers) {
      TypeElement currentShadowType = shadowType;
      while (currentShadowType != null) {
        for (ExecutableElement method :
            ElementFilter.methodsIn(currentShadowType.getEnclosedElements())) {
          if (method.getModifiers().contains(Modifier.PUBLIC)
              && !method.getModifiers().contains(Modifier.STATIC)
              && !method.getSimpleName().contentEquals("<init>")) {
            return true;
          }
        }
        TypeMirror superclass = currentShadowType.getSuperclass();
        if (superclass.getKind() == TypeKind.DECLARED) {
          Element superclassElement = helpers.asElement(superclass);
          if (superclassElement instanceof TypeElement) {
            currentShadowType = (TypeElement) superclassElement;
            if (currentShadowType.getQualifiedName().contentEquals("java.lang.Object")) {
              break;
            }
          } else {
            break;
          }
        } else {
          break;
        }
      }
      return false;
    }

    public String getActualBinaryName() {
      return actualBinaryName;
    }

    public String getActualName() {
      return actualType.getQualifiedName().toString();
    }

    public boolean isInAndroidSdk() {

      return shadowType.getAnnotation(Implements.class).isInAndroidSdk();
    }

    public String getParamDefStr() {
      return paramDefStr;
    }

    public boolean shadowIsDeprecated() {
      return shadowType.getAnnotation(Deprecated.class) != null;
    }

    public boolean actualIsPublic() {
      return actualType.getModifiers().contains(Modifier.PUBLIC);
    }

    public String getActualTypeWithParams() {
      return actualTypeReferent + paramUseStr;
    }

    public String getShadowName() {
      return shadowType.getQualifiedName().toString();
    }

    public String getShadowBinaryName() {
      return shadowBinaryName;
    }

    public String getShadowTypeWithParams() {
      return shadowTypeReferent + paramUseStr;
    }

    String getActualPackage() {
      return actualTypePackage;
    }

    boolean hasShadowPicker() {
      return shadowPickerType != null;
    }

    public String getShadowPickerBinaryName() {
      return shadowPickerBinaryName;
    }

    public String getShadowBaseName() {
      return shadowBaseName;
    }

    public boolean hasPublicMethods() {
      return hasPublicMethods;
    }
  }

  public static class ResetterInfo {

    private final TypeElement shadowType;
    private final ExecutableElement executableElement;
    private String shadowTypeReferent;
    private String shadowBinaryName;
    private String actualBinaryName;

    ResetterInfo(TypeElement shadowType, ExecutableElement executableElement) {
      this.shadowType = shadowType;
      this.executableElement = executableElement;
    }

    void prepare(ReferentResolver referentResolver, Helpers helpers, String actualBinaryName) {
      shadowTypeReferent = referentResolver.getReferentFor(shadowType);
      shadowBinaryName = helpers.getBinaryName(shadowType);
      this.actualBinaryName = actualBinaryName;
    }

    private Implements getImplementsAnnotation() {
      return shadowType.getAnnotation(Implements.class);
    }

    public String getMethodCall() {
      return shadowTypeReferent + "." + executableElement.getSimpleName() + "();";
    }

    public String getShadowClassName() {
      return shadowBinaryName;
    }

    public String getActualBinaryName() {
      return actualBinaryName;
    }

    public int getMinSdk() {
      return getImplementsAnnotation().minSdk();
    }

    public int getMaxSdk() {
      return getImplementsAnnotation().maxSdk();
    }
  }
}
