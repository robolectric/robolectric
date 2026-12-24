package org.robolectric.util.reflector;

import static org.objectweb.asm.Opcodes.ACC_FINAL;
import static org.objectweb.asm.Opcodes.ACC_PRIVATE;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.ACC_SUPER;
import static org.objectweb.asm.Opcodes.V11;

import java.lang.annotation.Annotation;
import java.lang.invoke.CallSite;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nullable;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.GeneratorAdapter;
import org.robolectric.util.reflector.Direct.DirectFormat;

@SuppressWarnings("NewApi")
class ReflectorClassWriter extends ClassWriter {

  private static final Type OBJECT_TYPE = Type.getType(Object.class);
  private static final Type FACTORY_TYPE = Type.getType(ReflectorFactory.class);
  private static final org.objectweb.asm.commons.Method OBJECT_INIT =
      new org.objectweb.asm.commons.Method("<init>", Type.VOID_TYPE, new Type[0]);
  private static final org.objectweb.asm.commons.Method FACTORY$CREATE_REFLECTOR =
      new org.objectweb.asm.commons.Method(
          "createReflector", OBJECT_TYPE, new Type[] {OBJECT_TYPE});

  private static final Handle LINK_METHOD = linker("linkMethod", Class.class, MethodType.class);
  private static final Handle LINK_CONSTRUCTOR =
      linker("linkConstructor", Class.class, MethodType.class);
  private static final Handle LINK_GETTER = linker("linkGetter", Class.class);
  private static final Handle LINK_SETTER = linker("linkSetter", Class.class);

  private static final String TARGET_FIELD = "__target__";

  /** Returns a handle to a bootstrap method in {@link ReflectorLinker}. */
  private static Handle linker(String name, Class<?>... extraParameterTypes) {
    MethodType type =
        MethodType.methodType(
                CallSite.class, MethodHandles.Lookup.class, String.class, MethodType.class)
            .appendParameterTypes(extraParameterTypes);
    return new Handle(
        Opcodes.H_INVOKESTATIC,
        Type.getInternalName(ReflectorLinker.class),
        name,
        type.toMethodDescriptorString(),
        /* isInterface= */ false);
  }

  private final Class<?> iClass;
  private final Type iType;
  private final Type reflectorType;
  private final Type targetType;
  private final boolean directModifier;

  ReflectorClassWriter(Class<?> iClass, Class<?> targetClass, String reflectorName) {
    super(ClassWriter.COMPUTE_MAXS);

    this.iClass = iClass;
    iType = Type.getType(iClass);
    reflectorType = asType(reflectorName);
    targetType = Type.getType(targetClass);

    ForType forType = iClass.getAnnotation(ForType.class);
    directModifier = forType != null && forType.direct();
  }

  void write() {
    int accessModifiers = iClass.getModifiers() & Modifier.PUBLIC;
    visit(
        V11,
        accessModifiers | ACC_SUPER | ACC_FINAL,
        reflectorType.getInternalName(),
        null,
        OBJECT_TYPE.getInternalName(),
        new String[] {iType.getInternalName(), FACTORY_TYPE.getInternalName()});

    writeTargetField();

    writeConstructor();

    writeCreateReflector();

    for (Method method : iClass.getMethods()) {
      if (method.isDefault()) continue;

      Accessor accessor = method.getAnnotation(Accessor.class);
      Constructor constructor = method.getAnnotation(Constructor.class);
      if (accessor != null) {
        new AccessorMethodWriter(method, accessor).write();
      } else if (constructor != null) {
        new ConstructorMethodWriter(method).write();
      } else {
        new ReflectorMethodWriter(method).write();
      }
    }

    visitEnd();
  }

  private void writeTargetField() {
    visitField(ACC_PRIVATE, TARGET_FIELD, targetType.getDescriptor(), null, null);
  }

  private void writeConstructor() {
    org.objectweb.asm.commons.Method initMethod =
        new org.objectweb.asm.commons.Method("<init>", Type.VOID_TYPE, new Type[] {targetType});

    GeneratorAdapter init = new GeneratorAdapter(ACC_PUBLIC, initMethod, null, null, this);
    init.loadThis();
    init.invokeConstructor(OBJECT_TYPE, OBJECT_INIT);

    init.loadThis();
    init.loadArg(0);
    init.putField(reflectorType, TARGET_FIELD, targetType);

    init.returnValue();
    init.endMethod();
  }

  /** Implements {@link ReflectorFactory}. */
  private void writeCreateReflector() {
    // pseudocode:
    //   return new Reflector((Target) arg0);
    GeneratorAdapter create =
        new GeneratorAdapter(ACC_PUBLIC, FACTORY$CREATE_REFLECTOR, null, null, this);
    create.newInstance(reflectorType);
    create.dup();
    create.loadArg(0);
    create.checkCast(targetType);
    create.invokeConstructor(
        reflectorType,
        new org.objectweb.asm.commons.Method("<init>", Type.VOID_TYPE, new Type[] {targetType}));
    create.returnValue();
    create.endMethod();
  }

  /** Generates bytecode for a setter or getter method. */
  private class AccessorMethodWriter extends BaseAdapter {

    private final String targetFieldName;
    private final boolean isSetter;

