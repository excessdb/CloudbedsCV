import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import java.util.zip.ZipFile

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.beddesk.krmxvp"
    minSdk = 24
    targetSdk = 36
    versionCode = 2
    versionName = "2.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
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
      isMinifyEnabled = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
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
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all {
        it.systemProperty(
          "robolectric.dependency.repo.url",
          "https://maven-central.storage-download.googleapis.com/maven2"
        )
      }
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
// Cloudbeds credentials must NEVER be compiled into the client APK.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
  ignoreList.add("CLOUDBEDS_API_KEY")
  ignoreList.add("CLOUDBEDS_CLIENT_ID")
  ignoreList.add("CLOUDBEDS_CLIENT_SECRET")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  // implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // implementation(libs.androidx.navigation.compose)
  // implementation(libs.androidx.room.ktx)
  // implementation(libs.androidx.room.runtime)
  // implementation(libs.coil.compose)
  implementation(libs.converter.moshi)
  implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Firebase Auth and Google Sign-In via Credential Manager for staff authentication
  implementation(libs.firebase.auth)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.googleid)
  implementation(libs.firebase.appcheck.recaptcha)
  implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.logging.interceptor)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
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
  // "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
}

tasks.register("verifyNoCloudbedsSecrets") {
  group = "verification"
  description = "Verifies that Cloudbeds credentials are never compiled into BuildConfig.java or built APKs."
  dependsOn("generateDebugBuildConfig")
  val buildConfigDirProvider = layout.buildDirectory.dir("generated/source/buildConfig")
  val apkDirProvider = layout.buildDirectory.dir("outputs/apk")
  val canaryProvider = providers.environmentVariable("CLOUDBEDS_SECRET_CANARY")
  doLast {
    fun containsBytes(haystack: ByteArray, needle: ByteArray): Boolean {
      if (needle.isEmpty() || haystack.size < needle.size) return false
      outer@ for (i in 0..(haystack.size - needle.size)) {
        for (j in needle.indices) {
          if (haystack[i + j] != needle[j]) continue@outer
        }
        return true
      }
      return false
    }

    val forbiddenKeys = listOf(
      "CLOUDBEDS_API_KEY",
      "CLOUDBEDS_CLIENT_ID",
      "CLOUDBEDS_CLIENT_SECRET"
    )
    val canary = canaryProvider.orNull?.takeIf { it.isNotBlank() }

    val buildConfigDir = buildConfigDirProvider.get().asFile
    val buildConfigFiles = buildConfigDir.walkTopDown().filter { it.isFile && it.name == "BuildConfig.java" }.toList()
    if (buildConfigFiles.isEmpty()) {
      throw GradleException("No generated BuildConfig.java found under $buildConfigDir")
    }

    for (file in buildConfigFiles) {
      val text = file.readText()
      for (key in forbiddenKeys) {
        if (text.contains(key)) {
          throw GradleException("Forbidden Cloudbeds credential field '$key' found in ${file.absolutePath}")
        }
      }
      if (canary != null && text.contains(canary)) {
        throw GradleException("Canary secret leaked into ${file.absolutePath}")
      }
    }

    if (canary != null) {
      val apkDir = apkDirProvider.get().asFile
      if (apkDir.exists()) {
        val canaryBytes = canary.toByteArray(Charsets.UTF_8)
        apkDir.walkTopDown().filter { it.isFile && it.extension == "apk" }.forEach { apk ->
          ZipFile(apk).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
              val entry = entries.nextElement()
              if (entry.isDirectory) continue
              val bytes = zip.getInputStream(entry).readBytes()
              if (containsBytes(bytes, canaryBytes)) {
                throw GradleException("Canary secret leaked into APK ${apk.name} entry ${entry.name}")
              }
            }
          }
        }
      }
    }
    logger.lifecycle("Verified: no Cloudbeds secrets present in BuildConfig or APK.")
  }
}
