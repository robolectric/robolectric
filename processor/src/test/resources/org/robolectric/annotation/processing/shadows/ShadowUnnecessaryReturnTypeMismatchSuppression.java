package org.robolectric.annotation.processing.shadows;

import com.example.objects.Dummy;
import com.example.objects.DummyClassName;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

@Implements(value = DummyClassName.class)
public class ShadowUnnecessaryReturnTypeMismatchSuppression {
  @Implementation
  @SuppressWarnings("robolectric.ShadowReturnTypeMismatch")
  protected Dummy methodWithReturnType() {
    return null;
  }
}
