package org.robolectric.res.android;

import static com.google.common.truth.Truth.assertThat;

import com.google.common.collect.ImmutableList;
import java.nio.file.Paths;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.robolectric.res.android.CppAssetManager2.ResourceName;

@RunWith(JUnit4.class)
public final class CppAssetManager2ResourceNameTest {
  private static final String PACKAGE_NAME = "org.robolectric.resources";

  @Test
  public void getResourceName_app() throws Exception {
    CppAssetManager2 assetManager = new CppAssetManager2();
    assetManager.SetApkAssets(ImmutableList.of(CppApkAssets.Load(resourcesApk(), false)), true);
    int resid = assetManager.GetResourceId("string/first_string", "", PACKAGE_NAME);
    assertThat(resid >>> 24).isEqualTo(0x7f);

    assertResourceName(assetManager, resid, "string", "first_string");
  }

  @Test
  public void getResourceName_sharedLibrary_usesRuntimePackageId() throws Exception {
    CppAssetManager2 assetManager = new CppAssetManager2();
    assetManager.SetApkAssets(
        ImmutableList.of(CppApkAssets.LoadAsSharedLibrary(resourcesApk(), false)), true);
    int resid = assetManager.GetResourceId("string/first_string", "", PACKAGE_NAME);
    assertThat(resid >>> 24).isEqualTo(0x02);

    assertResourceName(assetManager, resid, "string", "first_string");
  }

  private static void assertResourceName(
      CppAssetManager2 assetManager, int resid, String type, String entry) {
    ResourceName name = new ResourceName();
    assertThat(assetManager.GetResourceName(resid, name)).isTrue();
    assertThat(name.package_).isEqualTo(PACKAGE_NAME);
    assertThat(name.type).isEqualTo(type);
    assertThat(name.entry).isEqualTo(entry);
  }

  private static String resourcesApk() throws Exception {
    return Paths.get(
            CppAssetManager2ResourceNameTest.class
                .getResource("/binaryresources/resources.ap_")
                .toURI())
        .toString();
  }
}
