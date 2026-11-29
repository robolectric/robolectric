import com.android.build.api.variant.HostTestBuilder
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.detekt)
  alias(libs.plugins.robolectric.android.project)
  alias(libs.plugins.robolectric.spotless)
}

android {
  namespace = "org.robolectric.integrationtests.remotecompose"
  compileSdk { version = release(37) { minorApiLevel = 1 } }

  defaultConfig { minSdk = 26 }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }

  buildFeatures { compose = true }

  testOptions {
    targetSdk = 36
    unitTests.isIncludeAndroidResources = true
  }
}

androidComponents {
  beforeVariants { variantBuilder ->
    variantBuilder.enableAndroidTest = false
    if (variantBuilder.buildType == "release") {
      variantBuilder.hostTests.getValue(HostTestBuilder.UNIT_TEST_TYPE).enable = true
    }
  }
}

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_11 } }

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.compose.foundation)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.remote.core)
  implementation(libs.androidx.compose.remote.creation)
  implementation(libs.androidx.compose.remote.creation.compose)
  implementation(libs.androidx.compose.remote.player.core)
  implementation(libs.androidx.compose.remote.player.view)
  implementation(libs.androidx.compose.remote.player.compose)

  debugImplementation(libs.androidx.compose.ui.test.manifest)

  testImplementation(project(":robolectric"))
  testImplementation(libs.junit4)
  testImplementation(libs.androidx.test.core)
  testImplementation(libs.androidx.test.ext.junit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.truth)
}
