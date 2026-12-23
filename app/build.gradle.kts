plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.personalai.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.personalai.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 13
        versionName = "0.12.1"

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        ksp {
            arg("room.schemaLocation", "$projectDir/schemas")
        }
    }

    signingConfigs {
        getByName("debug") {
            // Committed so every build (CI or local) signs debug APKs with the same
            // certificate. Without this, AGP auto-generates a fresh debug keystore on
            // any machine where ~/.android/debug.keystore doesn't already exist (e.g.
            // every fresh GitHub Actions runner) — different certs across builds make
            // Android refuse to install one over the other ("App not installed").
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        jvmToolchain(17)
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        // android.util.Log does nothing in unit tests instead of throwing.
        unitTests.isReturnDefaultValues = true
        // Lets Robolectric open the app's real screens.
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        // llama.cpp picks the CPU build for this phone's processor by looking through the library
        // folder, which stays empty unless Android unpacks the libraries.
        jniLibs.useLegacyPackaging = true
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Robolectric normally downloads its Android images while the tests run, without retrying, so one
// refused request fails them all. Gradle fetches them like any other dependency instead. They are
// versions of the same library, so each needs its own configuration to not replace the other.
val robolectricAndroid14: Configuration by configurations.creating { isTransitive = false }
val robolectricAndroid15: Configuration by configurations.creating { isTransitive = false }
val robolectricAndroidDir = layout.buildDirectory.dir("robolectric-android")
val copyRobolectricAndroid by tasks.registering(Sync::class) {
    from(robolectricAndroid14, robolectricAndroid15)
    into(robolectricAndroidDir)
}

tasks.withType<Test>().configureEach {
    dependsOn(copyRobolectricAndroid)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricAndroidDir.get().asFile.path)
}

dependencies {
    robolectricAndroid14(libs.robolectric.android14)
    robolectricAndroid15(libs.robolectric.android15)

    implementation(project(":llama"))
    implementation(project(":whisper"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
