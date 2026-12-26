@file:Suppress("SpreadOperator")

package org.robolectric.annotation.processing.ksp

import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.processing.SymbolProcessorProvider
import com.google.devtools.ksp.symbol.ClassKind
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSFile
import org.robolectric.annotation.processing.ShadowInfo
import org.robolectric.annotation.processing.generator.ShadowProviderGenerator

/** Java package for the generated `Shadows` class (required). */
private const val PACKAGE_OPT = "org.robolectric.annotation.processing.shadowPackage"

/**
 * Whether the provider advertises packages for instrumentation via
 * [org.robolectric.internal.ShadowProvider.getProvidedPackageNames]. Defaults to `true`.
 */
private const val SHOULD_INSTRUMENT_PKG_OPT =
  "org.robolectric.annotation.processing.shouldInstrumentPackage"

/**
 * The `@javax.annotation.Priority` value on the generated `Shadows` class. Defaults to `0` (no
 * annotation emitted).
 */
private const val PRIORITY_OPT = "org.robolectric.annotation.processing.priority"

// These option keys are part of Robolectric's user-facing annotation-processor contract (and mirror
// the javac processor's RobolectricProcessor); the literal values must not change.
class RobolectricKspProcessorProvider : SymbolProcessorProvider {
  override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor =
    RobolectricKspProcessor(environment)
}

private class RobolectricKspProcessor(private val environment: SymbolProcessorEnvironment) :
  SymbolProcessor {
  private var generated = false

  override fun process(resolver: Resolver): List<KSAnnotated> {
    // The javac processor also throws when this required option is missing.
    val shadowPackage =
      requireNotNull(environment.options[PACKAGE_OPT]?.ifBlank { null }) {
        "no package specified for $PACKAGE_OPT"
      }

    val shouldInstrumentPackages =
      environment.options[SHOULD_INSTRUMENT_PKG_OPT]?.toBoolean() ?: true
    val priority = environment.options[PRIORITY_OPT]?.toIntOrNull() ?: 0

    val sourceFiles = linkedSetOf<KSFile>()
    val shadowInfos = mutableListOf<ShadowInfo>()

    resolver.getSymbolsWithAnnotation(IMPLEMENTS_ANNOTATION).forEach { symbol ->
      val declaration = symbol as? KSClassDeclaration ?: return@forEach
      if (declaration.classKind != ClassKind.CLASS) {
        return@forEach
      }

      declaration.containingFile?.let(sourceFiles::add)
      val shadowInfo = declaration.toShadowInfo(resolver, environment.logger)
      if (shadowInfo == null) {
        environment.logger.error(
          "Unable to resolve @Implements target for '${declaration.qualifiedName?.asString()}'",
        )
        return@forEach
      }
      shadowInfos += shadowInfo
    }

    val binderImplementations = mutableMapOf<String, String>()
    resolver
      .getSymbolsWithAnnotation(IMPLEMENTS_BINDER_ANNOTATION)
      .filterIsInstance<KSClassDeclaration>()
      .forEach { declaration ->
        declaration.containingFile?.let(sourceFiles::add)
        val binderInterface = declaration.implementedBinderInterface()
        if (binderInterface == null) {
          environment.logger.error("@ImplementsBinder: <value> must be an interface", declaration)
        } else {
          binderImplementations[declaration.binaryName()] = binderInterface
        }
      }

    if ((shadowInfos.isNotEmpty() || binderImplementations.isNotEmpty()) && !generated) {
      val dependencies = Dependencies(aggregating = true, *sourceFiles.toTypedArray())
      val generator =
        ShadowProviderGenerator(
          shadowInfos,
          binderImplementations,
          shadowPackage,
          shouldInstrumentPackages,
          priority,
        )
      environment.codeGenerator
        .createNewFile(dependencies, shadowPackage, ShadowProviderGenerator.GEN_CLASS, "java")
        .use { it.write(generator.generate().toByteArray()) }
      environment.codeGenerator
        .createNewFileByPath(dependencies, ShadowProviderGenerator.SERVICE_FILE, "")
        .use { it.write(generator.generateServiceFile().toByteArray()) }
      generated = true
    }

    return emptyList()
  }
}
