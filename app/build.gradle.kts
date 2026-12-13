import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingProp(propKey: String, envKey: String): String? =
    localProps.getProperty(propKey)?.takeIf { it.isNotBlank() }
        ?: System.getenv(envKey)?.takeIf { it.isNotBlank() }

android {
    namespace = "fr.volley.scorer"
    compileSdk = 36

    defaultConfig {
        applicationId = "fr.volley.scorer"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    val ksFile = signingProp("volley.keystore.file", "VOLLEY_KEYSTORE_FILE")
    val ksPass = signingProp("volley.keystore.password", "VOLLEY_KEYSTORE_PASSWORD")
    val ksAlias = signingProp("volley.key.alias", "VOLLEY_KEY_ALIAS")
    val ksKeyPass = signingProp("volley.key.password", "VOLLEY_KEY_PASSWORD")
    val hasReleaseKey = ksFile != null && ksPass != null && ksAlias != null && ksKeyPass != null

    if (hasReleaseKey) {
        signingConfigs {
            create("release") {
                storeFile = rootProject.file(ksFile!!)
                storePassword = ksPass
                keyAlias = ksAlias
                keyPassword = ksKeyPass
            }
        }
    }

    buildTypes {
        release {
            // R8 reduit la taille de l'APK (AndroidX) ; proguard-rules.pro protege Bridge.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseKey) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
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
        buildConfig = true
    }

    packaging {
        resources.excludes += setOf("META-INF/*.version", "kotlin/**")
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
}
