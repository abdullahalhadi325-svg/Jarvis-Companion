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
            val msg = (cause.message ?: cause.javaClass.name)
                .replace("\n", " | ")
                .take(3500)
            println("::error::BUILD_FAILURE[$depth] $msg")
            cause = cause.cause
            depth++
        }
    }
}
