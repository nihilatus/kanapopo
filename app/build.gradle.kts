plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val baseVersionCode = 100
val baseVersionName = "0.1.0"
val ciRunNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
val resolvedVersionCode = System.getenv("MOMOJI_BTKB_VERSION_CODE")?.toIntOrNull()
    ?: if (ciRunNumber != null && ciRunNumber > 0) (baseVersionCode + ciRunNumber) else baseVersionCode
val resolvedVersionName = System.getenv("MOMOJI_BTKB_VERSION_NAME")?.takeIf { it.isNotBlank() }
    ?: if (ciRunNumber != null && ciRunNumber > 0) "$baseVersionName-r$ciRunNumber" else baseVersionName

android {
    namespace = "com.momoji.btkeyboard"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.momoji.btkeyboard"
        minSdk = 28
        targetSdk = 35
        versionCode = resolvedVersionCode
        versionName = resolvedVersionName
    }

    signingConfigs {
        val customStorePath = System.getenv("MOMOJI_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
        val customStoreFile = customStorePath?.let { file(it) }
        if (customStoreFile != null && customStoreFile.exists()) {
            create("momojiRelease") {
                storeFile = customStoreFile
                storePassword = System.getenv("MOMOJI_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() } ?: ""
                keyAlias = System.getenv("MOMOJI_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: ""
                keyPassword = System.getenv("MOMOJI_KEY_PASSWORD")?.takeIf { it.isNotBlank() } ?: ""
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.findByName("momojiRelease") ?: signingConfigs.getByName("debug")
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("momojiRelease") ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    testImplementation("junit:junit:4.13.2")
}
