package android.content;

import static android.content.pm.PackageManager.PERMISSION_DENIED;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.net.Uri;
import android.os.Build;
import android.os.Process;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import java.util.Arrays;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

/** Compatibility test for {@link Context} URI permission methods. */
@RunWith(AndroidJUnit4.class)
public final class ContextTest {
  private Context context;

  @Before
  public void setUp() {
    context = ApplicationProvider.getApplicationContext();
  }

  @Test
  public void grantUriPermission_nullTargetPackage_throwsIllegalArgumentException() {
    Uri contentUri = Uri.parse("content://com.example.provider/items/1");

    assertThrows(
        IllegalArgumentException.class,
        () ->
            context.grantUriPermission(
                /* toPackage= */ null, contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION));
  }

  @Test
  public void grantUriPermission_disallowedFlags_throwsIllegalArgumentException() {
    Uri contentUri = Uri.parse("content://com.example.provider/items/1");
    String packageName = context.getPackageName();

    assertThrows(
        IllegalArgumentException.class,
        () -> context.grantUriPermission(packageName, contentUri, Intent.FLAG_ACTIVITY_NEW_TASK));
  }

  // ActivityManagerService throws NullPointerException on null URIs prior to Android R.
  @Test
  @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
  public void grantUriPermission_nullUri_doesNotThrow() {
    context.grantUriPermission(
        context.getPackageName(), /* uri= */ null, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                /* uri= */ null,
                /* pid= */ -1,
                Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  public void grantUriPermission_nonContentUri_doesNotThrow() {
    Uri fileUri = Uri.parse("file:///tmp/test.txt");
    Uri httpUri = Uri.parse("http://example.com/test");
    Uri schemeLessUri = Uri.parse("test_file_uri");

    context.grantUriPermission(
        context.getPackageName(), fileUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
    context.grantUriPermission(
        context.getPackageName(), httpUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
    context.grantUriPermission(
        context.getPackageName(), schemeLessUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                fileUri, /* pid= */ -1, Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
    assertThat(
            context.checkUriPermission(
                httpUri, /* pid= */ -1, Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
    assertThat(
            context.checkUriPermission(
                schemeLessUri,
                /* pid= */ -1,
                Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  public void grantUriPermission_nonAccessModeFlags_doesNotThrow() {
    Uri contentUri = Uri.parse("content://com.example.provider/items/1");

    context.grantUriPermission(context.getPackageName(), contentUri, /* modeFlags= */ 0);
    context.grantUriPermission(
        context.getPackageName(), contentUri, Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
    context.grantUriPermission(
        context.getPackageName(), contentUri, Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                contentUri, /* pid= */ -1, Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  public void grantUriPermission_unknownTargetPackage_doesNotThrow() {
    Uri contentUri = Uri.parse("content://com.example.provider/items/1");

    context.grantUriPermission(
        "com.example.nonexistent.package", contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

    assertThat(
            context.checkUriPermission(
                contentUri, /* pid= */ -1, Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
  @Config(minSdk = Build.VERSION_CODES.S)
  public void checkUriPermissions_returnsExpectedStatusForAllUrisByUid() {
    Uri firstUri = Uri.parse("content://com.example.provider/items/1");
    Uri secondUri = Uri.parse("content://com.example.provider/items/2");

    int[] myUidResults =
        context.checkUriPermissions(
            Arrays.asList(firstUri, secondUri),
            /* pid= */ -1,
            Process.myUid(),
            Intent.FLAG_GRANT_READ_URI_PERMISSION);
    assertThat(myUidResults).asList().containsExactly(PERMISSION_DENIED, PERMISSION_DENIED);

    int[] rootUidResults =
        context.checkUriPermissions(
            Arrays.asList(firstUri, secondUri),
            /* pid= */ -1,
            Process.ROOT_UID,
            Intent.FLAG_GRANT_READ_URI_PERMISSION);
    assertThat(rootUidResults).asList().containsExactly(PERMISSION_GRANTED, PERMISSION_GRANTED);
  }

  @Test
  public void revokeUriPermission_zeroFlags_doesNotThrow() {
    context.revokeUriPermission(
        Uri.parse("content://com.example.provider/items/1"), /* modeFlags= */ 0);
  }

  // ActivityManagerProxy throws NullPointerException writing a null Uri to Parcel prior to O.
  @Test
  @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
  public void revokeUriPermission_nullUri_doesNotThrow() {
    context.revokeUriPermission(/* uri= */ null, Intent.FLAG_GRANT_READ_URI_PERMISSION);
  }

  @Test
  public void checkUriPermission_zeroFlags_returnsDenied() {
    assertThat(
            context.checkUriPermission(
                Uri.parse("content://com.example.provider/items/1"),
                /* pid= */ -1,
                Process.myUid(),
                /* modeFlags= */ 0))
        .isEqualTo(PERMISSION_DENIED);
  }

  // ActivityManagerProxy throws NullPointerException writing a null Uri to Parcel prior to O.
  @Test
  @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
  public void checkUriPermission_nullUri_returnsDenied() {
    assertThat(
            context.checkUriPermission(
                /* uri= */ null,
                /* pid= */ -1,
                Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_DENIED);
  }

  @Test
  public void checkUriPermission_rootUid_returnsGranted() {
    assertThat(
            context.checkUriPermission(
                Uri.parse("content://com.example.provider/items/1"),
                /* pid= */ -1,
                Process.ROOT_UID,
                Intent.FLAG_GRANT_READ_URI_PERMISSION))
        .isEqualTo(PERMISSION_GRANTED);
  }
}
