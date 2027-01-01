package org.robolectric.annotation.processing.shadows;

import com.example.objects.DummyClassName;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

@Implements(value = DummyClassName.class, maxSdk = 1)
public class ShadowClassNameParameterOutsideSdkRange {
  @Implementation
  protected void methodWithParameter(@ClassName("com.example.objects.Dummy") Object param) {}
}
