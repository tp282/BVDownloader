plugins {
    id("com.android.application")
}

android {
    namespace = "com.zz.bili"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.zz.bili"
        minSdk = 26
        targetSdk = 34
        versionCode = 6
        versionName = "1.0.5"
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file("keystore/bvdownloader.jks")
            storePassword = "bvdownloader"
            keyAlias = "bvdownloader"
            keyPassword = "bvdownloader"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            // 把 META-INF/xposed/* 里的模块声明打进 APK 根目录
            merges += "META-INF/xposed/*"
        }
    }
}

dependencies {
    // LSPosed Modern Xposed API（运行时由框架提供，不打包进 APK）
    compileOnly("io.github.libxposed:api:102.0.0")
}