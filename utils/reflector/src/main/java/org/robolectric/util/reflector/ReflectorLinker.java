package org.robolectric.util.reflector;

import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantCallSite;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodHandles.Lookup;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Bootstrap methods that link the invokedynamic calls in generated reflectors to the members they
 * access. Each one runs once, on the first call.
 *
 * <p>Robolectric internal, do not use. It is only public so that generated reflectors, which are in
 * other packages, can use it.
 */
@SuppressWarnings({"NewApi", "AndroidJdkLibsChecker"})
public final class ReflectorLinker {
  private static final Lookup LOOKUP = MethodHandles.lookup();

  private ReflectorLinker() {}

  /** Links to a method of {@code target} with the parameters of {@code memberType}. */
  public static CallSite linkMethod(
      Lookup caller, String name, MethodType callType, Class<?> target, MethodType memberType) {
    return link(
        callType,
        target,
        () -> {
          Method method = target.getDeclaredMethod(name, memberType.parameterArray());
          method.setAccessible(true);
          return LOOKUP.unreflect(method);
        });
  }

  /** Links to a constructor of {@code target} with the parameters of {@code memberType}. */
  public static CallSite linkConstructor(
      Lookup caller, String name, MethodType callType, Class<?> target, MethodType memberType) {
    return link(
        callType,
        target,
        () -> {
          Constructor<?> constructor = target.getDeclaredConstructor(memberType.parameterArray());
          constructor.setAccessible(true);
          return LOOKUP.unreflectConstructor(constructor);
        });
  }

  /** Links to a read of the field of {@code target} called {@code name}. */
  public static CallSite linkGetter(
      Lookup caller, String name, MethodType callType, Class<?> target) {
    return link(callType, target, () -> LOOKUP.unreflectGetter(findField(target, name)));
  }

  /** Links to a write to the field of {@code target} called {@code name}. */
  public static CallSite linkSetter(
      Lookup caller, String name, MethodType callType, Class<?> target) {
    return link(callType, target, () -> LOOKUP.unreflectSetter(findField(target, name)));
  }

  private static Field findField(Class<?> target, String name) throws NoSuchFieldException {
    Field field = target.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }

  // Callers expect an AssertionError if the member doesn't exist.
  @SuppressWarnings("RethrowReflectiveOperationExceptionAsLinkageError")
  private static CallSite link(MethodType callType, Class<?> target, MemberFinder finder) {
    try {
      // Varargs are passed as an array.
      MethodHandle member = finder.find().asFixedArity();
      if (member.type().parameterCount() == callType.parameterCount() - 1) {
        // A static member that isn't annotated with @Static, so it is passed a target it ignores.
        member = MethodHandles.dropArguments(member, 0, Object.class);
      }
      return new ConstantCallSite(member.asType(callType));
    } catch (ReflectiveOperationException e) {
      throw new AssertionError(
          "Error invoking reflector method in ClassLoader " + target.getClassLoader(), e);
    }
  }

  private interface MemberFinder {
    MethodHandle find() throws ReflectiveOperationException;
  }
}
