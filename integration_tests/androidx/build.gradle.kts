plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.robolectric.android.project)
}

android {
  compileSdk { version = release(37) { minorApiLevel = 1 } }
  namespace = "org.robolectric.integrationtests.androidx"

  defaultConfig { minSdk = 24 }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }

  testOptions {
    targetSdk = 36
    unitTests.isIncludeAndroidResources = true
  }
}

dependencies {
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.androidx.constraintlayout)
  implementation(libs.androidx.window)

  // Testing dependencies
  testImplementation(project(":testapp"))
  testImplementation(project(":robolectric"))
  testImplementation(libs.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.credentials)
  testImplementation(libs.androidx.recyclerview)
  testImplementation(libs.material)
  testImplementation(libs.androidx.test.core)
  testImplementation(libs.androidx.test.espresso.core)
  testImplementation(libs.androidx.test.ext.junit)
  testImplementation(libs.androidx.window.core)
  testImplementation(libs.androidx.window.testing)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.truth)
}
