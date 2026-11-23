plugins {
  alias(libs.plugins.android.application)
}

android {
  namespace = "business.dangerous.app"
  compileSdk = 35

  defaultConfig {
    applicationId = "business.dangerous.app"
    minSdk = 26
    targetSdk = 35
    versionCode = 1
    versionName = "1.0.0"
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    aidl = false
    buildConfig = false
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

val syncWebAssets = tasks.register<Sync>("syncWebAssets") {
  from(rootProject.layout.projectDirectory.dir("..")) {
    include(
      "index.html",
      "docs.html",
      "studio.html",
      "tripsplitter.html",
      "app.js",
      "db-script.js",
      "styles.css",
      "sw.js",
      "llms.txt",
      "ai.md",
      "manifest.webmanifest",
      "icons/**"
    )
  }
  into(layout.projectDirectory.dir("src/main/assets/www"))
}

tasks.named("preBuild").configure {
  dependsOn(syncWebAssets)
}

dependencies {
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.appcompat)
  implementation(libs.androidx.activity.ktx)
  implementation(libs.androidx.webkit)
  implementation(libs.androidx.biometric)
}
