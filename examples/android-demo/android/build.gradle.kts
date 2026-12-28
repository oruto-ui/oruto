plugins {
    id("com.android.application")
}

android {
    namespace = "org.glavo.oruto.example.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "org.glavo.oruto.example.android"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(project(":oruto-android-runtime"))
}
