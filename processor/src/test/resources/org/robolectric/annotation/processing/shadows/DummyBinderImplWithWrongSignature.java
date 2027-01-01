package org.robolectric.annotation.processing.shadows;

import com.example.objects.DummyBinder;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.ImplementsBinder;

@ImplementsBinder(DummyBinder.class)
class DummyBinderImplWithWrongSignature {
  @Implementation
  protected int call(int param, String addedParam) {
    return param;
  }
}
