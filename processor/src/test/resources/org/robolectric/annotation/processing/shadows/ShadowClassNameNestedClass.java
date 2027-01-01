package org.robolectric.annotation.processing.shadows;

import com.example.objects.DummyClassName;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Implements;

/** A shadow with a {@code @ClassName} in a nested class that is not a shadow. */
@Implements(value = DummyClassName.class)
public class ShadowClassNameNestedClass {
  interface DummyReflector {
    void method(@ClassName("com.example.objects.NonExistingDummy") Object param);
  }
}
