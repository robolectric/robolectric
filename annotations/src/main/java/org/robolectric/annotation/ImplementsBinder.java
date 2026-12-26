package org.robolectric.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Indicates that a class is Robolectric's implementation of a binder interface that the Android
 * system implements on a device, such as {@code IDisplayManager}.
 *
 * <p>The class doesn't implement the interface in Java, because the methods of hidden binder
 * interfaces change between SDKs. Instead, it declares an {@link Implementation} method for each
 * signature it supports, using {@link Implementation#minSdk} and {@link Implementation#maxSdk} to
 * say which SDKs have it. The annotation processor checks the methods against each SDK, as it does
 * for shadows. As in shadows, methods must use {@link ClassName} for types that some SDKs don't
 * have, even in the signatures of private methods.
 *
 * <p>Interface methods without an {@link Implementation} on the current SDK do nothing, and return
 * null, zero or false. If there is an {@link Implementation} with the same name on the current SDK,
 * but with other parameters, the call throws an exception.
 *
 * <p>The class needs a constructor without parameters. A new instance is created for each test, so
 * state belongs in instance fields.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE})
public @interface ImplementsBinder {

  /** The binder interface to implement. */
  Class<?> value();

  /** If specified, the class will be used only for this SDK or greater. */
  int minSdk() default -1;

  /** If specified, the class will be used only for this SDK or lesser. */
  int maxSdk() default -1;
}
