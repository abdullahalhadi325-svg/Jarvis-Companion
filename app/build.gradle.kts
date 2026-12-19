import groovy.json.JsonSlurper
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
}

// Release signing credentials from the environment (platform patch).
val releaseKeystorePath = System.getenv("KEYSTORE_PATH")
val releaseStorePassword = System.getenv("KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("KEY_ALIAS")
val releaseKeyPassword = System.getenv("KEY_PASSWORD")
val hasReleaseSigning = listOf(
  releaseKeystorePath, releaseStorePassword, releaseKeyAlias, releaseKeyPassword
).all { !it.isNullOrBlank() }

android {
  namespace = "com.hadi.jarvis.companion"
  compileSdk = 34

  defaultConfig {
    applicationId = "com.hadi.jarvis.companion"
    minSdk = 29
    targetSdk = 34
    versionCode = 1
    versionName = "1.0"

    ndk {
      abiFilters += listOf("arm64-v8a")
    }
  }

  // Signing (platform patch after AI Studio export): release signing reads
  // exactly KEYSTORE_PATH, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD from
  // the environment (declared above the android block). Debug uses the
  // standard Android debug signing fallback.
  signingConfigs {
    if (hasReleaseSigning) {
      create("release") {
        storeFile = file(releaseKeystorePath!!)
        storePassword = releaseStorePassword
        keyAlias = releaseKeyAlias
        keyPassword = releaseKeyPassword
      }
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.findByName("release")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
  }
  packaging {
    jniLibs {
      useLegacyPackaging = true
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

abstract class FetchSherpaAarTask : DefaultTask() {
  @get:Input
  abstract val releaseTag: Property<String>

  @get:Input
  abstract val expectedSizeBytes: Property<Long>

  @get:Input
  abstract val expectedSha256: Property<String>

  @get:OutputFile
  abstract val outputFile: RegularFileProperty

  @TaskAction
  fun fetch() {
    val targetFile = outputFile.get().asFile
    val tag = releaseTag.get()
    val pinnedSize = expectedSizeBytes.get()
    val pinnedSha256 = expectedSha256.get().lowercase()

    if (targetFile.exists()) {
      val mismatch = verifyArtifact(targetFile, pinnedSize, pinnedSha256)
      if (mismatch != null) {
        throw GradleException(
          "fetchSherpaAar verification failed for existing ${targetFile.absolutePath}: $mismatch",
        )
      }
      logger.lifecycle(
        "fetchSherpaAar: verified existing AAR at ${targetFile.absolutePath} " +
          "(size=$pinnedSize bytes, sha256=$pinnedSha256)",
      )
      return
    }

    val releaseApiUrl = "https://api.github.com/repos/k2-fsa/sherpa-onnx/releases/tags/$tag"
    val apiConn = openConnection(releaseApiUrl, "application/vnd.github+json")
    val apiCode = apiConn.responseCode
    if (apiCode !in 200..299) {
      val errBody = apiConn.errorStream?.bufferedReader()?.readText()?.take(500).orEmpty()
      apiConn.disconnect()
      throw GradleException(
        "fetchSherpaAar failed querying $releaseApiUrl: HTTP $apiCode ${apiConn.responseMessage} $errBody",
      )
    }
    val releaseJson = apiConn.inputStream.bufferedReader().use { it.readText() }
    apiConn.disconnect()

    @Suppress("UNCHECKED_CAST")
    val releaseMap = JsonSlurper().parseText(releaseJson) as Map<String, Any?>
    @Suppress("UNCHECKED_CAST")
    val assets = (releaseMap["assets"] as? List<Map<String, Any?>>).orEmpty()
    val bareVersion = tag.removePrefix("v")
    val preferredNames = setOf("sherpa-onnx-$bareVersion.aar", "sherpa-onnx-$tag.aar")
    val aarAsset = assets.firstOrNull { (it["name"] as? String) in preferredNames }
      ?: throw GradleException(
        "fetchSherpaAar failed: expected standard AAR (${preferredNames.joinToString(" or ")}) not found in k2-fsa/sherpa-onnx release $tag",
      )

    val downloadUrl = (aarAsset["browser_download_url"] as? String)
      ?.takeIf { it.isNotBlank() }
      ?: throw GradleException(
        "fetchSherpaAar failed: missing browser_download_url on asset ${aarAsset["name"]}",
      )

    logger.lifecycle("fetchSherpaAar resolved URL: $downloadUrl")

    targetFile.parentFile.mkdirs()
    val partFile = File(targetFile.parentFile, "${targetFile.name}.part")
    if (partFile.exists()) partFile.delete()

    val dlConn = openConnection(downloadUrl, "application/octet-stream")
    val dlCode = dlConn.responseCode
    if (dlCode !in 200..299) {
      val errBody = dlConn.errorStream?.bufferedReader()?.readText()?.take(500).orEmpty()
      dlConn.disconnect()
      throw GradleException(
        "fetchSherpaAar download failed from $downloadUrl: HTTP $dlCode ${dlConn.responseMessage} $errBody",
      )
    }

    dlConn.inputStream.use { input ->
      partFile.outputStream().use { output ->
        input.copyTo(output)
      }
    }
    dlConn.disconnect()

    if (!partFile.exists() || partFile.length() == 0L) {
      partFile.delete()
      throw GradleException("fetchSherpaAar failed: downloaded file from $downloadUrl is empty")
    }

    val mismatch = verifyArtifact(partFile, pinnedSize, pinnedSha256)
    if (mismatch != null) {
      partFile.delete()
      throw GradleException(
        "fetchSherpaAar downloaded artifact verification failed from $downloadUrl: $mismatch",
      )
    }

    if (!partFile.renameTo(targetFile)) {
      partFile.copyTo(targetFile, overwrite = true)
      partFile.delete()
    }

    logger.lifecycle(
      "fetchSherpaAar downloaded and verified ${targetFile.name}: size=$pinnedSize bytes, sha256=$pinnedSha256",
    )
  }

  private fun verifyArtifact(
    file: File,
    pinnedSize: Long,
    pinnedSha256: String,
  ): String? {
    val actualSize = file.length()
    val actualSha256 = sha256Hex(file)
    if (actualSize != pinnedSize || !actualSha256.equals(pinnedSha256, ignoreCase = true)) {
      return "expected size=$pinnedSize bytes sha256=$pinnedSha256, got size=$actualSize bytes sha256=$actualSha256"
    }
    return null
  }

  private fun openConnection(url: String, accept: String): HttpURLConnection {
    var currentUrl = url
    repeat(6) {
      val conn = (URI(currentUrl).toURL().openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = 20_000
        readTimeout = 180_000
        setRequestProperty("User-Agent", "JarvisCompanion-Gradle")
        setRequestProperty("Accept", accept)
      }
      val code = conn.responseCode
      if (code in 301..308) {
        val location = conn.getHeaderField("Location")
        conn.disconnect()
        if (location.isNullOrBlank()) {
          throw GradleException("HTTP $code redirect without Location header from $currentUrl")
        }
        currentUrl = URI(currentUrl).resolve(location).toString()
      } else {
        return conn
      }
    }
    throw GradleException("Too many redirects while requesting $url")
  }

  private fun sha256Hex(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
      val buffer = ByteArray(8192)
      while (true) {
        val read = input.read(buffer)
        if (read <= 0) break
        digest.update(buffer, 0, read)
      }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
  }
}

val fetchSherpaAar by tasks.registering(FetchSherpaAarTask::class) {
  group = "build setup"
  description = "Downloads and verifies the official sherpa-onnx v1.13.8 Android AAR into app/libs/sherpa-onnx-v1.13.8.aar"
  releaseTag.set("v1.13.8")
  expectedSizeBytes.set(50_129_134L)
  expectedSha256.set("633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96")
  outputFile.set(layout.projectDirectory.file("libs/sherpa-onnx-v1.13.8.aar"))
}

tasks.named("preBuild") {
  dependsOn(fetchSherpaAar)
}

dependencies {
  implementation(project(":llama-lib"))
  implementation(files("libs/sherpa-onnx-v1.13.8.aar"))
  implementation(libs.commons.compress)
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)

  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
}

// Release builds must fail loudly without signing credentials, never ship unsigned.
tasks.matching { it.name in setOf("assembleRelease", "bundleRelease") }.configureEach {
  doFirst {
    check(hasReleaseSigning) {
      "Release signing credentials absent: set KEYSTORE_PATH, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD"
    }
  }
}

// Fonts are binary and cannot ride the snapshot push; fetch the OFL variable
// fonts from google/fonts at build time if absent (CI). Local copies win.
val fetchJarvisFonts by tasks.registering {
    doLast {
        val fontDir = layout.projectDirectory.dir("src/main/res/font").asFile
        fontDir.mkdirs()
        val fonts = mapOf(
            "outfit.ttf" to "https://github.com/google/fonts/raw/main/ofl/outfit/Outfit%5Bwght%5D.ttf",
            "plus_jakarta_sans.ttf" to "https://github.com/google/fonts/raw/main/ofl/plusjakartasans/PlusJakartaSans%5Bwght%5D.ttf"
        )
        fonts.forEach { (name, url) ->
            val out = File(fontDir, name)
            if (!out.exists() || out.length() == 0L) {
                val proc = ProcessBuilder("curl", "-fL", "-o", out.absolutePath, url)
                    .inheritIO().start()
                check(proc.waitFor() == 0 && out.length() > 0) { "font download failed: $name" }
            }
        }
    }
}
tasks.named("preBuild") { dependsOn(fetchJarvisFonts) }
