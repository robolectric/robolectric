package org.robolectric.shadows;

import static android.os.Build.VERSION_CODES.N_MR1;
import static android.os.Build.VERSION_CODES.R;

import android.os.Build;
import android.system.ErrnoException;
import android.system.OsConstants;
import android.system.StructStat;
import android.util.Log;
import com.google.common.collect.ImmutableMap;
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
import libcore.io.Linux;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

@Implements(value = Linux.class, minSdk = Build.VERSION_CODES.O, isInAndroidSdk = false)
public class ShadowLinux {

  /**
   * Returns the message for {@code errno}, as bionic's {@code strerror} does; the native call is
   * not available on the JVM and returned null, so error messages built from an errno read "null".
   */
  @Implementation
  protected String strerror(int errno) {
    String name = OsConstants.errnoName(errno);
    String message = name == null ? null : ERRNO_MESSAGES.get(name);
    return message != null ? message : "Unknown error " + errno;
  }

  /** Bionic's messages, keyed by errno name, as errno values differ between platforms. */
  private static final ImmutableMap<String, String> ERRNO_MESSAGES =
      ImmutableMap.<String, String>builder()
          .put("EPERM", "Operation not permitted")
          .put("ENOENT", "No such file or directory")
          .put("ESRCH", "No such process")
          .put("EINTR", "Interrupted system call")
          .put("EIO", "I/O error")
          .put("ENXIO", "No such device or address")
          .put("E2BIG", "Argument list too long")
          .put("ENOEXEC", "Exec format error")
          .put("EBADF", "Bad file descriptor")
          .put("ECHILD", "No child processes")
          .put("EAGAIN", "Try again")
          .put("ENOMEM", "Out of memory")
          .put("EACCES", "Permission denied")
          .put("EFAULT", "Bad address")
          .put("EBUSY", "Device or resource busy")
          .put("EEXIST", "File exists")
          .put("EXDEV", "Cross-device link")
          .put("ENODEV", "No such device")
          .put("ENOTDIR", "Not a directory")
          .put("EISDIR", "Is a directory")
          .put("EINVAL", "Invalid argument")
          .put("ENFILE", "File table overflow")
          .put("EMFILE", "Too many open files")
          .put("ENOTTY", "Not a typewriter")
          .put("ETXTBSY", "Text file busy")
          .put("EFBIG", "File too large")
          .put("ENOSPC", "No space left on device")
          .put("ESPIPE", "Illegal seek")
          .put("EROFS", "Read-only file system")
          .put("EMLINK", "Too many links")
          .put("EPIPE", "Broken pipe")
          .put("EDOM", "Math argument out of domain of func")
          .put("ERANGE", "Math result not representable")
          .put("EDEADLK", "Resource deadlock would occur")
          .put("ENAMETOOLONG", "File name too long")
          .put("ENOLCK", "No record locks available")
          .put("ENOSYS", "Function not implemented")
          .put("ENOTEMPTY", "Directory not empty")
          .put("ELOOP", "Too many symbolic links encountered")
          .put("ENOTSOCK", "Socket operation on non-socket")
          .put("EADDRINUSE", "Address already in use")
          .put("EADDRNOTAVAIL", "Cannot assign requested address")
          .put("ENETDOWN", "Network is down")
          .put("ENETUNREACH", "Network is unreachable")
          .put("ECONNABORTED", "Software caused connection abort")
          .put("ECONNRESET", "Connection reset by peer")
          .put("ENOBUFS", "No buffer space available")
          .put("EISCONN", "Transport endpoint is already connected")
          .put("ENOTCONN", "Transport endpoint is not connected")
          .put("ETIMEDOUT", "Connection timed out")
          .put("ECONNREFUSED", "Connection refused")
          .put("EHOSTUNREACH", "No route to host")
          .put("EALREADY", "Operation already in progress")
          .put("EINPROGRESS", "Operation now in progress")
          .put("EOPNOTSUPP", "Operation not supported on transport endpoint")
          .put("EAFNOSUPPORT", "Address family not supported by protocol")
          .put("EPROTONOSUPPORT", "Protocol not supported")
          .put("EDQUOT", "Quota exceeded")
          .put("ENOTSUP", "Operation not supported on transport endpoint")
          .buildKeepingLast();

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

  private static String modeToString(int mode) {
    if (mode == OsConstants.O_RDONLY) {
      return "r";
    }
    return "rw";
  }
}
