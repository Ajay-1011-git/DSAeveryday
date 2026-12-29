import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Which Firebase project friends use. See the README for making your own .env.
val env = rootProject.file(".env").takeIf { it.exists() }?.readLines().orEmpty()
    .filter { "=" in it && !it.startsWith("#") }.associate { it.substringBefore("=").trim() to it.substringAfter("=").trim() }

// Shown on the page that offers this version to people who have an older one. One or two short sentences.
val whatsNew = "Everyone now has one partner, shown by name. Days off started in an old version need your partner's yes to continue, today included."

android {
    namespace = "com.dsaeveryday.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.dsaeveryday.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 20
        versionName = "2.4"
        buildConfigField("String", "LEETCODE_URL", "\"https://leetcode.com/graphql\"")
        // Where the app looks for new versions: GitHub's file server, then its API for networks that can't reach that.
        buildConfigField("String", "UPDATE_URL", "\"https://raw.githubusercontent.com/Ajay-1011-git/DSAeveryday/main/\"")
        buildConfigField("String", "UPDATE_URL_2", "\"https://api.github.com/repos/Ajay-1011-git/DSAeveryday/contents/\"")
        // Both end up inside the app, which is normal: firebase/database.rules.json is what protects the data.
        buildConfigField("String", "FIREBASE_KEY", "\"${env["FIREBASE_KEY"] ?: ""}\"")
        buildConfigField("String", "FIREBASE_DB", "\"${env["FIREBASE_DB"] ?: ""}\"")
        buildConfigField("String", "FIREBASE_ACCOUNTS", "\"https://identitytoolkit.googleapis.com/v1\"")
        buildConfigField("String", "FIREBASE_TOKENS", "\"https://securetoken.googleapis.com/v1\"")
    }

    buildFeatures { buildConfig = true }

    buildTypes {
        debug {
            // Lets tests point the app at a fake LeetCode: ./gradlew assembleDebug -PleetcodeUrl=http://10.0.2.2:8099/
            // And at a folder with a newer version: -PupdateUrl=http://10.0.2.2:8097/
            (project.findProperty("updateUrl") as String?)?.let {
                buildConfigField("String", "UPDATE_URL", "\"$it\"")
            }
            // And at a fake Firebase: -PfirebaseUrl=http://10.0.2.2:8098
            (project.findProperty("firebaseUrl") as String?)?.let {
                for (f in listOf("DB", "ACCOUNTS", "TOKENS")) buildConfigField("String", "FIREBASE_$f", "\"$it\"")
            }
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

// Keeps the one copy people download in step with the code, and tells installed apps about it.
tasks.matching { it.name == "assembleRelease" }.configureEach {
    doLast {
        layout.buildDirectory.file("outputs/apk/release/app-release.apk").get().asFile
            .copyTo(rootProject.file("DSA-Everyday.apk"), overwrite = true)
        val sha = MessageDigest.getInstance("SHA-256").digest(rootProject.file("DSA-Everyday.apk").readBytes()).joinToString("") { "%02x".format(it) }
        rootProject.file("latest.txt").writeText("${android.defaultConfig.versionCode}\n${android.defaultConfig.versionName}\n$sha\n$whatsNew\n")
    }
}

dependencies { testImplementation("junit:junit:4.13.2") }
