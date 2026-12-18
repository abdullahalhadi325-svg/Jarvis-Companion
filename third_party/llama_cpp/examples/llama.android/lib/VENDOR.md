# Vendored llama.cpp Android Library

- **Upstream repository:** `https://github.com/ggml-org/llama.cpp`
- **Upstream path:** `examples/llama.android/lib/**`, `examples/llama.android/gradle/libs.versions.toml`, and root CMake dependencies (`CMakeLists.txt`, `cmake/`, `ggml/`, `src/`, `include/`, `common/`, `vendor/`, `licenses/`, `LICENSE`)
- **Pinned tag:** `v1.2.0` (`llama.cpp : bump version to 1.2.0 (#34894)`)
- **Pinned commit SHA:** `7b923e60af99239b876f33c192b736623ab573cf`
- **Pinned commit date:** `2026-12-16T10:23:06Z`
- **License:** MIT (`../../../../LICENSE` and `../../../../licenses/`, verbatim from upstream)
- **NDK version:** `29.0.13113456`
- **CMake version:** `3.31.6`

## Vendored File List

- Root llama.cpp sources under `third_party/llama_cpp/`:
  - `CMakeLists.txt`
  - `LICENSE`
  - `licenses/**`
  - `cmake/**`
  - `ggml/**`
  - `src/**`
  - `include/**`
  - `common/**`
  - `vendor/**`
- Android library module under `third_party/llama_cpp/examples/llama.android/`:
  - `gradle/libs.versions.toml` (reference snapshot of upstream versions)
  - `lib/.gitignore`
  - `lib/build.gradle.kts`
  - `lib/consumer-rules.pro`
  - `lib/proguard-rules.pro`
  - `lib/src/main/AndroidManifest.xml`
  - `lib/src/main/cpp/CMakeLists.txt`
  - `lib/src/main/cpp/ai_chat.cpp`
  - `lib/src/main/cpp/logging.h`
  - `lib/src/main/java/com/arm/aichat/AiChat.kt`
  - `lib/src/main/java/com/arm/aichat/InferenceEngine.kt`
  - `lib/src/main/java/com/arm/aichat/gguf/FileType.kt`
  - `lib/src/main/java/com/arm/aichat/gguf/GgufMetadata.kt`
  - `lib/src/main/java/com/arm/aichat/gguf/GgufMetadataReader.kt`
  - `lib/src/main/java/com/arm/aichat/internal/InferenceEngineImpl.kt`
  - `lib/src/main/java/com/arm/aichat/internal/gguf/GgufMetadataReaderImpl.kt`
  - `lib/src/test/java/android/llama/cpp/ExampleUnitTest.kt`
  - `lib/src/androidTest/java/android/llama/cpp/ExampleInstrumentedTest.kt`
- `examples/llama.android/app` was intentionally NOT vendored.

## Local Changes

All upstream `llama.cpp`/`ggml` sources, `CMakeLists.txt`, `ai_chat.cpp`, and all vendored Kotlin/JNI logic (including `@FastNative` annotations in `InferenceEngineImpl.kt`) are **100% verbatim** with zero new C/C++ functions or JNI glue added.

Only the following approved local changes were applied:

1. **`minSdk` 33 -> 29 (`lib/build.gradle.kts`):** Lowered `defaultConfig.minSdk` from `33` to `29` per owner decision 2 so the Huawei P30 (Android 10, API 29) remains installable. Note: `@FastNative` annotations in `InferenceEngineImpl.kt` are intentionally kept untouched and still require real-device verification on API 29.
2. **API 29 logging guard (`lib/src/main/cpp/logging.h:25-31`):** Guarded `__android_log_is_loggable(prio, LOG_TAG, LOG_MIN_LEVEL)` (introduced in Android API 30) with `#if __ANDROID_API__ >= 30 ... #else return prio >= LOG_MIN_LEVEL; #endif` per explicit owner approval on 2026-12-18 so `ai_chat.cpp` compiles and links cleanly against NDK API 29 (`liblog.so` on API 29 does not export `__android_log_is_loggable`).
3. **`abiFilters` `["arm64-v8a", "x86_64"]` -> `["arm64-v8a"]` (`lib/build.gradle.kts`):** Narrowed to `arm64-v8a` only to match the Jarvis Companion target ABI and avoid unused x86_64 native builds.
4. **AGP 9.1.1 built-in Kotlin & JVM 11 alignment (`lib/build.gradle.kts`):** Removed `alias(libs.plugins.jetbrains.kotlin.android)` and the `kotlin { jvmToolchain(17) }` block because root AGP `9.1.1` provides built-in Kotlin support and `:app` compiles targeting `JavaVersion.VERSION_11`. Aligned `compileOptions` to `JavaVersion.VERSION_11` so `:app` and `:llama-lib` share compatible bytecode targets.
5. **Dependency catalog alignment without adding new dependencies (`lib/build.gradle.kts`):** Replaced `androidx.core.ktx` and `androidx.datastore.preferences` (neither is imported anywhere in `lib/src/`) with `libs.kotlinx.coroutines.android` and `libs.kotlinx.coroutines.core` already present in root `gradle/libs.versions.toml` (required directly by `InferenceEngine.kt` and `InferenceEngineImpl.kt`), and removed `androidx.junit` androidTest dependency (no instrumented tests run in this workflow) plus `publishing` block not needed for an internal `:llama-lib` project module.
