plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Signatur: CI übergibt den Keystore per Umgebungsvariablen (Forgejo-Secrets).
// Ohne Keystore wird lokal mit dem Debug-Schlüssel signiert, damit die APK installierbar ist.
// F-Droid signiert selbst: dort -Pnetmap.unsigned=true setzen.
val keystorePath: String? = System.getenv("NETMAP_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
val buildUnsigned = providers.gradleProperty("netmap.unsigned").isPresent || System.getenv("NETMAP_UNSIGNED") != null

android {
    namespace = "org.netmap"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "org.netmap"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 2
        versionName = "0.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("NETMAP_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("NETMAP_KEY_ALIAS")
                keyPassword = System.getenv("NETMAP_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = when {
                keystorePath != null -> signingConfigs.getByName("release")
                buildUnsigned -> null
                else -> signingConfigs.getByName("debug")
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

    buildFeatures { compose = true }

    // F-Droid: kein verschlüsselter Abhängigkeits-Block von Google in der APK.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }

    androidResources {
        localeFilters += listOf("en", "de")
    }
}

dependencies {
    implementation(project(":core:ui"))
    implementation(project(":capture"))
    implementation(project(":geo"))
    implementation(project(":feature:map"))
    implementation(project(":feature:logs"))
    implementation(project(":feature:legend"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.osmdroid)

    testImplementation(libs.junit)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
