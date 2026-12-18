// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.android.library) apply false
  alias(libs.plugins.kotlin.compose) apply false
}

gradle.buildFinished {
    val failure = result.failure
    if (failure != null) {
        var current: Throwable? = failure
        var depth = 0
        while (current != null && depth < 6) {
            val msg = (current.message ?: current.javaClass.name)
                .replace("\n", " | ").take(900)
            println("::error::BUILDFAIL[$depth] $msg")
            current = current.cause
            depth++
        }
    }
}
