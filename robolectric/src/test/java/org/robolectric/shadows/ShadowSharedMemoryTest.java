package org.robolectric.shadows;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.fail;

import android.os.Build;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.SharedMemory;
import android.system.ErrnoException;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** Unit tests for {@link ShadowSharedMemory}. */
@RunWith(AndroidJUnit4.class)
public class ShadowSharedMemoryTest {

  @Test
  @Config(minSdk = Build.VERSION_CODES.O_MR1)
  public void getSize_shouldReturnSizeAtCreation() throws Exception {
    try (SharedMemory sharedMemory = SharedMemory.create("foo", 4)) {
      assertThat(sharedMemory.getSize()).isEqualTo(4);
    }
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.O_MR1)
  public void mapReadWrite_shouldReflectWrites() throws Exception {
    try (SharedMemory sharedMemory = SharedMemory.create("foo", 4)) {
      ByteBuffer fooBuf = sharedMemory.mapReadWrite();
      fooBuf.putInt(1234);
      fooBuf.flip();
      assertThat(fooBuf.getInt()).isEqualTo(1234);
    }
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.O_MR1)
  public void mapReadWrite_shouldReflectWritesAcrossMappings() throws Exception {
    try (SharedMemory sharedMemory = SharedMemory.create("foo", 4)) {
      ByteBuffer fooBuf = sharedMemory.mapReadWrite();
      ByteBuffer barBuf = sharedMemory.mapReadOnly();

      fooBuf.putInt(1234);
      assertThat(barBuf.getInt()).isEqualTo(1234);
    }
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.O_MR1)
  public void mapReadWrite_shouldPersistWritesAcrossUnmap() throws Exception {
    try (SharedMemory sharedMemory = SharedMemory.create("foo", 4)) {
      ByteBuffer fooBuf = sharedMemory.mapReadWrite();
      fooBuf.putInt(1234);
      SharedMemory.unmap(fooBuf);

      ByteBuffer barBuf = sharedMemory.mapReadOnly();
      assertThat(barBuf.getInt()).isEqualTo(1234);
    }
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.O_MR1)
  public void mapReadWrite_shouldThrowAfterClose() throws Exception {
    SharedMemory sharedMemory = SharedMemory.create("foo", 4);
    sharedMemory.close();
    assertThrows(IllegalStateException.class, sharedMemory::mapReadWrite);
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.O_MR1)
  public void create_shouldIgnoreDebugNameForIdentity() throws Exception {
    try (SharedMemory fooMem = SharedMemory.create("same-name", 4);
        SharedMemory barMem = SharedMemory.create("same-name", 4)) {
      ByteBuffer fooBuf = fooMem.mapReadWrite();
      ByteBuffer barBuf = barMem.mapReadWrite();

      fooBuf.putInt(1234);
      barBuf.putInt(5678);

      fooBuf.flip();
      assertThat(fooBuf.getInt()).isEqualTo(1234);
      barBuf.flip();
      assertThat(barBuf.getInt()).isEqualTo(5678);
    }
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.O_MR1)
  public void create_shouldThrowAsInstructed() throws Exception {
    ShadowSharedMemory.setCreateShouldThrow(new ErrnoException("function", 123));
    try {
      SharedMemory.create("foo", 4);
      fail();
    } catch (ErrnoException expected) {
      assertThat(expected.errno).isEqualTo(123);
    }

    ShadowSharedMemory.setCreateShouldThrow(null);
    SharedMemory.create("foo", 4);
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.O_MR1)
  public void unmap_shouldRejectUnknownByteBuffer() {
    try {
      SharedMemory.unmap(ByteBuffer.allocate(4));
      fail();
    } catch (IllegalArgumentException expected) {
    }
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.O_MR1)
  public void unmap_shouldTolerateDoubleUnmap() throws Exception {
    try (SharedMemory sharedMemory = SharedMemory.create("foo", 4)) {
      ByteBuffer fooBuf = sharedMemory.mapReadWrite();
      fooBuf.putInt(1234);
      SharedMemory.unmap(fooBuf);
      SharedMemory.unmap(fooBuf);
    }
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.O_MR1)
  public void writeToParcel_shouldNotCrash() throws Exception {
    try (SharedMemory sharedMemory = SharedMemory.create("foo", 4)) {
      ByteBuffer fooBuf = sharedMemory.mapReadWrite();
      fooBuf.putInt(1234);
      SharedMemory.unmap(fooBuf);

      Parcel parcel = Parcel.obtain();
      parcel.writeParcelable(sharedMemory, 0);
      parcel.recycle();
    }
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.O_MR1)
  public void readFromParcel_shouldSupport() throws Exception {
    int foo = 1234;
    Parcel parcel = Parcel.obtain();
    try (SharedMemory sharedMemory = SharedMemory.create(/* name= */ "foo", /* size= */ 4)) {
      ByteBuffer fooBuf = sharedMemory.mapReadWrite();
      fooBuf.putInt(foo);
      SharedMemory.unmap(fooBuf);

      parcel.writeParcelable(sharedMemory, /* parcelableFlags= */ 0);
    }

    parcel.setDataPosition(0);
    try (SharedMemory sharedMemoryNew =
        parcel.readParcelable(SharedMemory.class.getClassLoader())) {
      ByteBuffer barBuf = sharedMemoryNew.mapReadOnly();
      int bar = barBuf.getInt();
      SharedMemory.unmap(barBuf);
      assertThat(bar).isEqualTo(foo);
    }
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.O_MR1)
  public void readFromParcel_shouldIgnoreLaterInstances() throws Exception {
    Parcel parcel = Parcel.obtain();
    writeUnclosedInstanceToParcel(parcel, 1234);
    // Without a reference to the instance, the JDK may close its file and reuse the descriptor.
    System.gc();

    try (SharedMemory later = SharedMemory.create("later", 4)) {
      later.mapReadWrite().putInt(5678);

      parcel.setDataPosition(0);
      try (SharedMemory sharedMemory = parcel.readParcelable(SharedMemory.class.getClassLoader())) {
        assertThat(sharedMemory.mapReadOnly().getInt()).isEqualTo(1234);
      }
    }
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.O_MR1)
  public void readFileDescriptor_closingOneReaderLeavesOthersOpen() throws Exception {
    Parcel parcel = Parcel.obtain();
    try (SharedMemory memory = SharedMemory.create("foo", 4)) {
      memory.writeToParcel(parcel, 0);
      parcel.setDataPosition(0);
      try (ParcelFileDescriptor first = parcel.readFileDescriptor();
          FileInputStream in = new FileInputStream(first.getFileDescriptor())) {
        parcel.setDataPosition(0);
        try (ParcelFileDescriptor second = parcel.readFileDescriptor();
            FileOutputStream out = new FileOutputStream(second.getFileDescriptor())) {
          out.write(42);
        }

        assertThat(in.getChannel().size()).isEqualTo(4);
        assertThat(memory.mapReadOnly().get(0)).isEqualTo((byte) 42);
      }
    } finally {
      parcel.recycle();
    }
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.O_MR1)
  public void closeParcelFileDescriptor_closesHostFile() throws Exception {
    Parcel parcel = Parcel.obtain();
    try (SharedMemory memory = SharedMemory.create("foo", 4)) {
      memory.writeToParcel(parcel, 0);
      parcel.setDataPosition(0);
      ParcelFileDescriptor receiver = parcel.readFileDescriptor();
      try (FileInputStream in = new FileInputStream(receiver.getFileDescriptor())) {
        FileChannel channel = in.getChannel();
        receiver.close();

        assertThat(channel.isOpen()).isFalse();
      }
    } finally {
      parcel.recycle();
    }
  }

  @Test
  @Config(minSdk = Build.VERSION_CODES.O_MR1)
  public void reset_shouldCloseFiles() throws Exception {
    Parcel parcel = Parcel.obtain();
    try (SharedMemory sharedMemory = SharedMemory.create("foo", 4)) {
      parcel.writeParcelable(sharedMemory, 0);
    }
    parcel.setDataPosition(0);
    SharedMemory sharedMemory = parcel.readParcelable(SharedMemory.class.getClassLoader());
    FileDescriptor fileDescriptor = ReflectionHelpers.getField(sharedMemory, "mFileDescriptor");
    FileInputStream inputStream = new FileInputStream(fileDescriptor);
    assertThat(inputStream.read()).isEqualTo(0);

    ShadowSharedMemory.reset();

    assertThrows(IOException.class, inputStream::read);
  }

  private static void writeUnclosedInstanceToParcel(Parcel parcel, int value) throws Exception {
    SharedMemory sharedMemory = SharedMemory.create("foo", 4);
    sharedMemory.mapReadWrite().putInt(value);
    parcel.writeParcelable(sharedMemory, 0);
  }
}
