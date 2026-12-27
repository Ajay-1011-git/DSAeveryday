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
        versionCode = 16
        versionName = "2.0"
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
            // Strips unused code and resources: most of the size was Kotlin library code the app never calls.
            isMinifyEnabled = true
            isShrinkResources = true
            vcsInfo.include = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Signed with this computer's debug key. Updates only install over a copy signed with the same key, so keep it.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // Only the Play Store reads this. Without it and the commit id, the same code always gives the same file.
    dependenciesInfo { includeInApk = false }

    packaging { resources.excludes += listOf("kotlin/**", "META-INF/**", "DebugProbesKt.bin", "kotlin-tooling-metadata.json") }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

// Keeps the one copy people download in step with the code.
tasks.matching { it.name == "assembleRelease" }.configureEach {
    doLast {
        layout.buildDirectory.file("outputs/apk/release/app-release.apk").get().asFile
            .copyTo(rootProject.file("DSA-Everyday.apk"), overwrite = true)
    }
}

dependencies { testImplementation("junit:junit:4.13.2") }
