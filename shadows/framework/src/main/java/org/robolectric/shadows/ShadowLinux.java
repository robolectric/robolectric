package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.N_MR1;
import static android.os.Build.VERSION_CODES.R;
import static org.robolectric.util.reflector.Reflector.reflector;

import android.os.Build;
import android.system.ErrnoException;
import android.system.OsConstants;
import android.system.StructStat;
import android.util.Log;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.AsynchronousCloseException;
import java.nio.channels.FileChannel;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import libcore.io.Linux;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Resetter;
import org.robolectric.util.reflector.Accessor;
import org.robolectric.util.reflector.ForType;

@Implements(value = Linux.class, minSdk = Build.VERSION_CODES.O, isInAndroidSdk = false)
public class ShadowLinux {
  /**
   * Whether socket operations can call the host libc directly through the Foreign Function &amp;
   * Memory API. Requires JDK 22+ and a Linux host, whose socket and errno constants match {@link
   * OsConstants}.
   */
  private static final boolean NATIVE_SOCKETS_AVAILABLE = probeNativeSockets();

  /** Descriptors created by {@link #socketpair}, keyed by raw fd. */
  private static final ConcurrentHashMap<Integer, FileDescriptor> nativeSocketFds =
      new ConcurrentHashMap<>();

  private static boolean probeNativeSockets() {
    if (Runtime.version().feature() < 22
        || !System.getProperty("os.name", "").startsWith("Linux")) {
      return false;
    }
    try {
      NativeSockets.ensureLinked();
      return true;
    } catch (Throwable t) {
      return false;
    }
  }

  @Resetter
  public static void reset() {
    for (Map.Entry<Integer, FileDescriptor> entry : nativeSocketFds.entrySet()) {
      int rawFd = entry.getKey();
      FileDescriptor fd = entry.getValue();
      // Skip descriptors already closed elsewhere (e.g. by FileInputStream.close()).
      if (fd.valid() && getFdInt(fd) == rawFd) {
        reflector(FileDescriptorReflector.class, fd).setFd(-1);
        NativeSockets.close(rawFd);
      }
    }
    nativeSocketFds.clear();
  }

  @Implementation
  public void mkdir(String path, int mode) throws ErrnoException {
    new File(path).mkdirs();
  }

  @Implementation
  public StructStat stat(String path) throws ErrnoException {
    int mode = ShadowOsConstants.getMode(path);
    long size = 0;
    long modifiedTime = 0;
    if (path != null) {
      File file = new File(path);
      size = file.length();
      modifiedTime = Duration.ofMillis(file.lastModified()).toSeconds();
    }
    return new StructStat(
        0, // st_dev
        0, // st_ino
        mode, // st_mode
        0, // st_nlink
        0, // st_uid
        0, // st_gid
        0, // st_rdev
        size, // st_size
        0, // st_atime
        modifiedTime, // st_mtime
        0, // st_ctime,
        0, // st_blksize
        0 // st_blocks
        );
  }

  @Implementation
  protected StructStat lstat(String path) throws ErrnoException {
    return stat(path);
  }

  @Implementation(maxSdk = N_MR1)
  protected StructStat fstat(String path) throws ErrnoException {
    return stat(path);
  }

  @Implementation
  protected StructStat fstat(FileDescriptor fd) throws ErrnoException {
    return stat(null);
  }

  @Implementation
  protected FileDescriptor open(String path, int flags, int mode) throws ErrnoException {
    try {
      RandomAccessFile randomAccessFile = new RandomAccessFile(path, modeToString(mode));
      return randomAccessFile.getFD();
    } catch (IOException e) {
      Log.e("ShadowLinux", "open failed for " + path, e);
      throw new ErrnoException("open", OsConstants.EIO);
    }
  }

