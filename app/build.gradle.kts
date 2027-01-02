plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val miuixVersion = "0.9.5-rc08"

android {
    namespace = "com.dsh.gamedock"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.dsh.gamedock.miuix"
        minSdk = 26
        targetSdk = 35
        versionCode = 432
        versionName = "0.48.0-miuix"
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile("src/main/AndroidManifest.xml")
            java.setSrcDirs(listOf("../src", "src/main/kotlin"))
            res.setSrcDirs(listOf("../res", "src/main/res"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    signingConfigs {
        create("gamedock") {
            val ks = rootProject.file("gamedock.keystore")
            if (ks.exists()) {
                storeFile = ks
                storePassword = System.getenv("GD_KS_PASS") ?: "gamedock-local"
                keyAlias = "gamedock"
                keyPassword = System.getenv("GD_KS_PASS") ?: "gamedock-local"
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            val ks = rootProject.file("gamedock.keystore")
            signingConfig = signingConfigs.getByName(if (ks.exists()) "gamedock" else "debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        debug {
            val ks = rootProject.file("gamedock.keystore")
            if (ks.exists()) {
                signingConfig = signingConfigs.getByName("gamedock")
            }
        }
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/*.kotlin_module",
            )
        }
    }
}

dependencies {
    implementation("top.yukonga.miuix.kmp:miuix-ui-android:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-glass-android:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-blur-android:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-preference-android:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-icons-symbol-android:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-material-android:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-squircle-android:$miuixVersion")

    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
