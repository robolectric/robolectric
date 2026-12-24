package org.robolectric.util.reflector;

import static org.robolectric.util.reflector.Reflector.reflector;

import java.io.IOException;
import java.io.InputStream;
import java.util.function.IntUnaryOperator;
import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Measures the first and later calls of reflector methods. */
@Ignore("Benchmark, run manually")
@RunWith(JUnit4.class)
public class ReflectorCallBenchmark {
  private static final int ROUNDS = 8;
  private static final int CALLS = 5_000_000;
  private static final int CLASS_LOADERS = 500;

  private final TargetReflector reflector = reflector(TargetReflector.class, new Target());

  /** Used so that the JIT can't remove the calls. */
  @SuppressWarnings("UnusedVariable")
  private static volatile int result;

  @Test
  public void laterCalls() {
    measure("method", i -> reflector.add(i, 1L));
    measure("static method", reflector::increment);
    measure("getter", i -> reflector.getValue() + i);
    measure(
        "setter",
        i -> {
          reflector.setValue(i);
          return i;
        });
    measure("constructor", i -> reflector.newTarget().value + i);
  }

  /** Uses a reflector in many class loaders, as each sandbox has to generate its own. */
  @Test
  public void firstCalls() throws Exception {
    Runnable[] firstCalls = new Runnable[CLASS_LOADERS];
    for (int i = 0; i < CLASS_LOADERS; i++) {
      firstCalls[i] =
          (Runnable)
              new CopyingClassLoader()
                  .loadClass(FirstCalls.class.getName())
                  .getDeclaredConstructor()
                  .newInstance();
    }
    long start = System.nanoTime();
    for (Runnable firstCall : firstCalls) {
      firstCall.run();
    }
    System.out.printf(
        "first calls: %.0f us per reflector%n",
        (System.nanoTime() - start) / 1000.0 / CLASS_LOADERS);
  }

  /** Prints the fastest round, which is the least affected by warm-up and other processes. */
  private static void measure(String name, IntUnaryOperator call) {
    long fastest = Long.MAX_VALUE;
    for (int round = 0; round < ROUNDS; round++) {
      int sum = 0;
      long start = System.nanoTime();
      for (int i = 0; i < CALLS; i++) {
        sum += call.applyAsInt(i);
      }
      fastest = Math.min(fastest, System.nanoTime() - start);
      result = sum;
    }
    System.out.printf("%s: %.2f ns%n", name, (double) fastest / CALLS);
  }

  /** Accessor interface for {@link Target}'s internals. */
  @ForType(Target.class)
  interface TargetReflector {
    int add(int a, long b);

    @Static
    int increment(int a);

    @Accessor("value")
    int getValue();

    @Accessor("value")
    void setValue(int value);

    @Constructor
    Target newTarget();
  }

  @SuppressWarnings("unused") // Called through the reflector.
  static class Target {
    private int value;

    private int add(int a, long b) {
      return a + (int) b + value;
    }

    private static int increment(int a) {
      return a + 1;
    }
  }

  /** Calls each reflector method once. */
  public static class FirstCalls implements Runnable {
    @Override
    public void run() {
      TargetReflector reflector = reflector(TargetReflector.class, new Target());
      reflector.setValue(1);
      result = reflector.getValue() + reflector.add(1, 2L) + reflector.increment(1);
      result = reflector.newTarget().value;
    }
  }

  /** Loads its own copy of the classes in this file. */
  private static class CopyingClassLoader extends ClassLoader {
    CopyingClassLoader() {
      super(ReflectorCallBenchmark.class.getClassLoader());
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
      if (!name.startsWith(ReflectorCallBenchmark.class.getName())) {
        return super.loadClass(name, resolve);
      }
      Class<?> loadedClass = findLoadedClass(name);
      if (loadedClass != null) {
        return loadedClass;
      }
      try (InputStream in = getResourceAsStream(name.replace('.', '/') + ".class")) {
        byte[] bytes = in.readAllBytes();
        return defineClass(name, bytes, 0, bytes.length);
      } catch (IOException e) {
        throw new ClassNotFoundException(name, e);
      }
    }
  }
}
