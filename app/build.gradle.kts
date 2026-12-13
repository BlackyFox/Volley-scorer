import java.util.Properties

plugins {
    // Kotlin est integre a AGP 9 : pas de plugin kotlin-android ici.
    id("com.android.application")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingProp(propKey: String, envKey: String): String? =
    localProps.getProperty(propKey)?.takeIf { it.isNotBlank() }
        ?: System.getenv(envKey)?.takeIf { it.isNotBlank() }

/*
 * versionCode : la Play Console refuse tout envoi dont le code a deja servi, et
 * un numero fige a la main finit toujours par etre oublie. On le derive donc du
 * moment du build : le nombre de minutes ecoulees depuis le 1er janvier 2020 UTC.
 *
 *   - il augmente tout seul, strictement, a chaque minute ;
 *   - il vaut environ 3 660 000 fin 2026, pour un plafond Google de 2 100 000 000,
 *     soit de quoi tenir pres de quatre mille ans ;
 *   - deux builds lances dans la meme minute partagent le meme code : relancer
 *     une minute plus tard suffit, et cela ne concerne pas un envoi au Store.
 *
 * Pour un build reproductible — rejouer exactement un envoi, ou un pipeline CI
 * qui fixe lui-meme le numero — renseigner volley.versionCode dans
 * local.properties, ou la variable d'environnement VOLLEY_VERSION_CODE.
 *
 * versionName reste manuel : c'est le numero que lisent les humains.
 */
val pinnedVersionCode: Int? =
    (localProps.getProperty("volley.versionCode") ?: System.getenv("VOLLEY_VERSION_CODE"))
        ?.trim()?.takeIf { it.isNotEmpty() }?.toIntOrNull()

val autoVersionCode: Int = pinnedVersionCode ?: run {
    // 1577836800000 = 2020-01-01T00:00:00Z en millisecondes.
    // On evite java.time : dans un script Gradle Kotlin, `java` designe
    // l'extension du plugin Java sur Project, donc `java.time.X` ne compile pas.
    val epochMs = 1_577_836_800_000L
    ((System.currentTimeMillis() - epochMs) / 60_000L).toInt()
}

android {
    namespace = "fr.volley.scorer"
    compileSdk = 36

    defaultConfig {
        applicationId = "fr.volley.scorer"
        minSdk = 24
        targetSdk = 36
        versionCode = autoVersionCode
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
    buildFeatures {
        buildConfig = true
    }

    packaging {
        resources.excludes += setOf("META-INF/*.version", "kotlin/**")
    }
}

// Remplace l'ancien android { kotlinOptions { ... } }, qui venait du plugin
// Kotlin et n'existe plus sous le Kotlin integre d'AGP 9.
kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
}