    private AccessorMethodWriter(Method method, Accessor accessor) {
      super(method);

      targetFieldName = accessor.value();

      String methodName = method.getName();
      if (methodName.startsWith("get")) {
        if (method.getReturnType().equals(void.class)) {
          throw new IllegalArgumentException(method + " should have a non-void return type");
        }
        if (method.getParameterCount() != 0) {
          throw new IllegalArgumentException(method + " should take no parameters");
        }
        isSetter = false;
      } else if (methodName.startsWith("set")) {
        if (!method.getReturnType().equals(void.class)) {
          throw new IllegalArgumentException(method + " should have a void return type");
        }
        if (method.getParameterCount() != 1) {
          throw new IllegalArgumentException(method + " should take a single parameter");
        }
        isSetter = true;
      } else {
        throw new IllegalArgumentException(
            methodName + " doesn't appear to be a setter or a getter");
      }
    }

    void write() {
      // pseudocode:
      //   target.x = arg0; or: return target.x;
      writeLinkedCall(isSetter ? LINK_SETTER : LINK_GETTER, targetFieldName, targetType);
    }
  }

  private class ConstructorMethodWriter extends BaseAdapter {

    private ConstructorMethodWriter(Method method) {
      super(method);
    }

    void write() {
      // pseudocode:
      //   return new Target(*args);
      writeLinkedCall(LINK_CONSTRUCTOR, iMethod.getName(), targetType, resolveParamTypes(iMethod));
    }

    @Override
    boolean hasTarget() {
      return false;
    }
  }

  private class ReflectorMethodWriter extends BaseAdapter {

    private ReflectorMethodWriter(Method method) {
      super(method);
    }

    void write() {
      // pseudocode:
      //   return target.method(*args);
      writeLinkedCall(LINK_METHOD, getMethodName(), targetType, resolveParamTypes(iMethod));
    }
  }

  private static String[] getInternalNames(final Class<?>[] types) {
    if (types == null) {
      return null;
    }
    String[] names = new String[types.length];
    for (int i = 0; i < names.length; ++i) {
      names[i] = Type.getType(types[i]).getInternalName();
    }
    return names;
  }

  private Type asType(String reflectorName) {
    return Type.getType("L" + reflectorName.replace('.', '/') + ";");
  }

  /** Hide ugly constructor chaining. */
  private class BaseAdapter extends GeneratorAdapter {
    final Method iMethod;

    BaseAdapter(Method method) {
      this(org.objectweb.asm.commons.Method.getMethod(method), method);
    }

    private BaseAdapter(org.objectweb.asm.commons.Method asmMethod, Method method) {
      this(
          method,
          asmMethod,
          ReflectorClassWriter.this.visitMethod(
              Opcodes.ACC_PUBLIC,
              asmMethod.getName(),
              asmMethod.getDescriptor(),
              null,
              ReflectorClassWriter.getInternalNames(method.getExceptionTypes())));
    }

    private BaseAdapter(
        Method method, org.objectweb.asm.commons.Method asmMethod, MethodVisitor methodVisitor) {
      super(
          Opcodes.ASM6,
          methodVisitor,
          Opcodes.ACC_PUBLIC,
          asmMethod.getName(),
          asmMethod.getDescriptor());

      this.iMethod = method;
    }

    /**
     * Writes a method that passes the target, if there is one, and its arguments to an
     * invokedynamic call. The first call links it to the member called {@code name}, after which
     * the JIT can inline it.
     */
    void writeLinkedCall(Handle linker, String name, Object... linkerArgs) {
      visitCode();
      List<Type> argumentTypes = new ArrayList<>();
      if (hasTarget()) {
        loadThis();
        getField(reflectorType, TARGET_FIELD, targetType);
        // The target's class may not be accessible to the reflector, so don't name it here.
        argumentTypes.add(OBJECT_TYPE);
      }
      loadArgs();
      Collections.addAll(argumentTypes, Type.getArgumentTypes(iMethod));
      invokeDynamic(
          name,
          Type.getMethodDescriptor(Type.getReturnType(iMethod), argumentTypes.toArray(new Type[0])),
          linker,
          linkerArgs);
      returnValue();
      endMethod();
    }

    boolean hasTarget() {
      return !iMethod.isAnnotationPresent(Static.class);
    }

    String getMethodName() {
      String methodName = iMethod.getName();
      if (iMethod.isAnnotationPresent(Direct.class) || directModifier) {
        DirectFormat format =
            iMethod.isAnnotationPresent(Direct.class)
                ? iMethod.getAnnotation(Direct.class).format()
                : DirectFormat.DEFAULT;
        if (format == DirectFormat.DEFAULT) {
          methodName =
              "$$robo$$"
                  + targetType.getClassName().replace('.', '_').replace('$', '_')
                  + "$"
                  + methodName;
        } else {
          methodName = "$$robo$$" + methodName + "$nativeBinding";
        }
      }
      return methodName;
    }

    /** Returns a method type with the parameters of the member that {@code iMethod} calls. */
    Type resolveParamTypes(Method iMethod) {
      Class<?>[] iParamTypes = iMethod.getParameterTypes();
      Annotation[][] paramAnnotations = iMethod.getParameterAnnotations();

      Type[] targetParamTypes = new Type[iParamTypes.length];
      for (int i = 0; i < iParamTypes.length; i++) {
        Class<?> paramType = findWithType(paramAnnotations[i]);
        if (paramType == null) {
          paramType = iParamTypes[i];
        }
        targetParamTypes[i] = Type.getType(paramType);
      }
      return Type.getMethodType(Type.VOID_TYPE, targetParamTypes);
    }

    @Nullable
    private Class<?> findWithType(Annotation[] paramAnnotation) {
      for (Annotation annotation : paramAnnotation) {
        if (annotation instanceof WithType) {
          String withTypeName = ((WithType) annotation).value();
          try {
            return Class.forName(withTypeName, true, iClass.getClassLoader());
          } catch (ClassNotFoundException e1) {
            // it's okay, ignore
          }
        }
      }
      return null;
    }
  }
}
