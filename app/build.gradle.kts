import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.ksp)
}

val localProps = Properties().apply {
  val localFile = rootProject.file("local.properties")
  if (localFile.exists()) {
    localFile.inputStream().use { load(it) }
  }
}

fun localProp(key: String, default: String = ""): String =
  localProps.getProperty(key, default)
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

val rawGoogleClientId = localProps.getProperty("GOOGLE_OAUTH_CLIENT_ID", "").trim()
val googleOAuthRedirectScheme = if (rawGoogleClientId.endsWith(".apps.googleusercontent.com")) {
  "com.googleusercontent.apps." + rawGoogleClientId.removeSuffix(".apps.googleusercontent.com")
} else {
  "com.googleusercontent.apps.cloudpulse-placeholder"
}

// Optional local release keystore (never committed). See local.properties.example.
val releaseStoreFile: String = localProps.getProperty("RELEASE_STORE_FILE", "").trim()
val hasReleaseKeystore: Boolean = releaseStoreFile.isNotEmpty() &&
  rootProject.file(releaseStoreFile).exists() &&
  localProps.getProperty("RELEASE_KEY_ALIAS", "").isNotBlank()

android {
  namespace = "com.cloudpulse.music"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.cloudpulse.music"
    minSdk = 26
    targetSdk = 36
    versionCode = 53
    versionName = "2.6.1"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    manifestPlaceholders["googleOAuthRedirectScheme"] = googleOAuthRedirectScheme

    buildConfigField("String", "SUPABASE_URL", "\"${localProp("SUPABASE_URL")}\"")
    buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"${localProp("SUPABASE_PUBLISHABLE_KEY")}\"")
    buildConfigField("String", "GOOGLE_OAUTH_CLIENT_ID", "\"${localProp("GOOGLE_OAUTH_CLIENT_ID")}\"")
    buildConfigField("String", "ONEDRIVE_OAUTH_CLIENT_ID", "\"${localProp("ONEDRIVE_OAUTH_CLIENT_ID")}\"")
    buildConfigField("String", "DROPBOX_APP_KEY", "\"${localProp("DROPBOX_APP_KEY")}\"")
    buildConfigField("String", "APP_AUTHOR", "\"${localProp("APP_AUTHOR", "Mr Cuong & CloudPulse Team")}\"")
    buildConfigField("String", "APP_GITHUB_URL", "\"${localProp("APP_GITHUB_URL")}\"")
    buildConfigField("String", "GITHUB_RELEASES_REPO", "\"${localProp("GITHUB_RELEASES_REPO")}\"")
    buildConfigField("String", "DONATE_URL", "\"${localProp("DONATE_URL")}\"")
    buildConfigField("String", "DONATE_MOMO_URL", "\"${localProp("DONATE_MOMO_URL")}\"")
    buildConfigField("String", "DONATE_BANK_INFO", "\"${localProp("DONATE_BANK_INFO")}\"")
    buildConfigField("String", "DONATE_QR_IMAGE_URL", "\"${localProp("DONATE_QR_IMAGE_URL")}\"")
  }

  signingConfigs {
    if (hasReleaseKeystore) {
      create("release") {
        storeFile = rootProject.file(releaseStoreFile)
        storePassword = localProps.getProperty("RELEASE_STORE_PASSWORD", "")
        keyAlias = localProps.getProperty("RELEASE_KEY_ALIAS", "")
        keyPassword = localProps.getProperty("RELEASE_KEY_PASSWORD", "")
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      // Keep only ARM ABIs for real Android phones & TVs (drops x86/x86_64 FFmpeg libs to cut APK size ~50%),
      // while Debug builds retain all ABIs so PC x86_64 emulators continue to work.
      ndk {
        abiFilters += listOf("arm64-v8a", "armeabi-v7a")
      }
      // Signed with the local release keystore when configured in local.properties;
      // otherwise falls back to the debug key so the APK still installs over existing builds.
      signingConfig = if (hasReleaseKeystore) {
        signingConfigs.getByName("release")
      } else {
        signingConfigs.getByName("debug")
      }
      proguardFiles(
        getDefaultProguardFile("proguard-android-optimize.txt"),
        "proguard-rules.pro"
      )
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    isCoreLibraryDesugaringEnabled = true
  }

  buildFeatures {
    compose = true
    aidl = false
    buildConfig = true
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(17)
}

ksp {
  arg("room.generateKotlin", "true")
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android & Coroutines
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.browser)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.serialization.json)

  // Architecture Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.work.runtime.ktx)

  // Jetpack Compose & Material 3
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)
  debugImplementation(libs.androidx.compose.ui.tooling)

  // AndroidX Media3 (ExoPlayer + MediaSession + OkHttp DataSource)
  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.session)
  implementation(libs.androidx.media3.datasource.okhttp)
  implementation(libs.androidx.media3.ui)
  implementation(libs.androidx.media3.common)
  implementation(libs.nextlib.media3ext)

  // Room Database (KSP)
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.room.ktx)
  ksp(libs.androidx.room.compiler)

  // Networking & Images
  implementation(libs.okhttp)
  implementation(libs.okhttp.logging)
  implementation(libs.coil.compose)
  implementation(libs.play.services.auth)
  implementation(libs.newpipe.extractor)
  coreLibraryDesugaring(libs.desugar.jdk.libs.nio)

  // Supabase Auth & Postgrest
  implementation(platform(libs.supabase.bom))
  implementation(libs.supabase.auth)
  implementation(libs.supabase.postgrest)
  implementation(libs.ktor.client.okhttp)
  implementation(libs.zxing.core)

  // Unit Tests
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)

  // Instrumented Tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)
}
