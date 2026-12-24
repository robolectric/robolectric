package org.robolectric.util.reflector;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.robolectric.util.PerfStatsCollector;

/**
 * Provides accessor objects for efficiently calling otherwise inaccessible (non-public) methods.
 *
 * <p>This is orders of magnitude faster than using reflection directly.
 *
 * <p>For example, to access a private method on some class {@code Foo}, declare an accessor
 * interface:
 *
 * <pre>
 * class Foo {
 *   private String getName() { ... }
 * }
 *
 * &#064;ForType(Foo.class)
 * interface FooReflector {
 *   String getName();
 * }
 *
 * reflector(FooReflector.class, new Foo()).getName();
 * </pre>
 */
@SuppressWarnings("NewApi")
public class Reflector {

  private static final boolean DEBUG = false;
  private static final AtomicInteger COUNTER = new AtomicInteger();

  /** A reflector without a target for each interface, which also creates the ones with targets. */
  private static final Map<Class<?>, ReflectorFactory> reflectors = new ConcurrentHashMap<>();

  /**
   * Returns an object which provides accessors for invoking otherwise inaccessible static methods
   * and fields.
   *
   * @param iClass an interface with methods matching private methods on the target
   */
  public static <T> T reflector(Class<T> iClass) {
    return reflector(iClass, null);
  }

  /**
   * Returns an object which provides accessors for invoking otherwise inaccessible methods and
   * fields.
   *
   * @param iClass an interface with methods matching private methods on the target
   * @param target the target object
   */
  public static <T> T reflector(Class<T> iClass, Object target) {
    ReflectorFactory reflector = reflectors.get(iClass);
    if (reflector == null) {
      reflector = createReflectorWithoutTarget(iClass);
      reflectors.put(iClass, reflector);
    }
    return (T) (target == null ? reflector : reflector.createReflector(target));
  }

  private static ReflectorFactory createReflectorWithoutTarget(Class<?> iClass) {
    Class<?> targetClass = determineTargetClass(iClass);
    Class<?> reflectorClass =
        PerfStatsCollector.getInstance()
            .measure("createReflectorClass", () -> createReflectorClass(iClass, targetClass));
    try {
      Constructor<?> constructor = reflectorClass.getConstructor(targetClass);
      constructor.setAccessible(true);
      return (ReflectorFactory) constructor.newInstance((Object) null);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  private static <T> Class<?> determineTargetClass(Class<T> iClass) {
    ForType forType = iClass.getAnnotation(ForType.class);
    if (forType == null) {
      throw new IllegalArgumentException("no @ForType annotation found for " + iClass);
    }
    Class<?> targetClass = forType.value();
    if (targetClass.equals(void.class)) {
      String forClassName = forType.className();
      if (forClassName.isEmpty()) {
        throw new IllegalArgumentException(
            "no value or className given for @ForType for " + iClass);
      }

      try {
        targetClass = Class.forName(forClassName, false, iClass.getClassLoader());
      } catch (ClassNotFoundException e) {
        throw new IllegalArgumentException("failed to resolve @ForType class for " + iClass, e);
      }
    }
    return targetClass;
  }

  private static <T> Class<? extends T> createReflectorClass(
      Class<T> iClass, Class<?> targetClass) {
    String reflectorClassName = iClass.getName() + "$$Reflector" + COUNTER.getAndIncrement();
    byte[] bytecode = getBytecode(iClass, targetClass, reflectorClassName);

    if (DEBUG) {
      File file = new File("/tmp", reflectorClassName + ".class");
      System.out.println("Generated reflector: " + file.getAbsolutePath());
      try (OutputStream out = Files.newOutputStream(file.toPath())) {
        out.write(bytecode);
      } catch (IOException e) {
        throw new RuntimeException(e);
      }
    }

    final Class<?> proxyClass;
    proxyClass = defineViaUnsafe(iClass, reflectorClassName, bytecode);
    return proxyClass.asSubclass(iClass);
  }

  private static <T> Class<?> defineViaUnsafe(
      Class<T> iClass, String reflectorClassName, byte[] bytecode) {
    return UnsafeAccess.defineClass(iClass, reflectorClassName, bytecode);
  }

  private static <T> byte[] getBytecode(
      Class<T> iClass, Class<?> targetClass, String reflectorClassName) {
    ReflectorClassWriter writer = new ReflectorClassWriter(iClass, targetClass, reflectorClassName);
    writer.write();

    return writer.toByteArray();
  }
}
