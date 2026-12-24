import java.security.MessageDigest

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.roborazzi)
  alias(libs.plugins.secrets)
}

// Catch a missing packaged built-in before creating an APK, including focused test/build runs.
val verifyBuiltInSkillAssets by tasks.registering {
    val registryFile = rootProject.layout.projectDirectory.file("runtime/cognition/src/main/java/com/halo/runtime/cognition/skills/SkillRegistry.kt")
    val manifestDirectory = layout.projectDirectory.dir("src/main/assets/skills")
    inputs.file(registryFile)
    inputs.dir(manifestDirectory)
    doLast {
        val declared = Regex("(?:SkillId|configurationSkill)\\(\\s*\"(halo\\.[a-z._]+)\"")
            .findAll(registryFile.asFile.readText()).map { it.groupValues[1] }.toSet()
        check(declared.isNotEmpty()) { "No built-in skill declarations found" }
        val bundled = manifestDirectory.asFile.listFiles().orEmpty().filter { it.extension == "json" }.map { file ->
            val id = Regex("\"id\"\\s*:\\s*\"([^\"]+)\"").find(file.readText())?.groupValues?.get(1)
            check(id == file.nameWithoutExtension) { "Built-in manifest identity does not match ${file.name}" }
            requireNotNull(id)
        }
        check(bundled.distinct().size == bundled.size) { "Duplicate bundled skill IDs" }
        val missing = declared - bundled.toSet()
        check(missing.isEmpty()) { "Built-in skills missing manifests: ${missing.sorted().joinToString()}" }
    }
}
val verifyOfflineCommands by tasks.registering {
    val assets = layout.projectDirectory.dir("src/main/assets/b2")
    inputs.dir(assets)
    doLast {
        val pins = mapOf(
            "command.js" to "ebf11fea271afbfda6a98d4694633997b934674fbe6dfc78b3e18735ba2f4f01",
            "python-3.12.0.wasm" to "e5dc5a398b07b54ea8fdb503bf68fb583d533f10ec3f930963e02b9505f7a763",
            "qjs-wasi.wasm" to "2c218412cb8b17e46ee91bea7556ec38f5b9b6bd6312fddd3ceeed14aa71eaaa",
        )
        check(assets.asFile.list()?.toSet() == pins.keys) { "Unexpected or missing B2 command assets" }
        pins.forEach { (name, expected) ->
            val digest = MessageDigest.getInstance("SHA-256")
            assets.file(name).asFile.inputStream().use { stream ->
                val buffer = ByteArray(65536)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            check(digest.digest().joinToString("") { "%02x".format(it) } == expected) {
                "Wrong B2 command bytes: $name. Restore the pinned release artifact."
            }
        }
    }
}
tasks.named("preBuild") { dependsOn(verifyBuiltInSkillAssets, verifyOfflineCommands) }

fun getGitCommitHash(): String {
  System.getenv("GIT_COMMIT")?.trim()?.takeIf { it.isNotEmpty() }?.let { return it.take(12) }
  return try {
    providers.exec {
      workingDir(rootDir)
      commandLine("git", "rev-parse", "--short=12", "HEAD")
    }.standardOutput.asText.get().trim().ifEmpty { "unknown" }
  } catch (_: Exception) {
    "unknown"
  }
}

fun getGitDirty(): Boolean {
  return try {
    providers.exec {
      workingDir(rootDir)
      commandLine("git", "status", "--porcelain")
    }.standardOutput.asText.get().trim().isNotEmpty()
  } catch (_: Exception) {
    false
  }
}

android {
  namespace = "com.halo.app"
  externalNativeBuild.cmake {
    path = file("src/main/cpp/b2/CMakeLists.txt")
    version = "3.22.1"
  }
  sourceSets.getByName("debug").assets.srcDir("schemas")
  compileSdk = 37

  defaultConfig {
    applicationId = "com.aistudio.braintool.xkqzps"
    minSdk = 26
    targetSdk = 37
    versionCode = 3
    versionName = "1.0-beta.1"

    buildConfigField("String", "GIT_COMMIT", "\"${getGitCommitHash()}\"")
    buildConfigField("Boolean", "GIT_DIRTY", getGitDirty().toString())
    buildConfigField("String", "HALO_GIT_COMMIT", "\"${getGitCommitHash()}\"")
    buildConfigField("Boolean", "HALO_GIT_DIRTY", getGitDirty().toString())
    buildConfigField("String", "HALO_SOURCE_ID", "\"${getGitCommitHash()}${if (getGitDirty()) "+dirty" else ""}\"")
    buildConfigField("Boolean", "HALO_INK_QUALIFICATION", "false")

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    val customDebugKeystore = file("${rootDir}/debug.keystore")
    if (customDebugKeystore.exists()) {
      create("debugConfig") {
        storeFile = customDebugKeystore
        storePassword = "android"
        keyAlias = "androiddebugkey"
        keyPassword = "android"
      }
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      buildConfigField("Boolean", "HALO_INK_QUALIFICATION",
        (providers.gradleProperty("haloInkQualification").orNull == "true").toString())
      val debugConfig = signingConfigs.findByName("debugConfig")
      if (debugConfig != null) {
        signingConfig = debugConfig
      }
    }
    create("benchmark") {
      initWith(getByName("release"))
      signingConfig = signingConfigs.findByName("debugConfig")
        ?: signingConfigs.getByName("debug")
      matchingFallbacks += listOf("release")
      isDebuggable = false
      isProfileable = true
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    isCoreLibraryDesugaringEnabled = true
  }
  androidResources {
    // Organic Maps reads these assets in place through an APK file descriptor.
    noCompress += listOf("mwm", "twm", "ttf", "packed_polygons.bin")
  }
  buildFeatures {
    compose = true
    buildConfig = true
    aidl = true
  }
  ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all {
        // Windows native SQLite finalizers can outlive a Robolectric sandbox.
        // Bound worker lifetimes while retaining every test and the native driver.
        if (System.getProperty("os.name").startsWith("Windows")) {
          it.forkEvery = 16
          it.maxParallelForks = 1
        }
      }
    }
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
}


// pluginManager.withPlugin("com.android.application") {
//   pluginManager.apply("androidx.baselineprofile")
// }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation("androidx.javascriptengine:javascriptengine:1.1.1")
  implementation("androidx.concurrent:concurrent-futures-ktx:1.2.0")
  coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
  // Pin the published Android package for the Organic Maps engine. Maps use a separate data licence.
  implementation("io.github.fred-apina:organicmaps-sdk:0.3.1") {
    // The SDK uses the same HTTP ABI as Halo's existing client. Keep one version for all providers.
    exclude(group = "com.squareup.okhttp3", module = "okhttp")
  }
  // Parse feed HTML locally; never use jsoup's network-fetch API.
  implementation("org.jsoup:jsoup:1.23.2")
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:image-labeling:17.0.9")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.exoplayer.rtsp)
    implementation("org.opencv:opencv:4.12.0")
  implementation("com.google.android.gms:play-services-wearable:20.0.1")
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")
  // implementation(project(":halo-xxx"))
  // implementation(project(":halo-xxx"))
  // implementation(project(":halo-xxx"))
  // implementation(project(":halo-xxx"))
  // implementation(project(":halo-xxx"))
  // implementation(project(":halo-xxx"))
  
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.fragment)
  implementation(libs.androidx.camera.camera2)
  implementation(libs.androidx.camera.core)
  implementation(libs.androidx.camera.lifecycle)
  implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material3)
  implementation(libs.coil.compose)
  implementation("io.coil-kt:coil-svg:2.7.0")
  implementation("androidx.compose.animation:animation")
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.exifinterface)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.documentfile)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.profileinstaller)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  testImplementation("androidx.room:room-testing:2.8.5")
  implementation(libs.androidx.appsearch)
  implementation(libs.androidx.appsearch.local.storage)
  implementation(libs.androidx.work.runtime.ktx)
  implementation("com.airbnb.android:lottie-compose:6.7.1")
  // implementation(libs.coil.compose)
  implementation(libs.converter.moshi)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.logging.interceptor)
  implementation(libs.play.services.auth)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  implementation(project(":host-ink"))
  implementation("org.apache.commons:commons-compress:1.28.0")
  testImplementation(libs.mockwebserver)
  // implementation(libs.play.services.location)
  implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  testImplementation(project(":providers:litert"))
  testImplementation(project(":providers:ollama"))
  testImplementation(libs.roborazzi)
  testImplementation(libs.roborazzi.compose)
  testImplementation(libs.roborazzi.junit.rule)
  // Hermetic instrumentation layer: runs on an emulator with no hardware, network or credentials.
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  androidTestImplementation(libs.mockwebserver)
  androidTestImplementation(libs.okhttp.tls)
  androidTestImplementation(libs.androidx.uiautomator)
  androidTestImplementation(libs.litertlm.android)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  // "baselineProfile"(project(":baselineprofile"))
  "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.androidx.appsearch.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
  // LeakCanary requests notification permission on first launch. Keep onboarding permission-free by default.
  if (providers.gradleProperty("haloLeakCanary").orNull == "true") {
    debugImplementation("com.squareup.leakcanary:leakcanary-android:2.14")
  }
}
dependencies {
    implementation(project(":engines:ai"))
    implementation(project(":host-android"))
    implementation(project(":sdk:driver-sdk"))
    implementation(project(":sdk:host-sdk"))
    implementation(project(":sdk:provider-sdk"))
    implementation(project(":sdk:runtime-sdk"))
    implementation(project(":libraries:common"))
    implementation(project(":libraries:halo-cognition-language"))
}
dependencies {
    implementation(project(":runtime:events"))
    implementation(project(":runtime:commands"))
    implementation(project(":runtime:queries"))
    implementation(project(":runtime:scheduler"))
    implementation(project(":runtime:registry"))
    implementation(project(":runtime:kernel"))
    implementation(project(":runtime:speech"))
    implementation(project(":runtime:observer"))
    implementation(project(":engines:execution"))
    implementation(project(":libraries:testing"))
    implementation(project(":libraries:logging"))
}
dependencies {
    implementation(project(":runtime:services"))
    implementation(project(":engines:memory"))
    implementation(project(":engines:diagnostics"))
    implementation(project(":engines:reasoning"))
    implementation(project(":engines:interpretation"))
    implementation(project(":engines:speech"))
    implementation(project(":host-android"))
    implementation(project(":runtime:intents"))
    implementation(project(":runtime:plugins"))
    implementation(project(":runtime:speech"))
}
dependencies {
    implementation(project(":engines:perception"))
    implementation(project(":engines:reasoning"))
    implementation(project(":engines:interpretation"))
    implementation(project(":engines:planning"))
    implementation(project(":engines:execution"))
    implementation(project(":engines:agents"))
}
dependencies {
    implementation(project(":runtime:cognition"))
    implementation(project(":providers:litert"))
    implementation(project(":providers:ollama"))
    implementation(project(":providers:sherpa-stt"))
    implementation(project(":providers:android-tts"))
    implementation(project(":providers:elevenlabs-tts"))
    implementation(project(":providers:android-assistant"))
    implementation(project(":providers:openrouter"))
    implementation(project(":providers:openai"))
    implementation(project(":providers:anthropic"))
    implementation(project(":providers:gemini"))
    implementation(project(":providers:remote-groq"))
    implementation(project(":providers:remote-cerebras"))
    implementation(project(":providers:remote-opencode-zen"))
    implementation(project(":providers:remote-xai"))
    implementation(project(":providers:remote-opencode-companion"))
    implementation(project(":providers:remote-custom-openai-compatible"))
    implementation(project(":providers:remote-gemini-oauth"))
    implementation(project(":drivers:heycyan"))
    implementation(project(":drivers:simulator"))
}

tasks.register<Copy>("copyApkToReleases") {
    dependsOn("assembleDebug")
    from(layout.buildDirectory.dir("outputs/apk/debug"))
    into(rootProject.layout.projectDirectory.dir("releases"))
    include("app-debug.apk")
    rename("app-debug.apk", "halo-beta-phone.apk")
}

afterEvaluate {
    tasks.named("assembleDebug") {
        finalizedBy("copyApkToReleases")
    }
}

// Android 16+ discovery is optional; ordinary Halo skills remain independent.
dependencies {
  implementation("androidx.appfunctions:appfunctions:1.0.0-alpha12")
  ksp("androidx.appfunctions:appfunctions-compiler:1.0.0-alpha12")
}
