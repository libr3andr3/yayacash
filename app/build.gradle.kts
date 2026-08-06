import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// Release signing credentials live outside the repo (keystore.properties is
// gitignored). When absent — CI, a fresh clone, a contributor — the release
// build simply stays unsigned instead of failing.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}
val hasSigningConfig = keystoreProps.getProperty("storeFile")?.let { file(it).exists() } == true

android {
    namespace = "com.yayacash.engine"
    compileSdk = 36

    defaultConfig {
        // Android 6.0. The lowest level where both the notification-listener
        // settings screen (API 22) and the doze whitelist (API 23) exist, so
        // the whole setup flow works. API 21/22 is ~0.3% of live devices and
        // cannot complete setup without hidden-component intents.
        minSdk = 23
        targetSdk = 36
        versionCode = 12
        versionName = "1.5.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Two products out of one codebase.
    //
    //   cash  — Yaya.Cash. Payments only: wallet notifications in, machine
    //           unlock out. Keeps the original applicationId so handsets already
    //           in the field upgrade in place. Deliberately asks for no camera,
    //           microphone, location or VPN rights — a merchant installing a
    //           payment terminal should not be handing over the phone.
    //   agent — Yaya. The full agent: everything above plus notification reply
    //           and the mesh VPN. Separate applicationId, so both can sit on one
    //           phone without fighting.
    flavorDimensions += "product"
    productFlavors {
        create("cash") {
            dimension = "product"
            applicationId = "com.yayacash.engine"
            buildConfigField("int", "SERVER_PORT", "8080")
        }
        create("agent") {
            dimension = "product"
            applicationId = "tech.yaya.agent"
            // Distinct port: the two are meant to run on the same handset.
            buildConfigField("int", "SERVER_PORT", "8081")
        }
    }

    signingConfigs {
        if (hasSigningConfig) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
                // v1 too, so the APK installs on API 23 handsets.
                // v3 carries the rotation proof if the key ever has to change.
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    // SERVER_PORT is set per flavor, not here — a build type would override it.
    buildTypes {
        release {
            if (hasSigningConfig) signingConfig = signingConfigs.getByName("release")
            // Minification is OFF, deliberately.
            //
            // Ktor resolves the application module reflectively by name
            // (EmbeddedServer.modulesNames -> launchModuleByName ->
            // executeModuleFunction). R8 desugars lambdas into synthetic static
            // methods ($r8$lambda$...) on the same class, the reflective lookup
            // then matches more than one, and Ktor dies on start with
            // "IllegalArgumentException: Array has more than one element",
            // taking the foreground service and the whole app with it.
            //
            // Reproduced on an API 23 emulator and on a Pixel running Android
            // 17. -dontobfuscate does NOT fix it: the synthetic statics are
            // created by lambda desugaring, not by renaming, so no -keep rule
            // reaches them. The APK is ~25 MB instead of ~3 MB; for a box that
            // has to run unattended in a vending machine that is the right
            // trade. Revisit only with a release build verified on a device.
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // Ktor and kotlinx use java.time / java.util.function, which only exist
        // natively from API 26. Desugaring backports them to older devices.
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

// Room + Hilt both run in KSP; Room's generated impls must be visible to
// Hilt in the same round. Generating Java (not Kotlin) resolves the ordering.
ksp {
    arg("room.generateKotlin", "false")
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)

    // Compose
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.activity.compose)
    implementation(libs.navigation.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.process)
    debugImplementation(libs.compose.ui.tooling)

    // Room
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.work)
    ksp(libs.hilt.work.compiler)

    // Ktor Embedded Server
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.cors)
    implementation(libs.ktor.serialization.kotlinx.json)

    // Kotlinx Serialization
    implementation(libs.kotlinx.serialization.json)

    // OkHttp (webhook delivery)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)

    // WorkManager
    implementation(libs.work.runtime.ktx)

    // DataStore
    implementation(libs.datastore.preferences)

    // Coroutines
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.android)

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.mockk)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.ktor.server.test.host)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
