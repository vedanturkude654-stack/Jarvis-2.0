import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.jarvis.assistant"
  compileSdk { version = release(37) { minorApiLevel = 0 } }

  // Auto-increment versionCode on every CI build while keeping a monotonically increasing baseline.
  val ciRunNumber = (project.findProperty("jarvisVersionCode") as? String)?.toIntOrNull()
    ?: System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()?.let { 3 + it }
  val resolvedVersionCode = ciRunNumber ?: 3
  val resolvedVersionName = (project.findProperty("jarvisVersionName") as? String)
    ?: System.getenv("GITHUB_RUN_NUMBER")?.let { "2.1.$it" }
    ?: "2.1.0"

  defaultConfig {
    // Kept strictly identical across all builds so Android installs updates in place.
    applicationId = "com.jarvis.assistant"
    minSdk = 31
    targetSdk = 37
    versionCode = resolvedVersionCode
    versionName = resolvedVersionName

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    // Ship native libs only for real Android 12+ phones (drops x86/x86_64 emulator bloat).
    ndk {
      abiFilters += listOf("arm64-v8a", "armeabi-v7a")
    }
  }

  val persistentKeystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/jarvis-release.jks"
  val persistentKeystoreFile = file(persistentKeystorePath)
  val persistentStorePassword = System.getenv("STORE_PASSWORD")
  val persistentKeyAlias = System.getenv("KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "jarvis"
  val persistentKeyPassword = System.getenv("KEY_PASSWORD") ?: persistentStorePassword
  val hasPersistentKeystore = persistentKeystoreFile.exists() &&
    !persistentStorePassword.isNullOrBlank() &&
    !persistentKeyPassword.isNullOrBlank()

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = if (hasPersistentKeystore) {
        persistentKeystorePath
      } else {
        System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      }
      storeFile = file(keystorePath)
      storePassword = persistentStorePassword
      keyAlias = persistentKeyAlias
      keyPassword = persistentKeyPassword
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Reuse the persistent release keystore whenever available so debug & release share the exact same signature.
      signingConfig = if (hasPersistentKeystore) {
        signingConfigs.getByName("release")
      } else {
        signingConfigs.getByName("debugConfig")
      }
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  androidResources {
    noCompress += listOf("mdl", "fst", "int", "stats", "dubm", "ie", "mat", "conf")
  }
  packaging {
    jniLibs {
      // Faster cold start & lower RAM via direct mmap on Android 12+.
      useLegacyPackaging = false
    }
    resources {
      excludes += listOf(
        "/META-INF/{AL2.0,LGPL2.1}",
        "/META-INF/LICENSE*",
        "/META-INF/NOTICE*",
        "/META-INF/*.version",
        "/DebugProbesKt.bin"
      )
    }
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.foundation)
  implementation(libs.androidx.compose.material3)
  implementation(libs.kyant.backdrop)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.security.crypto)
  implementation(libs.okhttp)
  implementation(libs.gson)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.vosk.android) { artifact { type = "aar" } }
  implementation(libs.jna) { artifact { type = "aar" } }
  implementation(libs.mlkit.text.recognition)
  implementation(libs.mlkit.text.recognition.devanagari)

  // Unused template dependencies commented out to keep APK minimal:
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.androidx.compose.material.icons.core)
  // implementation(libs.androidx.compose.material.icons.extended)
  // implementation(libs.androidx.compose.ui.graphics)
  // implementation(libs.androidx.compose.ui.tooling.preview)
  // implementation(libs.androidx.lifecycle.viewmodel.compose)
  // implementation(libs.androidx.room.ktx)
  // implementation(libs.androidx.room.runtime)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  // implementation(libs.kotlinx.coroutines.core)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  // implementation(libs.retrofit)
  // "ksp"(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)

  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
}
