package org.robolectric.android.internal;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.view.IWindowSession;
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
import org.robolectric.annotation.SystemBinder;
import org.robolectric.internal.ClassTracker;
import org.robolectric.internal.ShadowProvider;

/** Tests for {@link SystemBinders}. */
@RunWith(AndroidJUnit4.class)
public class SystemBindersTest {
  @Before
  public void setUp() {
    SystemBinders.setShadowProviders(
        new ShadowProvider[] {
          new TestShadowProvider(FutureCounterImpl.class),
          new TestShadowProvider(CounterImpl.class),
          new Shadows()
        });
  }

  @After
  public void tearDown() {
    SystemBinders.setShadowProviders(new ShadowProvider[] {new Shadows()});
  }

  @Test
  public void call_implementedMethod_callsImplementation() {
    Counter counter = SystemBinders.createProxy(Counter.class);

    assertThat(counter.add(2)).isEqualTo(2);
    assertThat(counter.add(3)).isEqualTo(5);
  }

  @Test
  public void call_unimplementedMethod_returnsDefault() {
    assertThat(SystemBinders.createProxy(Counter.class).unimplemented()).isFalse();
  }

  @Test
  public void call_unimplementedOverload_throws() {
    Counter counter = SystemBinders.createProxy(Counter.class);

    UnsupportedOperationException e =
        assertThrows(UnsupportedOperationException.class, () -> counter.add(1, 2));
    assertThat(e).hasMessageThat().contains("CounterImpl doesn't implement");
  }

  @Test
  public void call_implementationThrows_throwsOriginalException() {
    Counter counter = SystemBinders.createProxy(Counter.class);

    assertThrows(IllegalArgumentException.class, () -> counter.add(-1));
  }

  @Test
  public void reset_existingProxyUsesNewImplementation() {
    Counter counter = SystemBinders.createProxy(Counter.class);
    counter.add(2);

    SystemBinders.reset();

    assertThat(counter.add(3)).isEqualTo(3);
  }

  @Test
  public void proxy_hasIdentityEquality() {
    Counter counter = SystemBinders.createProxy(Counter.class);

    assertThat(counter.equals(counter)).isTrue();
    assertThat(counter.equals(SystemBinders.createProxy(Counter.class))).isFalse();
  }

  @Test
  public void getImplementation_withoutImplementation_throws() {
    assertThrows(
        IllegalArgumentException.class, () -> SystemBinders.getImplementation(Runnable.class));
  }

  @Test
  public void getImplementation_windowSession() {
    assertThat(SystemBinders.getImplementation(IWindowSession.class)).isNotNull();
  }

  interface Counter {
    int add(int amount);

    int add(int amount, int times);

    boolean unimplemented();
  }

  @SystemBinder(Counter.class)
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
  }

  @SystemBinder(value = Counter.class, minSdk = 10000)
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
    public Collection<Entry<String, String>> getSystemBinders() {
      return Collections.singletonList(
          new SimpleImmutableEntry<>(Counter.class.getName(), implementation.getName()));
    }
  }
}
