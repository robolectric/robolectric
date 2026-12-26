package org.robolectric.android.internal;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.hardware.display.IDisplayManager;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.AbstractMap.SimpleImmutableEntry;
import java.util.Collection;
import java.util.Collections;
import java.util.Map.Entry;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Shadows;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.ImplementsBinder;
import org.robolectric.internal.ClassTracker;
import org.robolectric.internal.ShadowProvider;

/** Tests for {@link BinderImplementations}. */
@RunWith(AndroidJUnit4.class)
public class BinderImplementationsTest {
  @Before
  public void setUp() {
    BinderImplementations.setShadowProviders(
        new ShadowProvider[] {
          new TestShadowProvider(FutureCounterImpl.class),
          new TestShadowProvider(CounterImpl.class),
          new Shadows()
        });
  }

  @After
  public void tearDown() {
    BinderImplementations.setShadowProviders(new ShadowProvider[] {new Shadows()});
  }

  @Test
  public void call_implementedMethod_callsImplementation() {
    Counter counter = BinderImplementations.createProxy(Counter.class);

    assertThat(counter.add(2)).isEqualTo(2);
    assertThat(counter.add(3)).isEqualTo(5);
  }

  @Test
  public void call_methodWithMethodName_callsImplementation() {
    Counter counter = BinderImplementations.createProxy(Counter.class);
    counter.add(5);

    assertThat(counter.subtract(2)).isEqualTo(3);
  }

  @Test
  public void call_unimplementedMethod_returnsDefault() {
    assertThat(BinderImplementations.createProxy(Counter.class).unimplemented()).isFalse();
  }

  @Test
  public void call_unimplementedOverload_throws() {
    Counter counter = BinderImplementations.createProxy(Counter.class);

    UnsupportedOperationException e =
        assertThrows(UnsupportedOperationException.class, () -> counter.add(1, 2));
    assertThat(e).hasMessageThat().contains("CounterImpl doesn't implement");
  }

  @Test
  public void call_implementationThrows_throwsOriginalException() {
    Counter counter = BinderImplementations.createProxy(Counter.class);

    assertThrows(IllegalArgumentException.class, () -> counter.add(-1));
  }

  @Test
  public void reset_existingProxyUsesNewImplementation() {
    Counter counter = BinderImplementations.createProxy(Counter.class);
    counter.add(2);

    BinderImplementations.reset();

    assertThat(counter.add(3)).isEqualTo(3);
  }

  @Test
  public void proxy_hasIdentityEquality() {
    Counter counter = BinderImplementations.createProxy(Counter.class);

    assertThat(counter.equals(counter)).isTrue();
    assertThat(counter.equals(BinderImplementations.createProxy(Counter.class))).isFalse();
  }

  @Test
  public void getImplementation_withoutImplementation_throws() {
    assertThrows(
        IllegalArgumentException.class,
        () -> BinderImplementations.getImplementation(Runnable.class));
  }

  @Test
  public void getImplementation_displayManager() {
    assertThat(BinderImplementations.getImplementation(IDisplayManager.class)).isNotNull();
  }

  interface Counter {
    int add(int amount);

    int add(int amount, int times);

    int subtract(int amount);

    boolean unimplemented();
  }

  @ImplementsBinder(Counter.class)
  static class CounterImpl {
    private int count;

    @Implementation
    protected int add(int amount) {
      if (amount < 0) {
        throw new IllegalArgumentException();
      }
      count += amount;
      return count;
    }

    @Implementation(methodName = "subtract")
    protected int subtractWithOtherName(int amount) {
      count -= amount;
      return count;
    }
  }

  // Unreleased SDKs have an API level of 10000, so this has to be higher.
  @ImplementsBinder(value = Counter.class, minSdk = Integer.MAX_VALUE)
  static class FutureCounterImpl {}

  private static class TestShadowProvider implements ShadowProvider {
    private final Class<?> implementation;

    TestShadowProvider(Class<?> implementation) {
      this.implementation = implementation;
    }

    @Override
    public void reset(ClassTracker classTracker) {}

    @Override
    public String[] getProvidedPackageNames() {
      return new String[0];
    }

    @Override
    public Collection<Entry<String, String>> getShadows() {
      return Collections.emptyList();
    }

    @Override
    public Collection<Entry<String, String>> getBinderImplementations() {
      return Collections.singletonList(
          new SimpleImmutableEntry<>(Counter.class.getName(), implementation.getName()));
    }
  }
}
