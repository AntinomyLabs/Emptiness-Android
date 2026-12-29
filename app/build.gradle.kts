plugins {
    id("com.android.application")
}

// What build.sh puts there: Debian, proot and Emptiness itself.
val parts = rootDir.resolve("parts")

android {
    namespace = "com.antinomylabs.emptiness"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.antinomylabs.emptiness"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0+" + parts.resolve("agent-commit").readText().trim() // which Emptiness is in it
        ndk { abiFilters += "arm64-v8a" }
    }

    sourceSets["main"].apply {
        assets.directories += parts.resolve("assets").path
        jniLibs.directories += parts.resolve("lib").path
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Enough to install it by hand. For others, sign.sh signs it with a key that is kept.
            signingConfig = signingConfigs["debug"]
        }
    }

    // Programs can only be run when they are files, and not while they are inside the package.
    packaging.jniLibs.useLegacyPackaging = true
    packaging.jniLibs.keepDebugSymbols += "**/*.so"
    androidResources.noCompress += listOf("tgz", "ttf") // a font that is compressed has to be unpacked at every start
}

dependencies {
    implementation("androidx.drawerlayout:drawerlayout:1.2.0")
    implementation("com.termux.termux-app:terminal-view:0.118.0")
}
