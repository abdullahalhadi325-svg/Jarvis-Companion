plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.arm.aichat"
    compileSdk = 34
    ndkVersion = "29.0.13113456"


    defaultConfig {
        minSdk = 29

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")

        ndk {
             abiFilters += listOf("arm64-v8a")
        }
        externalNativeBuild {
            cmake {
                arguments += "-DCMAKE_BUILD_TYPE=Release"
                // No DEBUG message log / verbose makefile: they flood AGP's
                // CXX structured-log record on every configure/build.
                // Cap Ninja compile parallelism (7 CPU variants, -O3 -g):
                // unbounded jobs contend with Gradle/Kotlin on CI runners.
                arguments += "-DCMAKE_JOB_POOLS=compile=3"
                arguments += "-DCMAKE_JOB_POOL_COMPILE=compile"

                arguments += "-DBUILD_SHARED_LIBS=ON"
                arguments += "-DLLAMA_BUILD_APP=OFF"
                arguments += "-DLLAMA_BUILD_COMMON=ON"
                arguments += "-DLLAMA_OPENSSL=OFF"

                arguments += "-DGGML_NATIVE=OFF"
                arguments += "-DGGML_BACKEND_DL=ON"
                arguments += "-DGGML_CPU_ALL_VARIANTS=OFF"
                arguments += "-DGGML_CPU_ARM_ARCH=armv8.2-a+fp16"
                arguments += "-DGGML_LLAMAFILE=OFF"
            }
        }
        aarMetadata {
            minCompileSdk = 34
        }
    }
    externalNativeBuild {
        cmake {
            path("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
}

// Vendor tree (50MB+) is not in the snapshot push; fetch pinned upstream
// sources at build time if absent. Pin: see VENDOR.md.
val llamaVendorRootPath = projectDir.resolve("../../..").canonicalPath
val fetchLlamaVendor by tasks.registering {
    doLast {
        println("::warning file=third_party/llama_cpp/examples/llama.android/lib/build.gradle.kts,line=1::FETCH_START")
        val vendorRoot = File(llamaVendorRootPath)
        if (!vendorRoot.resolve("CMakeLists.txt").exists()) {
            val sha = "7b923e60af99239b876f33c192b736623ab573cf"
            val tmp = File(System.getProperty("java.io.tmpdir"), "llama-$sha.tar.gz")
            if (!tmp.exists() || tmp.length() == 0L) {
                val url = "https://codeload.github.com/ggml-org/llama.cpp/tar.gz/$sha"
                val proc = ProcessBuilder("curl", "-fL", "-o", tmp.absolutePath, url)
                    .inheritIO().start()
                check(proc.waitFor() == 0) { "llama.cpp vendor download failed" }
            }
            vendorRoot.mkdirs()
            val tar = ProcessBuilder(
                "tar", "-xzf", tmp.absolutePath, "-C", vendorRoot.absolutePath,
                "--strip-components=1", "--exclude=*/examples/*", "--wildcards",
                "*/CMakeLists.txt", "*/LICENSE", "*/licenses/*", "*/cmake/*",
                "*/ggml/*", "*/src/*", "*/include/*", "*/common/*", "*/vendor/*",
            ).inheritIO().start()
            check(tar.waitFor() == 0) { "llama.cpp vendor extract failed" }
            check(vendorRoot.resolve("CMakeLists.txt").exists()) { "vendor tree incomplete" }
        }
    }
}
// The vendor fetch can restore upstream logging.h, whose
// __android_log_is_loggable call needs API 30 while minSdk is 29
// (Huawei P30 / Android 10). Re-apply the API-29 guard after every
// fetch, idempotently, before CMake configure/build.
val patchLlamaLoggingGuard by tasks.registering {
    dependsOn(fetchLlamaVendor)
    doLast {
        val header = projectDir.resolve("src/main/cpp/logging.h")
        check(header.exists()) { "logging.h missing: $header" }
        run {
            val original = header.readText()
            val patched = original.replace(
                Regex("""__android_log_is_loggable\s*\([^()]*\)"""),
                "(prio >= LOG_MIN_LEVEL)"
            )
            if (patched != original) {
                header.writeText(patched)
                println("Patched logging.h: API-29 guard re-applied after vendor fetch")
            }
            check(!header.readText().contains("__android_log_is_loggable(")) {
                "logging.h still calls __android_log_is_loggable (API 30) with minSdk 29"
            }
        }
    }
}
tasks.named("preBuild") { dependsOn(patchLlamaLoggingGuard) }
tasks.matching { it.name.startsWith("configureCMake") }.configureEach {
    doFirst { println("::warning file=third_party/llama_cpp/examples/llama.android/lib/build.gradle.kts,line=1::CONFIGURE_CMAKE_START") }
    doLast { println("::warning file=third_party/llama_cpp/examples/llama.android/lib/build.gradle.kts,line=1::CONFIGURE_CMAKE_DONE") }
}
tasks.matching { it.name.startsWith("buildCMake") }.configureEach {
    doFirst { println("::warning file=third_party/llama_cpp/examples/llama.android/lib/build.gradle.kts,line=1::BUILD_CMAKE_START") }
    doLast { println("::warning file=third_party/llama_cpp/examples/llama.android/lib/build.gradle.kts,line=1::BUILD_CMAKE_DONE") }
}
tasks.matching { it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake") }
    .configureEach { dependsOn(patchLlamaLoggingGuard) }