  @Implementation(minSdk = R)
  protected FileDescriptor memfd_create(String name, int flags) throws ErrnoException {
    try {
      File tempFile = File.createTempFile(name, /* suffix= */ "robo_memfd");
      tempFile.deleteOnExit();
      RandomAccessFile randomAccessFile = new RandomAccessFile(tempFile, /* mode= */ "rw");
      return randomAccessFile.getFD();
    } catch (IOException e) {
      throw new ErrnoException("memfd_create", OsConstants.EIO, e);
    }
  }

  @Implementation
  protected int pread(FileDescriptor fd, byte[] bytes, int byteOffset, int byteCount, long offset)
      throws ErrnoException, InterruptedIOException {
    // explicitly do not close the opened InputStream here, as java's FileDescriptor will close
    // and become invalid
    try {
      FileInputStream is = new FileInputStream(fd);
      FileChannel channel = is.getChannel();
      ByteBuffer buf = ByteBuffer.wrap(bytes, byteOffset, byteCount);
      return channel.read(buf, offset);
    } catch (AsynchronousCloseException e) {
      throw new InterruptedIOException(e.getMessage());
    } catch (IOException e) {
      // Most likely EIO
      throw new ErrnoException("pread", OsConstants.EIO, e);
    }
  }

  @Implementation
  protected void socketpair(
      int domain, int type, int protocol, FileDescriptor fd1, FileDescriptor fd2)
      throws ErrnoException {
    createSocketPair(domain, type, protocol, fd1, fd2);
  }

  @Implementation
  protected void shutdown(FileDescriptor fd, int how) throws ErrnoException {
    shutdownSocketFd(fd, how);
  }

  static void createSocketPair(
      int domain, int type, int protocol, FileDescriptor fd1, FileDescriptor fd2)
      throws ErrnoException {
    if (!NATIVE_SOCKETS_AVAILABLE) {
      throw new ErrnoException(
          "socketpair",
          OsConstants.EOPNOTSUPP,
          new UnsupportedOperationException(
              "Os.socketpair in Robolectric requires a Linux host running JDK 22 or newer"));
    }
    int[] fds = new int[2];
    int errno = NativeSockets.socketpair(domain, type, protocol, fds);
    if (errno != 0) {
      throw new ErrnoException("socketpair", errno);
    }
    attachNativeFd(fds[0], fd1);
    attachNativeFd(fds[1], fd2);
  }

  static void shutdownSocketFd(FileDescriptor fd, int how) throws ErrnoException {
    if (fd == null || !fd.valid()) {
      throw new ErrnoException("shutdown", OsConstants.EBADF);
    }
    int rawFd = getFdInt(fd);
    if (!nativeSocketFds.containsKey(rawFd)) {
      return;
    }
    int errno = NativeSockets.shutdown(rawFd, how);
    if (errno != 0) {
      throw new ErrnoException("shutdown", errno);
    }
  }

  static void closeSocketFd(FileDescriptor fd) throws ErrnoException {
    if (fd == null || !fd.valid()) {
      return;
    }
    int rawFd = getFdInt(fd);
    // Match by raw fd rather than FileDescriptor identity: on Q+,
    // IoBridge.closeAndSignalBlockedThreads calls FileDescriptor.release$(), which moves the fd
    // into a new FileDescriptor instance.
    if (nativeSocketFds.remove(rawFd) == null) {
      return;
    }
    reflector(FileDescriptorReflector.class, fd).setFd(-1);
    int errno = NativeSockets.close(rawFd);
    if (errno != 0) {
      throw new ErrnoException("close", errno);
    }
  }

  private static void attachNativeFd(int rawFd, FileDescriptor target) {
    reflector(FileDescriptorReflector.class, target).setFd(rawFd);
    nativeSocketFds.put(rawFd, target);
  }

  private static int getFdInt(FileDescriptor fd) {
    return reflector(FileDescriptorReflector.class, fd).getFd();
  }

  private static String modeToString(int mode) {
    if (mode == OsConstants.O_RDONLY) {
      return "r";
    }
    return "rw";
  }

  @ForType(FileDescriptor.class)
  interface FileDescriptorReflector {
    @Accessor("fd")
    int getFd();

    @Accessor("fd")
    void setFd(int fd);
  }
}
