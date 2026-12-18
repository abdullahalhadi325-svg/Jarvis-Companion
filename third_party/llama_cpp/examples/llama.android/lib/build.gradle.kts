plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.arm.aichat"
    compileSdk = 34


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
                arguments += "-DCMAKE_MESSAGE_LOG_LEVEL=DEBUG"
                arguments += "-DCMAKE_VERBOSE_MAKEFILE=ON"

                arguments += "-DBUILD_SHARED_LIBS=ON"
                arguments += "-DLLAMA_BUILD_APP=OFF"
                arguments += "-DLLAMA_BUILD_COMMON=ON"
                arguments += "-DLLAMA_OPENSSL=OFF"

                arguments += "-DGGML_NATIVE=OFF"
                arguments += "-DGGML_BACKEND_DL=ON"
                arguments += "-DGGML_CPU_ALL_VARIANTS=ON"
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
                "--strip-components=1", "--wildcards",
                "*/CMakeLists.txt", "*/LICENSE", "*/licenses/*", "*/cmake/*",
                "*/ggml/*", "*/src/*", "*/include/*", "*/common/*", "*/vendor/*",
            ).inheritIO().start()
            check(tar.waitFor() == 0) { "llama.cpp vendor extract failed" }
            check(vendorRoot.resolve("CMakeLists.txt").exists()) { "vendor tree incomplete" }
        }
        // Diagnostic: manual cmake configure, surface tail as annotations.
        try {
            val sdk = File(System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT") ?: "")
            val ndk = File(sdk, "ndk").listFiles()?.sortedBy { it.name }?.lastOrNull()
            println("::warning file=third_party/llama_cpp/examples/llama.android/lib/build.gradle.kts,line=1::SDK=$sdk NDK=$ndk")
            val cmakeBin = File(sdk, "cmake").listFiles()?.sortedBy { it.name }?.lastOrNull()
                ?.resolve("bin/cmake")?.absolutePath ?: "cmake"
            println("::warning file=third_party/llama_cpp/examples/llama.android/lib/build.gradle.kts,line=1::CMAKE=$cmakeBin")
            if (ndk != null) {
                val outDir = File(System.getProperty("java.io.tmpdir"), "llama-cmake-diag")
                outDir.deleteRecursively()
                val cmd = listOf(
                    cmakeBin, "-S", File(llamaVendorRootPath, "examples/llama.android/lib/src/main/cpp").absolutePath,
                    "-B", outDir.absolutePath,
                    "-DCMAKE_TOOLCHAIN_FILE=" + File(ndk, "build/cmake/android.toolchain.cmake").absolutePath,
                    "-DANDROID_ABI=arm64-v8a", "-DANDROID_PLATFORM=android-29",
                    "-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON",
                    "-DLLAMA_BUILD_APP=OFF", "-DLLAMA_BUILD_COMMON=ON", "-DLLAMA_OPENSSL=OFF",
                    "-DGGML_NATIVE=OFF", "-DGGML_BACKEND_DL=ON",
                    "-DGGML_CPU_ALL_VARIANTS=ON", "-DGGML_LLAMAFILE=OFF",
                )
                val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
                val output = proc.inputStream.bufferedReader().readText()
                val rc = proc.waitFor()
                println("::warning file=third_party/llama_cpp/examples/llama.android/lib/build.gradle.kts,line=1::CMAKE_DIAG_RC=$rc")
                output.lines().takeLast(25).forEach { line ->
                    if (line.isNotBlank()) println(
                        "::error file=third_party/llama_cpp/examples/llama.android/lib/build.gradle.kts,line=1::" +
                            line.replace("%", "%25").take(800)
                    )
                }
            }
        } catch (e: Exception) {
            println("::error file=third_party/llama_cpp/examples/llama.android/lib/build.gradle.kts,line=1::DIAG_EX " + e.message)
        }
    }
}
tasks.named("preBuild") { dependsOn(fetchLlamaVendor) }
tasks.matching { it.name.startsWith("configureCMake") }.configureEach {
    doFirst { println("::warning file=third_party/llama_cpp/examples/llama.android/lib/build.gradle.kts,line=1::CONFIGURE_CMAKE_START") }
}
tasks.matching { it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake") }
    .configureEach { dependsOn(fetchLlamaVendor) }
