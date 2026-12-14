pluginManagement {
  includeBuild("build-logic")
  repositories {
    // See the comment in dependencyResolutionManagement below.
    maven("https://maven-central.storage-download.googleapis.com/maven2/") {
      name = "MavenCentralGoogleMirror"
    }
    gradlePluginPortal()
    google()
    mavenCentral()
  }
}

dependencyResolutionManagement {
  repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS

  repositories {
    google()
    // CI's downloads from repo.maven.apache.org often fail with 429 responses, so get everything
    // Maven Central hosts from Google's mirror of it first. The mirror syncs about once a day, so
    // an artifact it doesn't have yet is still found on Maven Central after the mirror returns a
    // 404.
    maven("https://maven-central.storage-download.googleapis.com/maven2/") {
      name = "MavenCentralGoogleMirror"
    }
    mavenCentral()
  }
}

rootProject.name = "robolectric-root"

include(
  ":annotations",
  ":errorprone",
  ":integration_tests:androidx",
  ":integration_tests:androidx_test",
  ":integration_tests:commonslogging",
  ":integration_tests:composeui",
  ":integration_tests:ctesque",
  ":integration_tests:dependency-on-stubs",
  ":integration_tests:dynamic-feature:app",
  ":integration_tests:dynamic-feature:feature1",
  ":integration_tests:dynamic-feature:feature2",
  ":integration_tests:firebase",
  ":integration_tests:jacoco-offline",
  ":integration_tests:junit-platform-engine",
  ":integration_tests:junit-vintage-engine",
  ":integration_tests:kotlin",
  ":integration_tests:libphonenumber",
  ":integration_tests:memoryleaks",
  ":integration_tests:mockito",
  ":integration_tests:mockito-experimental",
  ":integration_tests:mockito-kotlin",
  ":integration_tests:mockk",
  ":integration_tests:nativegraphics",
  ":integration_tests:play_services",
  ":integration_tests:powermock",
  ":integration_tests:rap",
  ":integration_tests:rap-kotlin",
  ":integration_tests:rap-ksp",
  ":integration_tests:roborazzi",
  ":integration_tests:room",
  ":integration_tests:sdkcompat",
  ":integration_tests:securityproviders",
  ":integration_tests:simulator:app",
  ":integration_tests:simulator:test",
  ":integration_tests:sparsearray",
  ":integration_tests:testparameterinjector",
  ":integration_tests:versioning",
  ":junit",
  ":junit-platform",
  ":nativeruntime",
  ":pluginapi",
  ":plugins:maven-dependency-resolver",
  ":preinstrumented",
  ":processor",
  ":processor-ksp",
  ":resources",
  ":robolectric",
  ":sandbox",
  ":shadowapi",
  ":shadows:framework",
  ":simulator",
  ":simulator-gradle-plugin",
  ":testapp",
  ":utils",
  ":utils:reflector",
)
