package org.robolectric.util.reflector;

import static org.robolectric.util.reflector.Reflector.reflector;

import java.util.function.IntUnaryOperator;
import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/**
 * Measures creating a reflector and reading a field with it, for an interface that was used before.
 */
@Ignore("Benchmark, run manually")
@RunWith(JUnit4.class)
public class ReflectorCreationBenchmark {
  private static final int ROUNDS = 8;
  private static final int CALLS = 5_000_000;
  private static final int TARGETS = 1024;

  /** Used so that the JIT can't remove the calls. */
  @SuppressWarnings("UnusedVariable")
  private static volatile int result;

  @Test
  public void createReflector() {
    Target[] targets = new Target[TARGETS];
    for (int i = 0; i < TARGETS; i++) {
      targets[i] = new Target();
    }
    measure("with target", i -> reflector(TargetReflector.class, targets[i % TARGETS]).getValue());
    measure("without target", i -> reflector(TargetReflector.class).getCount());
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
    @Accessor("value")
    int getValue();

    @Static
    @Accessor("count")
    int getCount();
  }

  @SuppressWarnings("unused") // Read through the reflector.
  static class Target {
    private static int count;
    private int value;
  }
}
