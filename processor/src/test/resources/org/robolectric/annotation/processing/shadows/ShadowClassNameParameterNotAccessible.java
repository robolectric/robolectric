package org.robolectric.annotation.processing.shadows;

import com.example.objects.DummyClassName;
import org.robolectric.annotation.ClassName;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

@Implements(value = DummyClassName.class)
public class ShadowClassNameParameterNotAccessible {
  @Implementation(maxSdk = 1) // The SDK in the test doesn't have this method.
  protected void methodWithParameter(
      @ClassName("com.example.objects.DummyClassName$PackagePrivateNested") Object param) {}
}
