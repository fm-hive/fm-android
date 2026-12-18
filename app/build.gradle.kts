import com.android.build.api.variant.impl.VariantOutputImpl
import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val appVersionCode = 8
val appVersionName = "0.4.4"

// Release signing can come from CI env vars or from an untracked local
// keystore.properties (used by Android Studio / local release builds).
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
fun releaseProperty(env: String, prop: String): String? =
    System.getenv(env)?.takeIf { it.isNotBlank() }
        ?: keystoreProperties.getProperty(prop)?.takeIf { it.isNotBlank() }

val releaseKeystore = releaseProperty("ANDROID_KEYSTORE_FILE", "storeFile")
val releaseKeystorePassword = releaseProperty("ANDROID_KEYSTORE_PASSWORD", "storePassword")
val releaseKeyAlias = releaseProperty("ANDROID_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = releaseProperty("ANDROID_KEY_PASSWORD", "keyPassword")
val releaseKeystoreFile = releaseKeystore?.let { path ->
    val file = File(path)
    if (file.isAbsolute) file else rootProject.file(path)
}
val hasReleaseSigning = !releaseKeystore.isNullOrBlank() &&
    !releaseKeystorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank() &&
    releaseKeystoreFile?.exists() == true

android {
    namespace = "lan.fmnode.android"
    compileSdk = 36

    defaultConfig {
        applicationId = "lan.fmnode.android"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystoreFile!!
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // CI produces an installable artifact even when release secrets are
            // not configured; production releases use the release keystore.
            signingConfig = signingConfigs.getByName(if (hasReleaseSigning) "release" else "debug")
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

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.outputs.forEach { output ->
            val version = output.versionName.orNull ?: appVersionName
            (output as? VariantOutputImpl)?.outputFileName?.set("FMClient-$version.apk")
        }
    }
}

// Builds the signed release APK and copies it to app/release/FMClient-<version>.apk
// (the same folder the Android Studio wizard used previously).
tasks.register<Copy>("exportReleaseApk") {
    group = "build"
    description = "Builds and exports app/release/FMClient-<versionName>.apk"
    dependsOn("assembleRelease")
    from(layout.buildDirectory.dir("outputs/apk/release")) {
        include("FMClient-${appVersionName}.apk", "output-metadata.json")
    }
    into(rootProject.layout.projectDirectory.dir("app/release"))
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.sqlcipher)
    implementation(libs.bouncycastle)
    implementation(libs.unifiedpush)
    implementation(libs.markdown)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode)
    implementation(libs.zxing.core)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
