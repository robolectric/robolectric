package org.robolectric.gradle

import java.io.File
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.plugins.ExtensionAware
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType

class RoboJavaModulePlugin : Plugin<Project> {
  override fun apply(project: Project) {
    project.pluginManager.apply("java-library")
    project.pluginManager.apply("org.robolectric.gradle.AarDepsPlugin")

    val skipErrorProne = System.getenv("SKIP_ERRORPRONE") == "true"
    if (!skipErrorProne) {
      project.pluginManager.apply("net.ltgt.errorprone")
      project.dependencies.add("errorprone", project.libs.findLibrary("error-prone-core").get())
      project.pluginManager.apply("org.robolectric.gradle.ErrorProneReportPlugin")
    }

    project.tasks.withType<JavaCompile>().configureEach {
      sourceCompatibility = JavaVersion.VERSION_11.toString()
      targetCompatibility = JavaVersion.VERSION_11.toString()

      // Show all warnings except boot classpath
      if (System.getProperty("lint") != null && System.getProperty("lint") != "false") {
        options.compilerArgs.add("-Xlint:all") // Turn on all warnings
      }

      options.compilerArgs.add("-Xlint:-options") // Turn off "missing" bootclasspath warning
      options.encoding = "utf-8" // Make sure source encoding is UTF-8

      if (!skipErrorProne) {
        val ep = (options as ExtensionAware).extensions.findByName("errorprone")
        if (ep != null) {
          @Suppress("UNCHECKED_CAST")
          val args = ep.javaClass.getMethod("getErrorproneArgs").invoke(ep) as ListProperty<String>
          args.addAll(
            "-Xep:CheckReturnValue:ERROR",
            "-XepOpt:CheckReturnValue:CheckAllConstructors=true",
            // The JDK doesn't annotate these with @CheckReturnValue, so name them here.
            "-XepOpt:CheckReturnValue:Packages=java.lang.invoke",
          )
        }
      }
    }

    val provideBuildClasspath =
      project.tasks.register<ProvideBuildClasspathTask>("provideBuildClasspath") {
        project.extensions.configure<JavaPluginExtension> {
          val outDir = sourceSets.getByName("test").output.resourcesDir

          outFile.set(File(outDir, "robolectric-deps.properties"))
        }
      }

    ProvideBuildClasspathTask.configure(project, provideBuildClasspath)

    project.tasks.withType<Test>().configureEach {
      dependsOn(provideBuildClasspath)

      // Otherwise Gradle runs static inner classes like TestRunnerSequenceTest$SimpleTest
      exclude("**/*$*")

      configureTestTask()
    }
  }

  private val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")
}
