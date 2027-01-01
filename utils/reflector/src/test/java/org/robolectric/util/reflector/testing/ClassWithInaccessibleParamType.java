package org.robolectric.util.reflector.testing;

/** A class whose members have a parameter type that is inaccessible from other packages. */
public class ClassWithInaccessibleParamType {

  interface Param {
    String getName();
  }

  private final String name;

  @SuppressWarnings("unused") // called reflectively
  private ClassWithInaccessibleParamType(Param param) {
    this.name = param.getName();
  }

  public static Object newParam(String name) {
    return (Param) () -> name;
  }

  public String getName() {
    return name;
  }

  @SuppressWarnings("unused") // called reflectively
  private String concat(Param param) {
    return name + param.getName();
  }
}
