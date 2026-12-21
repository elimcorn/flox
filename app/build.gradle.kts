plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.flox.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.flox.tv"
        minSdk = 24
        targetSdk = 35
        versionCode = 517
        versionName = "0.5.17"
        multiDexEnabled = true
    }

    // MITNC-1.0 v0.5.16: tv flavor = armeabi-v7a 32-bit; phone flavor = arm64-v8a.
    flavorDimensions += "form"
    productFlavors {
        create("tv") {
            dimension = "form"
            ndk { abiFilters += "armeabi-v7a" }
        }
        create("phone") {
            dimension = "form"
            applicationIdSuffix = ".phone"
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        }
    }

    signingConfigs {
        create("release") {
            val ksPath = System.getenv("FLOX_KEYSTORE_PATH")
            if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("FLOX_KEYSTORE_PASSWORD") ?: ""
                keyAlias = System.getenv("FLOX_KEY_ALIAS") ?: "flox_release"
                keyPassword = System.getenv("FLOX_KEY_PASSWORD") ?: ""
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val ksPath = System.getenv("FLOX_KEYSTORE_PATH")
            signingConfig = if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    applicationVariants.all {
        val variant = this
        val vName = versionName
        outputs.all {
            val output = this as com.android.build.gradle.internal.api.BaseVariantOutputImpl
            val abiFilter = output.getFilter(com.android.build.OutputFile.ABI) ?: "universal"
            output.outputFileName = "Flox-${vName}-${variant.flavorName}-${abiFilter}.apk"
        }
    }
}

dependencies {
    implementation(project(":core:auth"))
    implementation(project(":core:data"))
    implementation(project(":core:player"))
    implementation(project(":core:ui"))
    implementation(project(":feature:auth"))
    implementation(project(":feature:home"))
    implementation(project(":feature:library"))
    implementation(project(":feature:media"))
    implementation(project(":feature:playback"))
    implementation(project(":feature:settings"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coil.compose)
    implementation(libs.androidx.tvprovider)
}
