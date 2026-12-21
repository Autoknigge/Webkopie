plugins { id("com.android.application") }

android {
    namespace = "de.autoknigge.webkopie"
    compileSdk = 36
    defaultConfig {
        applicationId = "de.autoknigge.webkopie"
        minSdk = 29
        targetSdk = 36
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = System.getenv("VERSION_NAME") ?: "1.0"
    }
    val ks = System.getenv("KEYSTORE_FILE")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (ks != null) create("fest") {
            storeFile = ks
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")?.ifEmpty { null } ?: "webkopie"
            keyPassword = System.getenv("KEYSTORE_PASSWORD")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (ks != null) "fest" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core:1.15.0")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0") // Text aus PDFs für die Suchbegriffe
    implementation("com.google.android.gms:play-services-ads:23.6.0") // AdMob inkl. Einwilligung (UMP)
}
