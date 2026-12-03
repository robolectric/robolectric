package org.robolectric.annotation.processing.shadows;

import com.example.objects.DummyClassName;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

@Implements(value = DummyClassName.class)
public class ShadowReturnTypeMismatchOnEverySdk {
  @Implementation
  @SuppressWarnings("robolectric.ShadowReturnTypeMismatch")
  protected int methodWithParameter(Object param) {
    return 0;
  }
}
