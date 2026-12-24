package org.robolectric.shadows;

import android.os.Build;
import android.system.ErrnoException;
import android.system.StructStat;
import java.io.File;
import java.io.FileDescriptor;
import java.time.Duration;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/** Shadow for {@link libcore.io.Posix} */
@Implements(
    className = "libcore.io.Posix",
    maxSdk = Build.VERSION_CODES.N_MR1,
    isInAndroidSdk = false)
public class ShadowPosix {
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
        1, // st_dev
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

  @Implementation
  protected StructStat fstat(FileDescriptor fd) throws ErrnoException {
    return stat(null);
  }

  @Implementation
  protected String readlink(String path) throws ErrnoException {
    return ShadowLinux.readlinkPath(path);
  }

  @Implementation
  protected void symlink(String oldPath, String newPath) throws ErrnoException {
    ShadowLinux.symlinkPath(oldPath, newPath);
  }

  @Implementation
  protected void socketpair(
      int domain, int type, int protocol, FileDescriptor fd1, FileDescriptor fd2)
      throws ErrnoException {
    ShadowLinux.createSocketPair(domain, type, protocol, fd1, fd2);
  }

  @Implementation
  protected void shutdown(FileDescriptor fd, int how) throws ErrnoException {
    ShadowLinux.shutdownSocketFd(fd, how);
  }
}
