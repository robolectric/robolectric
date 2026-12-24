package org.robolectric.util.reflector;

/**
 * Implemented by generated reflectors, to create others of the same class without reflection.
 *
 * <p>Robolectric internal, do not use. It is only public so that generated reflectors, which are in
 * other packages, can implement it.
 */
public interface ReflectorFactory {
  /** Returns a reflector of the same class as this one, for {@code target}. */
  Object createReflector(Object target);
}
