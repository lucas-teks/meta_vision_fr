import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.jetbrains.kotlin.android)
  alias(libs.plugins.compose.compiler)
}

// The published APK is signed with the project's private key, which exists only in the
// repository's Actions secrets. Without it (a fork, a local build) Android's own throwaway debug
// key signs the build; such a build cannot be installed over the published one.
val signingKeystore: String? = System.getenv("SIGNING_KEYSTORE_FILE")

// Android refuses a lower versionCode. Ten slots per CI run leave room for variants of one build,
// so they can be installed over each other in a known order.
val runNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "0").toInt()
val variantIndex = (System.getenv("VARIANT_INDEX") ?: "0").toInt()
require(variantIndex in 0..9) { "VARIANT_INDEX must be between 0 and 9" }

// Every mwdat module must share one version. Override with -PmwdatVersion=…
val mwdatVersion: String = providers.gradleProperty("mwdatVersion").orNull ?: libs.versions.mwdat.get()

android {
  namespace = "com.keonyrus.tupovision"
  compileSdk = 36

  defaultConfig {
    // Differs from Tupo Vision, which stays installed as the fallback. Never change it again once
    // the app is in use: Android would treat the result as another app and lose its settings.
    applicationId = "fr.mvfr.assistant"
    minSdk = 31
    targetSdk = 36
    versionCode = maxOf(1, runNumber * 10 + variantIndex)
    versionName = "1.0.$runNumber"
    buildConfigField("String", "MWDAT_VERSION", "\"$mwdatVersion\"")
    buildConfigField("String", "VARIANT", "\"${System.getenv("VARIANT_NAME") ?: "LOCALE"}\"")
    buildConfigField("String", "COMMIT", "\"${(System.getenv("GITHUB_SHA") ?: "local").take(7)}\"")
    // Meta AI returns here after linking. Sharing it with another app could misroute the answer.
    manifestPlaceholders["callbackScheme"] = "mvfr"

    // Meta Wearables Device Access Toolkit. With Developer Mode switched on in the Meta AI app the
    // SDK skips attestation, so both values stay "0". A published build needs the real values from
    // the Wearables Developer Center.
    val metaId = providers.gradleProperty("mwdatApplicationId").orNull
    val metaToken = providers.gradleProperty("mwdatClientToken").orNull
    require(metaId.isNullOrBlank() == metaToken.isNullOrBlank()) { "Supply both Meta client properties" }
    manifestPlaceholders["mwdat_application_id"] = metaId?.takeIf { it.isNotBlank() } ?: "0"
    manifestPlaceholders["mwdat_client_token"] = metaToken?.takeIf { it.isNotBlank() } ?: "0"
  }

  signingConfigs {
    if (signingKeystore != null) {
      create("project") {
        storeFile = file(signingKeystore)
        storeType = "pkcs12"
        storePassword = System.getenv("SIGNING_KEYSTORE_PASSWORD")
        keyAlias = System.getenv("SIGNING_KEY_ALIAS") ?: "tupovision"
        keyPassword = System.getenv("SIGNING_KEYSTORE_PASSWORD")
      }
    }
  }

  buildTypes {
    // The debug build is the simulation app, installed next to the real one.
    debug {
      applicationIdSuffix = ".sim"
      manifestPlaceholders["callbackScheme"] = "mvfrsim"
      if (signingKeystore != null) signingConfig = signingConfigs.getByName("project")
    }
    release {
      isMinifyEnabled = false
      signingConfig =
          signingConfigs.getByName(if (signingKeystore != null) "project" else "debug")
    }
  }

  buildFeatures { buildConfig = true }

  sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/wakeAssets"))

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

dependencies {
  implementation(libs.androidx.activity.compose)
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.material3)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.browser)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.okhttp)
  implementation("com.meta.wearable:mwdat-core:$mwdatVersion")
  implementation("com.meta.wearable:mwdat-camera:$mwdatVersion")
  implementation("com.meta.wearable:mwdat-inputs:$mwdatVersion")
  // Simulation only. CI checks that the release APK does not contain it.
  debugImplementation("com.meta.wearable:mwdat-mockdevice:$mwdatVersion")
  implementation("net.java.dev.jna:jna:5.18.1@aar")
  implementation("com.alphacephei:vosk-android:0.3.75@aar")
  testImplementation("junit:junit:4.13.2")
  testImplementation("org.json:json:20240303")
}
