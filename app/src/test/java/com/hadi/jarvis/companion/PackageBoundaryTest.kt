package com.hadi.jarvis.companion

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageBoundaryTest {

    private val basePackage = "com.hadi.jarvis.companion"

    private val isolatedModules = setOf(
        "audio",
        "speech",
        "orb",
        "router",
        "tools",
        "context",
        "profiler",
        "models",
        "online",
        "ledger",
        "proactive",
        "document",
        "diagnostics",
        "sync",
    )

    // Explicit internal dependency allowlist:
    // ui -> controller, core
    // controller -> core
    // all other modules -> core
    // core -> (none)
    private val allowedInternalImports: Map<String, Set<String>> = buildMap {
        put("core", setOf("core"))
        put("controller", setOf("controller", "core"))
        put("ui", setOf("ui", "controller", "core"))
        isolatedModules.forEach { module ->
            put(module, setOf(module, "core"))
        }
    }

    @Test
    fun `package boundaries enforce explicit ui to controller to core and module to core allowlist`() {
        val sourceRoot = locateMainSourceRoot()
        val violations = mutableListOf<String>()

        for ((pkg, allowedTargets) in allowedInternalImports) {
            val pkgDir = File(sourceRoot, pkg)
            assertTrue("Expected package directory to exist: ${pkgDir.path}", pkgDir.isDirectory)

            val ktFiles = pkgDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
            assertTrue("Expected at least one Kotlin file in package '$pkg'", ktFiles.isNotEmpty())

            for (file in ktFiles) {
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

    private fun extractInternalReferences(file: File): Set<String> {
        val refs = mutableSetOf<String>()
        val importRegex = Regex("""^\s*import\s+${Regex.escape(basePackage)}\.([a-zA-Z0-9_]+)(?:\.|\s|$)""")
        val inlineRegex = Regex("""${Regex.escape(basePackage)}\.([a-zA-Z0-9_]+)\.""")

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
