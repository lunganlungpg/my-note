import java.time.Duration
import org.gradle.api.tasks.testing.logging.TestExceptionFormat

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
}

android {
  namespace = "com.example"
  compileSdk = 36

  defaultConfig {
    // New in version 8. Every older release was signed with a different, lost key, so none can be updated in place;
    // under its own name version 8 installs beside them and their notes stay readable.
    applicationId = "io.github.lunganlungpg.livemaths"
    minSdk = 24
    targetSdk = 36
    // major * 10000 + minor * 100 + patch, so 8.0.1 is 80001
    versionCode = 80000
    versionName = "8.0.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    // Lets the app talk to a local stand-in for the AI services. Only ever true in the qa build.
    buildConfigField("boolean", "ALLOW_TEST_SERVER", "false")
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
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // The same source gives the same APK, whichever commit it was built from
      vcsInfo.include = false
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
    // The release build, shrunk in the same way, but installable beside it and able to use a test server
    create("qa") {
      initWith(getByName("release"))
      applicationIdSuffix = ".qa"
      versionNameSuffix = "-qa"
      signingConfig = signingConfigs.getByName("debugConfig")
      buildConfigField("boolean", "ALLOW_TEST_SERVER", "true")
      matchingFallbacks += "release"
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
        it.maxHeapSize = "3g"
        // A hanging test must fail, not block the build for an hour
        it.timeout.set(Duration.ofMinutes(15))
        // Google's mirror of Maven Central, which limits how often build servers may download from it directly
        it.systemProperty("robolectric.dependency.repo.id", "google-maven-central-mirror")
        it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
        // Shadows and rounded corners in the pictures that WholeAppTest takes
        it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
        it.testLogging {
          events("passed", "failed", "skipped")
          exceptionFormat = TestExceptionFormat.FULL
        }
      }
    }
  }
  lint {
    textReport = true
    textOutput = file("build/reports/lint.txt")
    // Versions are pinned on purpose and raised by hand
    disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
  packaging { resources { excludes += setOf("META-INF/*.kotlin_module", "DebugProbesKt.bin", "kotlin-tooling-metadata.json") } }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.moshi)
  implementation(libs.okhttp)
  ksp(libs.androidx.room.compiler)
  ksp(libs.moshi.kotlin.codegen)

  testImplementation(platform(libs.androidx.compose.bom))
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.androidx.room.testing)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.okhttp.mockwebserver)
  testImplementation(libs.robolectric)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
}
