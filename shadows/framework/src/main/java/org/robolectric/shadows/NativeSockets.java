package org.robolectric.shadows;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.VarHandle;

/**
 * Calls the host libc {@code socketpair}, {@code shutdown}, and {@code close} functions through the
 * Foreign Function &amp; Memory API (JDK 22+).
 *
 * <p>Only reference this class after checking that the runtime is JDK 22+ (see {@code
 * ShadowLinux#probeNativeSockets}), because it links against {@code java.lang.foreign}, which does
 * not exist on older JDKs.
 *
 * <p>Each method returns {@code 0} on success or the positive {@code errno} value on failure.
 */
final class NativeSockets {

  private static final Linker LINKER = Linker.nativeLinker();
  private static final StructLayout CALL_STATE = Linker.Option.captureStateLayout();
  private static final VarHandle ERRNO =
      CALL_STATE.varHandle(MemoryLayout.PathElement.groupElement("errno"));

  // int socketpair(int domain, int type, int protocol, int sv[2]);
  private static final MethodHandle SOCKETPAIR =
      downcall(
          "socketpair", FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS));

  // int shutdown(int sockfd, int how);
  private static final MethodHandle SHUTDOWN =
      downcall("shutdown", FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT));

  // int close(int fd);
  private static final MethodHandle CLOSE =
      downcall("close", FunctionDescriptor.of(JAVA_INT, JAVA_INT));

  private NativeSockets() {}

  private static MethodHandle downcall(String name, FunctionDescriptor descriptor) {
    MemorySegment symbol =
        LINKER
            .defaultLookup()
            .find(name)
            .orElseThrow(() -> new UnsatisfiedLinkError("libc symbol not found: " + name));
    return LINKER.downcallHandle(symbol, descriptor, Linker.Option.captureCallState("errno"));
  }

  /** Forces class initialization; throws if FFM or the libc symbols are unavailable. */
  static void ensureLinked() {}

  /**
   * Creates a connected socket pair. On success stores the two descriptors in {@code out[0]} and
   * {@code out[1]} and returns 0; otherwise returns errno.
   */
  static int socketpair(int domain, int type, int protocol, int[] out) {
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment sv = arena.allocate(JAVA_INT, 2);
      MemorySegment state = arena.allocate(CALL_STATE);
      int rc = (int) SOCKETPAIR.invokeExact(state, domain, type, protocol, sv);
      if (rc == -1) {
        return (int) ERRNO.get(state, 0L);
      }
      out[0] = sv.getAtIndex(JAVA_INT, 0);
      out[1] = sv.getAtIndex(JAVA_INT, 1);
      return 0;
    } catch (Throwable t) {
      throw new IllegalStateException("socketpair downcall failed", t);
    }
  }

  /** Calls {@code shutdown(fd, how)}; returns 0 or errno. */
  static int shutdown(int fd, int how) {
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment state = arena.allocate(CALL_STATE);
      int rc = (int) SHUTDOWN.invokeExact(state, fd, how);
      return rc == -1 ? (int) ERRNO.get(state, 0L) : 0;
    } catch (Throwable t) {
      throw new IllegalStateException("shutdown downcall failed", t);
    }
  }

  /** Calls {@code close(fd)}; returns 0 or errno. */
  static int close(int fd) {
    try (Arena arena = Arena.ofConfined()) {
      MemorySegment state = arena.allocate(CALL_STATE);
      int rc = (int) CLOSE.invokeExact(state, fd);
      return rc == -1 ? (int) ERRNO.get(state, 0L) : 0;
    } catch (Throwable t) {
      throw new IllegalStateException("close downcall failed", t);
    }
  }
}
