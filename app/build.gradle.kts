plugins {
    id("com.android.application")
}

android {
    namespace = "com.yangqi.nothreefinger"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.yangqi.nothreefinger"
        minSdk = 29
        targetSdk = 34
        versionCode = 10200
        versionName = "1.2"
        // Release builds take the version from the tag in CI.
        System.getenv("N3F_VERSION_NAME")?.let { versionName = it }
        System.getenv("N3F_VERSION_CODE")?.toIntOrNull()?.let { versionCode = it }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // A stable key so a CI build can replace a locally built APK.
        // Without the keystore (plain local builds) the debug key is used.
        create("stable") {
            val store = System.getenv("N3F_KEYSTORE")
            if (store != null) {
                storeFile = file(store)
                storePassword = System.getenv("N3F_STORE_PASSWORD")
                keyAlias = System.getenv("N3F_KEY_ALIAS")
                keyPassword = System.getenv("N3F_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (System.getenv("N3F_KEYSTORE") != null) {
                signingConfigs.getByName("stable")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    lint {
        // Fails the build on errors; warnings stay visible in the report.
        abortOnError = true
        checkReleaseBuilds = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    compileOnly("io.github.libxposed:api:101.0.1")
    implementation("io.github.libxposed:service:101.0.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("io.github.libxposed:interface:101.0.0")
}
