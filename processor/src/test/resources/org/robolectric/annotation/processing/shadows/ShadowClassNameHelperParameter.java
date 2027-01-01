package org.robolectric.annotation.processing.shadows;

import com.example.objects.DummyClassName;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Implements;

/** A shadow with a {@code @ClassName} on a parameter of a helper method. */
@Implements(value = DummyClassName.class)
public class ShadowClassNameHelperParameter {
  public void helper(@ClassName("com.example.objects.NonExistingDummy") Object param) {}
}
