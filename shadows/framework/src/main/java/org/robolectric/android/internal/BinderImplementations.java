package org.robolectric.android.internal;

import com.google.common.collect.ImmutableListMultimap;
import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.ImplementsBinder;
import org.robolectric.internal.ShadowProvider;
import org.robolectric.util.ReflectionHelpers;

/**
 * Creates and looks up the {@link ImplementsBinder} classes listed by the {@link ShadowProvider}s.
 *
 * <p>Robolectric internal, do not use.
 */
public final class BinderImplementations {
  /** The names of the classes that implement each binder interface, by descending priority. */
  @GuardedBy("BinderImplementations.class")
  private static ImmutableListMultimap<String, String> implementationNames =
      ImmutableListMultimap.of();

  /** The current test's instances, by the binder interface they implement. */
  @GuardedBy("BinderImplementations.class")
  private static final Map<Class<?>, Object> implementations = new HashMap<>();

  private BinderImplementations() {}

  /** Sets the providers to find implementations in, sorted by descending priority. */
  public static synchronized void setShadowProviders(ShadowProvider[] shadowProviders) {
    ImmutableListMultimap.Builder<String, String> names = ImmutableListMultimap.builder();
    for (ShadowProvider shadowProvider : shadowProviders) {
      for (Entry<String, String> entry : shadowProvider.getBinderImplementations()) {
        names.put(entry);
      }
    }
    implementationNames = names.build();
  }

  /** Discards the implementations, and with them their state. */
  public static synchronized void reset() {
    implementations.clear();
  }

  /**
   * Returns a {@code binderInterface} that calls its {@link ImplementsBinder} implementation.
   *
   * <p>It looks the implementation up for each call, so it is safe for the framework to keep it in
   * a static field that outlives a test.
   */
  public static <T> T createProxy(Class<T> binderInterface) {
    Map<Method, Optional<Method>> implementationMethods = new ConcurrentHashMap<>();
    return binderInterface.cast(
        Proxy.newProxyInstance(
            binderInterface.getClassLoader(),
            new Class<?>[] {binderInterface},
            (proxy, method, args) -> {
              if (method.getDeclaringClass().equals(Object.class)) {
                return invokeObjectMethod(binderInterface, proxy, method, args);
              }
              Object implementation = getImplementation(binderInterface);
              Optional<Method> implementationMethod =
                  implementationMethods.computeIfAbsent(
                      method, m -> findImplementationMethod(implementation.getClass(), m));
              if (!implementationMethod.isPresent()) {
                return ReflectionHelpers.defaultValueForType(method.getReturnType().getName());
              }
              try {
                return implementationMethod.get().invoke(implementation, args);
              } catch (InvocationTargetException e) {
                throw e.getCause();
              }
            }));
  }

  /** Returns the current test's instance of the class that implements {@code binderInterface}. */
  public static synchronized Object getImplementation(Class<?> binderInterface) {
    Object implementation = implementations.get(binderInterface);
    if (implementation == null) {
      implementation = ReflectionHelpers.callConstructor(findImplementation(binderInterface));
      implementations.put(binderInterface, implementation);
    }
    return implementation;
  }

  /**
   * Discards the instance of the class that implements {@code binderInterface}, for services that
   * are recreated during a test, and returns it, or null if there wasn't one.
   */
  @Nullable
  public static synchronized Object removeImplementation(Class<?> binderInterface) {
    return implementations.remove(binderInterface);
  }

  @GuardedBy("BinderImplementations.class")
  private static Class<?> findImplementation(Class<?> binderInterface) {
    for (String name : implementationNames.get(binderInterface.getName())) {
      Class<?> implementation =
          ReflectionHelpers.loadClass(BinderImplementations.class.getClassLoader(), name);
      ImplementsBinder annotation = implementation.getAnnotation(ImplementsBinder.class);
      if (isCurrentSdkInRange(annotation.minSdk(), annotation.maxSdk())) {
        return implementation;
      }
    }
    throw new IllegalArgumentException(
        "No @ImplementsBinder class for "
            + binderInterface.getName()
            + " on SDK "
            + RuntimeEnvironment.getApiLevel());
  }

  /**
   * Returns the method that implements {@code method} on the current SDK, or empty if {@code
   * implementation} doesn't implement it.
   */
  private static Optional<Method> findImplementationMethod(Class<?> implementation, Method method) {
    List<Method> otherOverloads = new ArrayList<>();
    for (Method candidate : implementation.getDeclaredMethods()) {
      Implementation annotation = candidate.getAnnotation(Implementation.class);
      if (annotation == null || !isCurrentSdkInRange(annotation.minSdk(), annotation.maxSdk())) {
        continue;
      }
      String name =
          annotation.methodName().isEmpty() ? candidate.getName() : annotation.methodName();
      if (!name.equals(method.getName())) {
        continue;
      }
      if (parametersMatch(candidate.getParameters(), method.getParameterTypes())) {
        candidate.setAccessible(true);
        return Optional.of(candidate);
      }
      otherOverloads.add(candidate);
    }
    if (!otherOverloads.isEmpty()) {
      // Doing nothing here would hide that the signature changed in this SDK.
      throw new UnsupportedOperationException(
          implementation.getName()
              + " doesn't implement "
              + method
              + " on SDK "
              + RuntimeEnvironment.getApiLevel()
              + ", only "
              + otherOverloads);
    }
    return Optional.empty();
  }

  private static boolean parametersMatch(Parameter[] parameters, Class<?>[] types) {
    if (parameters.length != types.length) {
      return false;
    }
    for (int i = 0; i < parameters.length; i++) {
      ClassName className = parameters[i].getAnnotation(ClassName.class);
      String name = className == null ? parameters[i].getType().getName() : className.value();
      if (!name.equals(types[i].getName())) {
        return false;
      }
    }
    return true;
  }

  private static boolean isCurrentSdkInRange(int minSdk, int maxSdk) {
    int sdk = RuntimeEnvironment.getApiLevel();
    return (minSdk == -1 || sdk >= minSdk) && (maxSdk == -1 || sdk <= maxSdk);
  }

  private static Object invokeObjectMethod(
      Class<?> binderInterface, Object proxy, Method method, @Nullable Object[] args) {
    switch (method.getName()) {
      case "equals":
        return proxy == args[0];
      case "hashCode":
        return System.identityHashCode(proxy);
      case "toString":
        return "Binder proxy for " + binderInterface.getName();
      default:
        throw new AssertionError(method);
    }
  }
}
