plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "app.antigemlite"
    compileSdk = 34
    defaultConfig { applicationId = "app.antigemlite"; minSdk = 24; targetSdk = 34; versionCode = 1; versionName = "0.1" }
    buildTypes { release {
        isMinifyEnabled = true; isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "rules.pro")
        signingConfig = signingConfigs.getByName("debug")
    } }
    splits { abi { isEnable = true; reset(); include("arm64-v8a", "armeabi-v7a"); isUniversalApk = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
