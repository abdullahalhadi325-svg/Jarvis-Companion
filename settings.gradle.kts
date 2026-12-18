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

gradle.buildFinished {
    val failure = it.failure
    if (failure != null) {
        var current: Throwable? = failure
        var depth = 0
        while (current != null && depth < 8) {
            val msg = (current.message ?: current.javaClass.name)
                .replace("\n", " | ").take(900)
            println("::error file=settings.gradle.kts,line=1::BUILDFAIL[$depth] $msg")
            current = current.cause
            depth++
        }
    }
}

println("::error file=settings.gradle.kts,line=1::SETTINGS_EVALUATED")
