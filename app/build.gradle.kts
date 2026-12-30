import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
val keyFile = rootProject.file(".private/firma.properties")
android {
    namespace = "app.bruma.browser"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.bruma.browser"
        minSdk = 26
        targetSdk = 36
        versionCode = 9
        versionName = "1.5.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
    }
    signingConfigs {
        if (keyFile.isFile) {
            create("localRelease") {
                val values = Properties().apply { keyFile.inputStream().use { load(it) } }
                storeFile = rootProject.file(".private/bruma.jks")
                keyAlias = "bruma"
                storePassword = values.getProperty("password")
                keyPassword = storePassword
            }
        }
    }
    buildTypes {
        release {
            if (keyFile.isFile) signingConfig = signingConfigs.getByName("localRelease")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug { applicationIdSuffix = ".debug" }
        // Same optimization as release. A separate package keeps the installed
        // browser and its private signing identity out of the test workflow.
        create("prueba") {
            initWith(getByName("release"))
            applicationIdSuffix = ".prueba"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { buildConfig = true }
    lint { abortOnError = true }
    testOptions { animationsDisabled = true }
    // Text sources are fixtures only. The installed browser carries precompiled rule sets.
    sourceSets.getByName("androidTest").assets.srcDir(rootProject.file("filters"))
}

dependencies {
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.webkit:webkit:1.18.0")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core-ktx:1.6.1")
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
