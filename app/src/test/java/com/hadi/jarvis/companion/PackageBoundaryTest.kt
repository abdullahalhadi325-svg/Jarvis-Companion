package com.hadi.jarvis.companion

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageBoundaryTest {

    private val basePackage = "com.hadi.jarvis.companion"

    private val allowedRootFiles = setOf(
        "JarvisApplication.kt",
    )

    private val isolatedModules = setOf(
        "audio",
        "speech",
        "orb",
        "router",
        "tools",
        "phone",
        "context",
        "profiler",
        "models",
        "online",
        "ledger",
        "proactive",
        "document",
        "diagnostics",
        "sync",
        "wizard",
        "vault",
        "prayer",
        "organizer",
        "notify",
        "screen",
        "doctor",
        "emergency",
    )

    // Explicit internal dependency allowlist:
    // ui -> ui, controller, orb, core
    // controller -> controller, core
    // tools -> tools, core, phone
    // all other modules -> itself, core
    // core -> core
    private val allowedInternalImports: Map<String, Set<String>> = buildMap {
        put("core", setOf("core"))
        put("controller", setOf("controller", "core"))
        put("ui", setOf("ui", "controller", "orb", "core"))
        isolatedModules.forEach { module ->
            put(module, setOf(module, "core"))
        }
        put("tools", setOf("tools", "core", "phone"))
    }

    private val sourceExtensions = setOf("kt", "java")

    @Test
    fun `package boundaries enforce explicit ui to controller to core and module to core allowlist`() {
        val sourceRoot = locateMainSourceRoot()
        val violations = mutableListOf<String>()
        val knownPackages = allowedInternalImports.keys

        // (a) & (b) Scan root-package source files (.kt and .java); only composition-root allowlist files may reside there.
        val rootSourceFiles = sourceRoot.listFiles()
            ?.filter { it.isJvmSourceFile() }
            .orEmpty()
        for (requiredRootFile in allowedRootFiles) {
            assertTrue(
                "Expected composition-root file '$requiredRootFile' to exist in ${sourceRoot.path}",
                File(sourceRoot, requiredRootFile).isFile,
            )
        }
        for (rootFile in rootSourceFiles) {
            if (rootFile.name !in allowedRootFiles) {
                violations += "Disallowed root-package file '${rootFile.name}' (allowed root files: $allowedRootFiles)"
            }
            verifyDeclaredPackage(sourceRoot, rootFile, violations)
            val internalRefs = extractInternalReferences(rootFile)
            for (target in internalRefs) {
                if (target !in knownPackages) {
                    violations += "${rootFile.name} (root package) references unknown package '$target'"
                }
            }
        }

        // (c) Reject any top-level package directory not in the known module list.
        val topLevelDirs = sourceRoot.listFiles()
            ?.filter { it.isDirectory }
            .orEmpty()
        for (dir in topLevelDirs) {
            if (dir.name !in knownPackages) {
                violations += "Unknown top-level package '${dir.name}' under $basePackage (allowed: $knownPackages)"
            }
        }

        // (d) Enforce existing internal dependency rules and declared package matching across all known packages.
        for ((pkg, allowedTargets) in allowedInternalImports) {
            val pkgDir = File(sourceRoot, pkg)
            assertTrue("Expected package directory to exist: ${pkgDir.path}", pkgDir.isDirectory)

            val sourceFiles = pkgDir.walkTopDown().filter { it.isJvmSourceFile() }.toList()
            assertTrue("Expected at least one Kotlin or Java file in package '$pkg'", sourceFiles.isNotEmpty())

            for (file in sourceFiles) {
                verifyDeclaredPackage(sourceRoot, file, violations)
                val internalRefs = extractInternalReferences(file)
                for (target in internalRefs) {
                    if (target !in allowedTargets) {
                        violations += "${file.name} (package '$pkg') illegally references '$target' (allowed: $allowedTargets)"
                    }
                }
            }
        }

        assertTrue(
            "Package boundary violations detected:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun `llama-lib native bridge is only accessed through router and models or composition root`() {
        val sourceRoot = locateMainSourceRoot()
        val allowedLlamaPackages = setOf("router", "models")
        val violations = mutableListOf<String>()

        val allSourceFiles = sourceRoot.walkTopDown().filter { it.isJvmSourceFile() }.toList()
        for (file in allSourceFiles) {
            val relative = file.relativeTo(sourceRoot).invariantSeparatorsPath
            val topPkg = relative.substringBefore('/')
            val isRootFile = !relative.contains('/') && file.name in allowedRootFiles

            val referencesLlama = file.readLines().any { line ->
                val trimmed = line.trim()
                !trimmed.startsWith("//") && !trimmed.startsWith("*") &&
                    (trimmed.contains("com.arm.aichat") || trimmed.contains("InferenceEngine"))
            }

            if (referencesLlama && topPkg !in allowedLlamaPackages && !isRootFile) {
                violations += "${file.name} in package '$topPkg' illegally references llama-lib (allowed only in $allowedLlamaPackages and root)"
            }
        }

        assertTrue(
            "Disallowed llama-lib references detected:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    private fun File.isJvmSourceFile(): Boolean = isFile && extension.lowercase() in sourceExtensions

    private fun verifyDeclaredPackage(
        sourceRoot: File,
        file: File,
        violations: MutableList<String>,
    ) {
        val expectedPackage = expectedPackageForFile(sourceRoot, file)
        val declaredPackage = extractDeclaredPackage(file)
        if (declaredPackage != expectedPackage) {
            violations += "${file.name} declares package '${declaredPackage ?: "<none>"}' " +
                "which does not match expected package '$expectedPackage'"
        }
    }

    private fun expectedPackageForFile(sourceRoot: File, file: File): String {
        val parentDir = file.parentFile ?: error("Missing parent directory for ${file.path}")
        val relativeDir = parentDir.relativeTo(sourceRoot).invariantSeparatorsPath
        return if (relativeDir.isEmpty() || relativeDir == ".") {
            basePackage
        } else {
            "$basePackage.${relativeDir.replace('/', '.')}"
        }
    }

    private fun extractDeclaredPackage(file: File): String? {
        val packageRegex = Regex(
            """^\s*package\s+([a-zA-Z_][a-zA-Z0-9_]*(?:\.[a-zA-Z_][a-zA-Z0-9_]*)*)\s*;?\s*(?://.*|/\*.*\*/\s*)?$""",
        )
        var inBlockComment = false
        for (rawLine in file.readLines()) {
            var line = rawLine.trim()
            if (inBlockComment) {
                val endIdx = line.indexOf("*/")
                if (endIdx < 0) continue
                line = line.substring(endIdx + 2).trim()
                inBlockComment = false
            }
            if (line.startsWith("/*")) {
                val endIdx = line.indexOf("*/", startIndex = 2)
                if (endIdx < 0) {
                    inBlockComment = true
                    continue
                }
                line = line.substring(endIdx + 2).trim()
            }
            if (line.isEmpty() || line.startsWith("//")) {
                continue
            }
            return packageRegex.matchEntire(line)?.groupValues?.get(1)
        }
        return null
    }

    private fun extractInternalReferences(file: File): Set<String> {
        val refs = mutableSetOf<String>()
        val importRegex = Regex(
            """^\s*import\s+(?:static\s+)?${Regex.escape(basePackage)}\.([a-zA-Z0-9_]+)(?:\.|\s|;|$)""",
        )
        val inlineRegex = Regex("""${Regex.escape(basePackage)}\.([a-zA-Z0-9_]+)(?=[^a-zA-Z0-9_]|$)""")

        for (line in file.readLines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("package ") || trimmed.startsWith("//") || trimmed.startsWith("*")) {
                continue
            }
            importRegex.find(line)?.let { match ->
                val sub = match.groupValues[1]
                if (sub != "R" && sub != "BuildConfig") {
                    refs += sub
                }
            }
            inlineRegex.findAll(line).forEach { match ->
                val sub = match.groupValues[1]
                if (sub != "R" && sub != "BuildConfig") {
                    refs += sub
                }
            }
        }
        return refs
    }

    private fun locateMainSourceRoot(): File {
        val relativePackagePath = "src/main/java/com/hadi/jarvis/companion"
        val candidates = listOf(
            File(relativePackagePath),
            File("app/$relativePackagePath"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate main source root from working dir: ${File(".").absolutePath}")
    }
}
