plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.videotoolkit"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.videotoolkit"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging { jniLibs { useLegacyPackaging = true } }
}

dependencies {
    // مكتبة ffmpeg للأندرويد (نسخة مجتمعية لأن المشروع الأصلي arthenica توقف وحُذفت ملفاته).
    // إن فشل تنزيلها جرّب سطراً بديلاً من README.
    implementation("com.moizhassan.ffmpeg:ffmpeg-kit-16kb:6.1.1")
}
