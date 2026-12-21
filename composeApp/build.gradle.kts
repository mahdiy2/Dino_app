import java.util.Properties
import org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsEnvSpec
import org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnRootEnvSpec

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlinx.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

@OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
kotlin {
    android {
        namespace = "com.dino.message.composeapp"
        compileSdk {
            version = release(37) { minorApiLevel = 1 }
        }
        minSdk = 31
        androidResources.enable = true
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        withHostTest {}
    }
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "SecMessageKit"
            isStatic = true
        }
    }

    jvm("desktop")

    wasmJs {
        browser {
            commonWebpackConfig {
                outputFileName = "composeApp.js"
            }
        }
        binaries.executable()
    }

    sourceSets {
        val commonMain by getting
        val nonWebMain by creating {
            dependsOn(commonMain)
            dependencies {
                api(libs.room.runtime)
            }
        }

        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.animation)
            implementation(compose.ui)
            implementation(compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.unstyled)
            implementation(libs.haze.core)
            implementation(libs.haze.blur)
            implementation(libs.haze.glass)
            implementation(libs.androidx.navigation.compose)
            implementation(compose.components.resources)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.cryptography.core)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.client.serialization)
            implementation(libs.ktor.serialization.kotlinx.json)
        }

        getByName("androidHostTest").apply {
            kotlin.srcDir("src/androidUnitTest/kotlin")
            dependsOn(getByName("commonTest"))
            dependencies { implementation(kotlin("test")) }
        }

        getByName("androidMain").apply {
            dependsOn(nonWebMain)
            kotlin.srcDir("src/jvmShared/kotlin")
            dependencies {
                implementation(libs.androidx.activity.compose)
                // Supply the icon runtime used by Glasmio without importing its Compose BOM.
                implementation(libs.androidx.material.icons.extended)
                implementation(libs.glasmio.glass.get().toString()) {
                    // Dino uses MaterialExpressiveTheme. Glasmio's stable Material 3 and BOM
                    // otherwise replace the expressive API on the app runtime classpath.
                    exclude(group = "androidx.compose.material3")
                    exclude(group = "androidx.compose", module = "compose-bom")
                    exclude(group = "androidx.compose.material", module = "material-icons-extended")
                }
                implementation(libs.cryptography.provider.jdk)
            }
        }

        val iosMain by creating {
            dependsOn(nonWebMain)
            dependencies {
                implementation(libs.androidx.sqlite.bundled)
                implementation(libs.cryptography.provider.openssl3.prebuilt)
            }
        }

        getByName("iosArm64Main").apply {
            dependsOn(iosMain)
            dependencies {
                implementation(libs.ktor.client.darwin)
            }
        }

        getByName("iosSimulatorArm64Main").apply {
            dependsOn(iosMain)
            dependencies {
                implementation(libs.ktor.client.darwin)
            }
        }

        val iosTest by creating {
            dependsOn(getByName("commonTest"))
        }
        listOf("iosArm64Test", "iosSimulatorArm64Test").forEach { targetTest ->
            getByName(targetTest).dependsOn(iosTest)
        }

        getByName("desktopMain").apply {
            dependsOn(nonWebMain)
            kotlin.srcDir("src/jvmShared/kotlin")
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.kotlinx.coroutines.swing)
                val arm64 = System.getProperty("os.arch") in setOf("aarch64", "arm64")
                val javafxPlatform = when {
                    System.getProperty("os.name").startsWith("Mac") -> if (arm64) "mac-aarch64" else "mac"
                    System.getProperty("os.name").startsWith("Windows") -> "win"
                    else -> if (arm64) "linux-aarch64" else "linux"
                }
                // The pinned release for other platforms does not publish Linux ARM64 jars.
                val javafxVersion = if (javafxPlatform == "linux-aarch64") "21.0.11" else "21.0.8"
                for (module in listOf("base", "graphics", "media", "swing")) {
                    implementation("org.openjfx:javafx-$module:$javafxVersion:$javafxPlatform")
                }
                implementation(libs.ktor.client.cio)
                implementation(libs.androidx.sqlite.bundled)
                implementation(libs.cryptography.provider.jdk)
            }
        }

        val desktopTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }

        getByName("wasmJsMain").dependencies {
            implementation(libs.ktor.client.js)
            implementation(libs.cryptography.provider.webcrypto)
        }

        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

compose.desktop {
    application {
        mainClass = "com.dino.message.preview.DesktopMainKt"
    }
}

// Use local tooling because Gradle settings disallow repositories added by setup tasks.
val webTools = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}

gradle.projectsEvaluated {
    listOf(project, rootProject).forEach { owner ->
        owner.extensions.findByType<WasmNodeJsEnvSpec>()?.apply {
            download.set(false)
            command.set(webTools.getProperty("web.node", "node"))
        }
        owner.extensions.findByType<WasmYarnRootEnvSpec>()?.apply {
            download.set(false)
            command.set(webTools.getProperty("web.yarn", "yarn"))
        }
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    add("kspAndroid", libs.room.compiler)
    add("kspDesktop", libs.room.compiler)
    add("kspIosArm64", libs.room.compiler)
    add("kspIosSimulatorArm64", libs.room.compiler)
}

compose.resources {
    packageOfResClass = "com.dino.message.composeapp.generated.resources"
}
