plugins { id("com.android.application") }

android {
    namespace = "com.hogar.telefacil"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.hogar.telefacil"
        minSdk = 26
        targetSdk = 30
        versionCode = 8
        versionName = "1.4"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { checkReleaseBuilds = false; abortOnError = false }
}
