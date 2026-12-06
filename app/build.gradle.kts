import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.bufferedReader(Charsets.UTF_8).use { load(it) }
    }
}

fun resolveSigningValue(propertyKey: String, envKey: String): String? {
    val fromProps = keystoreProperties.getProperty(propertyKey)?.trim()
    if (!fromProps.isNullOrEmpty()) return fromProps
    val fromEnv = System.getenv(envKey)?.trim()
    return if (!fromEnv.isNullOrEmpty()) fromEnv else null
}

fun resolveStoreFile(path: String?): File? {
    if (path.isNullOrEmpty()) return null
    val raw = File(path)
    return if (raw.isAbsolute) raw else rootProject.file(path)
}

val releaseStoreFile = resolveStoreFile(resolveSigningValue("storeFile", "AKONVERT_STORE_FILE"))
val releaseStorePassword = resolveSigningValue("storePassword", "AKONVERT_STORE_PASSWORD")
val releaseKeyAlias = resolveSigningValue("keyAlias", "AKONVERT_KEY_ALIAS")
val releaseKeyPassword = resolveSigningValue("keyPassword", "AKONVERT_KEY_PASSWORD")

val releaseSigningIssues = buildList {
    if (releaseStoreFile == null) {
        add("Missing storeFile (set in keystore.properties or AKONVERT_STORE_FILE).")
    } else if (!releaseStoreFile.exists()) {
        add("Configured keystore file does not exist at: ${releaseStoreFile.path}")
    }
    if (releaseStorePassword.isNullOrEmpty()) {
        add("Missing storePassword (set in keystore.properties or AKONVERT_STORE_PASSWORD).")
    }
    if (releaseKeyAlias.isNullOrEmpty()) {
        add("Missing keyAlias (set in keystore.properties or AKONVERT_KEY_ALIAS).")
    }
    if (releaseKeyPassword.isNullOrEmpty()) {
        add("Missing keyPassword (set in keystore.properties or AKONVERT_KEY_PASSWORD).")
    }
}
val hasReleaseSigning = releaseSigningIssues.isEmpty()

val verifyReleaseSigning by tasks.registering {
    group = "verification"
    description = "Fails release builds clearly if release signing credentials or keystore are missing."
    doLast {
        if (!hasReleaseSigning) {
            throw GradleException(
                "Release signing is not properly configured:\n - " +
                    releaseSigningIssues.joinToString("\n - ")
            )
        }
    }
}

tasks.matching {
    it.name in setOf("assembleRelease", "packageRelease", "bundleRelease", "validateSigningRelease")
}.configureEach {
    dependsOn(verifyReleaseSigning)
}

android {
    namespace = "com.ak.akonvert"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ak.akonvert"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "1.0.3"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    applicationVariants.all {
        if (buildType.name == "release") {
            val verName = versionName
            outputs.all {
                val outputImpl = this as? com.android.build.gradle.internal.api.BaseVariantOutputImpl
                outputImpl?.outputFileName = "AKONVERT-v$verName.apk"
            }
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
