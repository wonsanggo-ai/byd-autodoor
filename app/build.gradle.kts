plugins {
    id("com.android.application")
}

android {
    namespace = "com.wonsa.bydautodoor"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.wonsa.bydautodoor"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "1.3.1"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
