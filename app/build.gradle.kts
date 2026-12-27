plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.dsaeveryday.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.dsaeveryday.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.3"
        buildConfigField("String", "LEETCODE_URL", "\"https://leetcode.com/graphql\"")
    }

    buildFeatures { buildConfig = true }

    buildTypes {
        debug {
            // Lets tests point the app at a fake LeetCode: ./gradlew assembleDebug -PleetcodeUrl=http://10.0.2.2:8099/
            (project.findProperty("leetcodeUrl") as String?)?.let {
                buildConfigField("String", "LEETCODE_URL", "\"$it\"")
            }
        }
        release {
            // Personal app, installed directly on one phone, so the local debug key is enough.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies { testImplementation("junit:junit:4.13.2") }
