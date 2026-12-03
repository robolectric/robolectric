package org.robolectric.annotation.processing.shadows;

import com.example.objects.DummyClassName;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

@Implements(value = DummyClassName.class)
public class ShadowSuppressedStaticMismatch {
  @Implementation
  @SuppressWarnings("robolectric.ShadowReturnTypeMismatch")
  protected static void methodWithParameter(Object param) {}
}
