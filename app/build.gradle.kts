import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val tmdbApiKey: String = (findProperty("tmdbApiKey") as String?)?.takeIf { it.isNotBlank() }
    ?: localProps.getProperty("TMDB_API_KEY")?.takeIf { it.isNotBlank() }
    ?: ""

android {
    namespace = "dev.azagra.tvlauncher"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "dev.azagra.tvlauncher"
        minSdk = 34
        targetSdk = 34
        versionCode = (findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 1010501
        versionName = (findProperty("appVersionName") as String?)?.takeIf { it.isNotBlank() } ?: "1.1.5"
        buildConfigField("String", "TMDB_API_KEY", "\"${tmdbApiKey.replace("\"", "\\\"")}\"")
        buildConfigField("String", "LIB_KOTLIN_VERSION", "\"${libs.versions.kotlin.get()}\"")
        buildConfigField("String", "LIB_COROUTINES_VERSION", "\"${libs.versions.coroutines.get()}\"")
        buildConfigField("String", "LIB_COMPOSE_BOM_VERSION", "\"${libs.versions.composeBom.get()}\"")
        buildConfigField("String", "LIB_MATERIAL3_VERSION", "\"${libs.versions.material3.get()}\"")
        buildConfigField("String", "LIB_TV_MATERIAL_VERSION", "\"${libs.versions.tvMaterial.get()}\"")
        buildConfigField("String", "LIB_COIL_VERSION", "\"${libs.versions.coil3.get()}\"")
        buildConfigField("String", "LIB_CORE_KTX_VERSION", "\"${libs.versions.coreKtx.get()}\"")
        buildConfigField("String", "LIB_ACTIVITY_COMPOSE_VERSION", "\"${libs.versions.activityCompose.get()}\"")
        buildConfigField("String", "LIB_LIFECYCLE_VERSION", "\"${libs.versions.lifecycle.get()}\"")
        buildConfigField("String", "LIB_DATASTORE_VERSION", "\"${libs.versions.datastore.get()}\"")
        buildConfigField("String", "LIB_TVPROVIDER_VERSION", "\"${libs.versions.tvProvider.get()}\"")
        buildConfigField("String", "LIB_PALETTE_VERSION", "\"${libs.versions.palette.get()}\"")
        buildConfigField("String", "LIB_PROFILEINSTALLER_VERSION", "\"${libs.versions.profileinstaller.get()}\"")
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    androidResources {
        localeFilters += listOf("en", "es", "es-rES", "fr", "de", "pt", "it", "zh", "ja")
    }

    signingConfigs {
        // Sideload: si no hay keystore.properties se firma con la clave debug.
        create("sideload") {
            val props = Properties()
            val f = rootProject.file("keystore.properties")
            if (f.exists()) {
                f.inputStream().use { props.load(it) }
                val path = props.getProperty("storeFile").orEmpty()
                storeFile = File(path).takeIf { it.isAbsolute } ?: rootProject.file(path)
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            } else {
                initWith(getByName("debug"))
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("sideload")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        abortOnError = false
        // Launcher exclusivo de Android TV 14 ARM (sin x86_64/ChromeOS; targetSdk=34 intencional).
        disable += setOf("ChromeOsAbiSupport", "OldTargetApi")
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

base {
    archivesName = "AndroidTvLauncher"
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// CI: -PrequireReleaseSigning=true aborta si falta keystore.properties (evita publicar con clave debug).
val requireReleaseSigning = (findProperty("requireReleaseSigning") as String?)?.equals("true", ignoreCase = true) == true
gradle.taskGraph.whenReady {
    val wantsRelease = allTasks.any { it.project == project && it.name.startsWith("assemble") && it.name.endsWith("Release") }
    if (requireReleaseSigning && wantsRelease && !rootProject.file("keystore.properties").exists()) {
        throw GradleException("Release signing required (-PrequireReleaseSigning=true) but keystore.properties is missing.")
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.tvprovider)
    implementation(libs.androidx.palette.ktx)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
