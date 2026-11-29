plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.jpsums.zenix"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.jpsums.zenix"
        minSdk = 26
        targetSdk = 34
        val run = (System.getenv("GITHUB_RUN_NUMBER") ?: "0").toInt()
        // test-branch builds keep the installed version's number, so they install over it (no data wipe), the updater
        // ignores them, and the next real release still installs over them
        val testCode = System.getenv("ZENIX_TEST_CODE")?.toIntOrNull()
        versionCode = testCode ?: (run + 100)
        versionName = if (testCode != null) "2.98-test.${System.getenv("ZENIX_TEST_RUN") ?: "0"}" else "2.${run + 17}"   // the 2.90 line starts at build 73
    }

    signingConfigs {
        getByName("debug") {
            // Fixed key from the repo so every new build installs over the old one
            storeFile = file("zenix-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("com.google.mediapipe:tasks-genai:0.10.24")
    implementation("androidx.core:core:1.13.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    implementation("com.alphacephei:vosk-android:0.3.47@aar")
}
