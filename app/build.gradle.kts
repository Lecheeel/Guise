import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.gradle.api.tasks.Exec

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.parcelize)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
}

val localSigningProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun signingValue(environment: String, property: String): String? =
    providers.environmentVariable(environment).orNull ?: localSigningProperties.getProperty(property)

val releaseAbis = providers.gradleProperty("releaseAbis").orNull
    ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()
require(releaseAbis == null || (releaseAbis.isNotEmpty() && releaseAbis.all {
    it in setOf("x86", "arm64-v8a", "armeabi-v7a")
})) { "releaseAbis must contain only x86, arm64-v8a, or armeabi-v7a" }
val releaseCertificate = rootProject.file(".github/release-signing-certificate.sha256").readText().trim()
require(releaseCertificate.matches(Regex("[0-9a-f]{64}"))) { "Invalid release certificate fingerprint" }
val cameraNdkVersion = "30.0.16248370"

android {
    namespace = "io.github.lecheeel.guise"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = namespace
        minSdk = 26
        targetSdk = 37
        val version = Properties().apply { file("version.properties").inputStream().use { load(it) } }
        versionCode = version.getProperty("version.code").toInt()
        versionName = version.getProperty("version.name")
        buildConfigField("String", "RELEASE_CERTIFICATE_SHA256", "\"$releaseCertificate\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }
    signingConfigs {
        create("release") {
            // minSdk 26 supports APK Signature Scheme v2 and newer.
            enableV1Signing = false
            enableV2Signing = true
            enableV3Signing = true
            signingValue("SIGNING_KEYSTORE_PATH", "sign.store.file")?.let { storeFile = rootProject.file(it) }
            storePassword = signingValue("SIGNING_STORE_PASSWORD", "sign.store.password")
            keyAlias = signingValue("SIGNING_KEY_ALIAS", "sign.key.alias")
            keyPassword = signingValue("SIGNING_KEY_PASSWORD", "sign.key.password")
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val releaseSigning = signingConfigs.getByName("release").takeIf {
                it.storeFile != null && it.storePassword != null && it.keyAlias != null && it.keyPassword != null
            }
            if (providers.gradleProperty("requireReleaseSigning").orNull == "true") {
                require(releaseSigning != null && releaseSigning.storeFile!!.isFile) {
                    "Release publishing requires a complete release signing configuration"
                }
            }
            releaseSigning?.let { signingConfig = it }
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
    androidResources {
        localeFilters += listOf("en", "zh-rCN", "ja")
    }
    splits {
        abi {
            isEnable = releaseAbis != null
            isUniversalApk = false
            reset()
            releaseAbis?.let { include(*it.toTypedArray()) }
        }
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

abstract class BuildSystemCameraAssets : Exec() {
    @get:OutputDirectory
    abstract val assets: DirectoryProperty
}

val cameraSdk = androidComponents.sdkComponents.sdkDirectory
val cameraBuild = layout.buildDirectory.dir("intermediates/guise-system-camera")
val cameraSources = rootProject.layout.projectDirectory.dir("root-camera/probe")
val buildSystemCameraAssets = tasks.register<BuildSystemCameraAssets>("buildSystemCameraAssets") {
    assets.set(cameraBuild.map { it.dir("app-assets") })
    inputs.files(fileTree(cameraSources) {
        include("*.c", "*.cpp", "*.h", "build_k50.py", "run-session.sh", "run-k50.sh")
    })
    inputs.property("ndkVersion", cameraNdkVersion)
    val python = if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3"
    argumentProviders.add(org.gradle.process.CommandLineArgumentProvider {
        listOf(cameraSources.file("build_k50.py").asFile.path, "--sdk", cameraSdk.get().asFile.path,
            "--ndk", cameraNdkVersion, "--out", cameraBuild.get().asFile.path)
    })
    executable = python
}
androidComponents.onVariants { variant ->
    if (releaseAbis == null || "arm64-v8a" in releaseAbis) {
        variant.sources.assets?.addGeneratedSourceDirectory(buildSystemCameraAssets, BuildSystemCameraAssets::assets)
    }
}

dependencies {
    implementation(project(":hook"))
    // R8 also needs the framework API on the app's library classpath.
    compileOnly(libs.xposed.api)
    implementation(libs.xposed.service)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.material.kolor)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
    // compose
    implementation(libs.androidx.material.icons.extended)
    // lifecycle
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    // koin
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.androidx.compose)

    implementation(libs.kotlin.serialization.json)
    implementation(libs.kotlin.coroutines.android)
    implementation(libs.betterandroid.extension.system)
    implementation(libs.libsu.core)
    implementation(libs.zxing.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
}
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}
