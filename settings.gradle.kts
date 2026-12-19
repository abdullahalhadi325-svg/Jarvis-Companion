pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    mavenCentral()
  }
}

rootProject.name = "Jarvis Companion"

include(":app")
include(":llama-lib")
project(":llama-lib").projectDir = file("third_party/llama_cpp/examples/llama.android/lib")


// Surface build failure causes as GitHub Actions annotations so compile/test
// errors are visible without log access.
gradle.buildFinished {
    val failure = this.failure
    if (failure != null) {
        var cause: Throwable? = failure
        var depth = 0
        while (cause != null && depth < 6) {
            val msg = (cause.message ?: cause.javaClass.name).take(6000)
            msg.lineSequence().filter { it.isNotBlank() }.take(25).forEach { line ->
                println("::error::BUILD_FAILURE[$depth] " + line.take(900))
            }
            cause.suppressed.forEach { sup ->
                println("::error::SUPPRESSED " + (sup.message ?: sup.javaClass.name).take(900))
            }
            if (depth == 3) {
                cause.stackTrace.take(15).forEach { el ->
                    println("::error::STACK $el")
                }
            }
            cause = cause.cause
            depth++
        }
    }
}


// Capture Kotlin compiler "e: file://...:line:col" lines as annotations.
gradle.projectsEvaluated {
    val seen = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    val printing = java.util.concurrent.atomic.AtomicBoolean(false)
    rootProject.subprojects.forEach { project ->
        project.tasks.matching { it.name == "compileDebugKotlin" }.configureEach {
            val task = this
            task.doFirst {
                val listener = org.gradle.api.logging.StandardOutputListener { message ->
                    if (printing.get()) return@StandardOutputListener
                    val text = message.toString()
                    text.lineSequence().forEach { line ->
                        val trimmed = line.trim()
                        if ((trimmed.startsWith("e: file") || trimmed.startsWith("e: /")) &&
                            seen.add(trimmed) && seen.size <= 20
                        ) {
                            printing.set(true)
                            try {
                                println("::error::KERR " + trimmed.take(900))
                            } finally {
                                printing.set(false)
                            }
                        }
                    }
                }
                task.logging.addStandardOutputListener(listener)
                task.logging.addStandardErrorListener(listener)
            }
        }
    }
}

// Surface failing unit-test names as annotations.
gradle.projectsEvaluated {
    rootProject.subprojects.forEach { project ->
        project.tasks.matching { it.name == "testDebugUnitTest" }.configureEach {
            doLast {
                val dir = project.layout.buildDirectory.dir("test-results/testDebugUnitTest").get().asFile
                dir.listFiles { f -> f.name.endsWith(".xml") }?.forEach { f ->
                    val text = f.readText()
                    Regex("""<testcase name="([^"]+)" classname="([^"]+)"[^>]*>\s*<(failure|error) message="([^"]*)"""")
                        .findAll(text).forEach { m ->
                            println("::error::TESTFAIL ${m.groupValues[2]}.${m.groupValues[1]} :: ${m.groupValues[4].take(500)}")
                        }
                }
            }
        }
    }
}
