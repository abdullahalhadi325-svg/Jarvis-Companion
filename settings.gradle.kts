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

// Capture Kotlin compiler error lines (with file:line) as annotations.
gradle.projectsEvaluated {
    rootProject.subprojects.forEach { project ->
        project.tasks.matching { it.name.contains("compile") && it.name.contains("Kotlin") }
            .configureEach {
                val task = this
                task.doFirst {
                    task.logging.addStandardOutputListener { message ->
                        val text = message.toString()
                        if (text.contains("e: ") || text.contains("error:")) {
                            println("::error::KOTLIN " + text.replace("\n", " | ").take(900))
                        }
                    }
                    task.logging.addStandardErrorListener { message ->
                        val text = message.toString()
                        if (text.contains("e: ") || text.contains("error:")) {
                            println("::error::KOTLIN " + text.replace("\n", " | ").take(900))
                        }
                    }
                }
            }
    }
}
