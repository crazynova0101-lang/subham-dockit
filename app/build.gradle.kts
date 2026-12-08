import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val runNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "0").toInt()

/** Build setting from the environment (GitHub secrets / variables) or gradle.properties, else [default]. */
fun setting(name: String, default: String = ""): String =
    System.getenv(name)?.takeIf { it.isNotBlank() }
        ?: (project.findProperty(name) as String?)?.takeIf { it.isNotBlank() }
        ?: default

// Google's official AdMob *test* ids: no real money. Set ADMOB_* variables in GitHub to earn.
val admobAppId = setting("ADMOB_APP_ID", "ca-app-pub-3940256099942544~3347511713")
val admobBanner = setting("ADMOB_BANNER_ID", "ca-app-pub-3940256099942544/9214589741")
val admobInterstitial = setting("ADMOB_INTERSTITIAL_ID", "ca-app-pub-3940256099942544/1033173712")

// Private upload key, decoded by CI from the KEYSTORE_BASE64 secret. Falls back to the public debug key.
val releaseStore = file(setting("KEYSTORE_FILE", "release.keystore"))
val hasReleaseKey = releaseStore.exists() && setting("KEYSTORE_PASSWORD").isNotEmpty()

android {
    namespace = "com.dockit.app"
    compileSdk = 36

    defaultConfig {
        applicationId = setting("APP_ID", "com.dockit.app")
        minSdk = 26
        targetSdk = 36
        // Play needs a higher versionCode for every upload: one per CI run.
        versionCode = 2000 + runNumber
        versionName = "2.1.$runNumber"
        manifestPlaceholders["admobAppId"] = admobAppId
        buildConfigField("String", "ADMOB_BANNER_ID", "\"$admobBanner\"")
        buildConfigField("String", "ADMOB_INTERSTITIAL_ID", "\"$admobInterstitial\"")
        buildConfigField("String", "PRO_PRODUCT_ID", "\"dockit_pro\"")
        buildConfigField("String", "PRIVACY_URL", "\"https://github.com/crazynova0101-lang/subham-dockit/blob/main/PRIVACY.md\"")
    }

    // A fixed, publicly known key so every CI build installs as an update over the previous one.
    // NOT for Play Store publishing – create your own private key for that.
    signingConfigs {
        create("shared") {
            storeFile = file("dockit-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (hasReleaseKey) create("upload") {
            storeFile = releaseStore
            storePassword = setting("KEYSTORE_PASSWORD")
            keyAlias = setting("KEY_ALIAS", "upload")
            keyPassword = setting("KEY_PASSWORD", setting("KEYSTORE_PASSWORD"))
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("shared")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (hasReleaseKey) "upload" else "shared")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        resources.excludes += setOf(
            "META-INF/AL2.0", "META-INF/LGPL2.1", "META-INF/*.kotlin_module",
            "META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/DEPENDENCIES",
        )
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":convert"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.security.crypto)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.mlkit.document.scanner)
    implementation(libs.mlkit.code.scanner)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.mlkit.text.recognition.devanagari)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.pdfbox.android)
    implementation(libs.play.services.ads)
    implementation(libs.ump)
    implementation(libs.billing)

    testImplementation(libs.junit)
}
