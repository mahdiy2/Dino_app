import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlinx.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.compose.compiler)
}


kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

val localProperties = Properties().apply {
    val localPropertiesFile = rootProject.file("local.properties")
    if (localPropertiesFile.exists()) {
        localPropertiesFile.inputStream().use { load(it) }
    }
}

val BASE_URL: String =
    (project.findProperty("APP_BASE_URL") as? String)
        ?: System.getenv("APP_BASE_URL")
        ?: localProperties.getProperty("APP_BASE_URL")
        ?: "https://app.dinosocial.ir/"

val AUTH_PASSWORD_REQUIRE_SYMBOL: Boolean =
    (project.findProperty("AUTH_PASSWORD_REQUIRE_SYMBOL") as? String)
        ?.toBooleanStrictOrNull()
        ?: (localProperties.getProperty("AUTH_PASSWORD_REQUIRE_SYMBOL")?.toBooleanStrictOrNull())
        ?: false


android {
    namespace = "com.dino.message"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.sec.message"
        listOf("google_app_id", "google_api_key", "project_id", "gcm_defaultSenderId").forEach { key ->
            (providers.gradleProperty(key).orNull ?: localProperties.getProperty(key))?.let { resValue("string", key, it) }
        }
        minSdk = 31
        targetSdk = 36
        versionCode = 51
        versionName = "0.9.9beta"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "BASE_URL", "\"$BASE_URL\"")
            buildConfigField("boolean", "AUTH_PASSWORD_REQUIRE_SYMBOL", AUTH_PASSWORD_REQUIRE_SYMBOL.toString())
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            buildConfigField("String", "BASE_URL", "\"$BASE_URL\"")
            buildConfigField("boolean", "AUTH_PASSWORD_REQUIRE_SYMBOL", AUTH_PASSWORD_REQUIRE_SYMBOL.toString())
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
    buildFeatures {
        resValues = true
        compose = true
        buildConfig = true
    }
    sourceSets.getByName("androidTest").assets.srcDir(project(":composeApp").file("schemas"))
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

}

dependencies {
    implementation(platform("com.google.firebase:firebase-bom:34.7.0"))
    implementation("com.google.firebase:firebase-messaging")

    implementation(project(":composeApp"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(compose.runtime)
    implementation(compose.foundation)
    implementation(compose.material)
    implementation(compose.components.resources)
    implementation(compose.components.uiToolingPreview)
    implementation(libs.androidx.material3)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
    implementation(libs.koin.compose)

    implementation(libs.androidx.navigation.compose)

    implementation(libs.kotlinx.serialization.json)

    //Ktor
    implementation (libs.ktor.client.core)
    implementation (libs.ktor.client.okhttp)

    implementation(libs.socket.io.client)


    implementation (libs.androidx.datastore.preferences)

    // Core ExoPlayer
    implementation(libs.androidx.media3.exoplayer)

    // UI for ExoPlayer
    implementation(libs.androidx.media3.ui)

    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.effect)

    // Coil
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.video)

    // androidx.security for EncryptedSharedPreferences
    implementation(libs.androidx.security.crypto)
    implementation("com.google.crypto.tink:tink-android:1.8.0")

    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)

    coreLibraryDesugaring(libs.desugar.jdk.libs)

}
