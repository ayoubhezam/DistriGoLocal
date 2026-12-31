
import java.util.Properties

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) load(file.inputStream())
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.distrigo.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.distrigo.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 5
        versionName = "1.0.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["MAPS_API_KEY"] = localProperties.getProperty("MAPS_API_KEY", "")
        // "Continuer avec Google": the Web client id of the Google Cloud project (not a secret). Empty hides the
        // button. docs/license_architecture.md §6.6.
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"" + localProperties.getProperty("GOOGLE_WEB_CLIENT_ID", "") + "\"")
        // Google Play Billing (docs/play_billing.md): off until the Play Console exists. Off, the Subscription
        // screen is as before and the billing library is never started. BILLING_FAKE (debug builds only, below)
        // shows the paywall with made-up prices, to look at it without a Console.
        buildConfigField("boolean", "BILLING_ENABLED", localProperties.getProperty("BILLING_ENABLED", "false").toBoolean().toString())
        buildConfigField("boolean", "BILLING_FAKE", "false")
    }

    // The release key, from local.properties (not in git): RELEASE_STORE_FILE (forward slashes),
    // RELEASE_STORE_PASSWORD, RELEASE_KEY_ALIAS, RELEASE_KEY_PASSWORD. Its certificate's SHA-256 is one of the
    // server's LICENSE_APP_SIGNING_DIGESTS: an APK signed with any other key is refused a license (docs/
    // license_architecture.md §5.1). Without these entries the release build stays unsigned.
    signingConfigs {
        localProperties.getProperty("RELEASE_STORE_FILE")?.let { path ->
            create("release") {
                storeFile = file(path)
                storePassword = localProperties.getProperty("RELEASE_STORE_PASSWORD")
                keyAlias = localProperties.getProperty("RELEASE_KEY_ALIAS")
                keyPassword = localProperties.getProperty("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        // Pseudo-locales (Settings › Languages, developer options): ar-XB mirrors the layout and reverses the
        // resource strings, so a string still written in the code stands out unmirrored.
        getByName("debug") {
            isPseudoLocalesEnabled = true
            buildConfigField("boolean", "BILLING_FAKE", localProperties.getProperty("BILLING_FAKE", "false").toBoolean().toString())
        }
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            // R8: unused code and resources removed, the rest optimized — not renamed (-dontobfuscate in
            // proguard-rules.pro). Measured in the UI fluidity audit, Step 1.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        // What a user would run, installable over the debug build: release code (not debuggable,
        // so ART compiles it and the libraries' baseline profiles apply) signed with the debug key,
        // which keeps the phone's data. Frame-rate measurements are taken on this build, never on
        // debug — see docs/audit/ui_fluidity_and_fps_audit.md, Step 0. BuildConfig.DEBUG is false
        // here, so StrictMode and the stress-data buttons are off.
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            isDebuggable = false
        }
        // The build the Baseline Profile is recorded on: benchmark without R8. A profile names classes
        // and methods as they are in the source; R8 rewrites it when it shrinks a minified build, so it
        // has to be recorded before R8 has inlined or merged anything. Only :baselineprofile uses it.
        create("nonMinifiedBenchmark") {
            initWith(getByName("benchmark"))
            matchingFallbacks += listOf("release")
            isMinifyEnabled = false
            isShrinkResources = false
        }
        // The release build as a profiler sees it: profileable (src/tracing/AndroidManifest.xml), and with
        // Compose's composition tracing, so a Perfetto trace names the composables in a slow frame. Only
        // :baselineprofile's ScreenOpeningBenchmark uses it. Frame rates are measured on benchmark, which
        // has neither: composition tracing slows composition while it records.
        create("tracing") {
            initWith(getByName("benchmark"))
            matchingFallbacks += listOf("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    // The app's languages, French the default (docs/i18n_rtl_plan.md): libraries' other translations are left out, so a
    // Material dialog never speaks a third language. en-XA and ar-XB are the debug build's pseudo-locales.
    androidResources {
        localeFilters += listOf("fr", "ar", "en-rXA", "ar-rXB")
    }
    // Arabic arrives screen by screen (Phases 4–5): until it is complete a missing translation warns, it does not fail.
    lint {
        warning += "MissingTranslation"
    }
    buildFeatures {
        compose = true
        // BuildConfig.DEBUG gates the debug-only stress-data generator in Paramètres.
        buildConfig = true
    }
    // MigrationTestHelper builds a database at any exported version from these JSON files, so the
    // migration tests read the same schemas the migrations were copied from.
    sourceSets {
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }
}

// The Business pilot's numbers (docs/branching.md §6), on business/s1 only: versionCode 10 000 + PILOT_BUILD, above
// every Solo build, so neither Android nor Play can put a Solo build over a pilot one; versionName the Solo version
// merged, then -b<n> (1.0.4-b1). defaultConfig's two lines above stay main's, so its version bumps merge cleanly.
// main has no pilot.properties: Solo's numbers are untouched there.
rootProject.file("pilot.properties").takeIf { it.exists() }?.let { file ->
    val pilotBuild = Properties().apply { file.inputStream().use { load(it) } }
        .getProperty("PILOT_BUILD")?.trim()?.toIntOrNull()
        ?: throw GradleException("pilot.properties: PILOT_BUILD must be a whole number")
    android.defaultConfig.versionCode = 10_000 + pilotBuild
    android.defaultConfig.versionName = "${android.defaultConfig.versionName}-b$pilotBuild"
}

// The pilot's test server (docs/p3_plan.md P3.1), on business/s1 only. PILOT_SERVER=staging in local.properties points
// a debug build at the staging Supabase project, whose address and publishable key `tools/staging.sh app-config`
// writes beside it (PILOT_STAGING_URL, PILOT_STAGING_KEY). Only the debug build type gets them: release, benchmark and
// tracing builds carry empty values, so Backend.APP is live there whatever local.properties says. They are also
// refused while it says staging, so no build meant for a phone is made thinking it talks to the test server.
android.defaultConfig.buildConfigField("String", "PILOT_STAGING_URL", "\"\"")
android.defaultConfig.buildConfigField("String", "PILOT_STAGING_KEY", "\"\"")
localProperties.getProperty("PILOT_SERVER")?.trim()?.takeIf { it.isNotEmpty() }?.let { server ->
    if (server != "staging") throw GradleException("local.properties: PILOT_SERVER can only be staging, or be left out for live")
    val url = localProperties.getProperty("PILOT_STAGING_URL")?.trim().orEmpty()
    val key = localProperties.getProperty("PILOT_STAGING_KEY")?.trim().orEmpty()
    if (!Regex("https://[a-z]{20}\\.supabase\\.co").matches(url) || !Regex("[A-Za-z0-9_.-]+").matches(key)) {
        throw GradleException("local.properties: PILOT_SERVER=staging needs PILOT_STAGING_URL and PILOT_STAGING_KEY: run tools/staging.sh app-config")
    }
    val live = Regex("https://[a-z]{20}\\.supabase\\.co")
        .find(file("src/main/java/com/distrigo/app/data/auth/AuthSession.kt").readText())?.value
    if (live == null || url == live) throw GradleException("local.properties: PILOT_STAGING_URL is the live project, or live's address is unreadable: refused")
    android.buildTypes.getByName("debug").apply {
        buildConfigField("String", "PILOT_STAGING_URL", "\"$url\"")
        buildConfigField("String", "PILOT_STAGING_KEY", "\"$key\"")
    }
    val forPhones = Regex("(assemble|bundle|package|install)(Release|Benchmark|NonMinifiedBenchmark|Tracing)")
    gradle.taskGraph.whenReady {
        allTasks.firstOrNull { it.project == project && forPhones.matches(it.name) }?.let {
            throw GradleException("PILOT_SERVER=staging is set in local.properties, so ${it.path} is refused: a release build " +
                "always uses live. Run tools/staging.sh app-config off first.")
        }
    }
}

// Room schema export. Until now every version bump relied on fallbackToDestructiveMigration(),
// so no schema was ever recorded and the on-device v32 DDL is not recoverable from this repo.
// Exporting from 33 onward is what makes the generated CREATE TABLE available to copy verbatim
// into a Migration, and every future migration verifiable.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Which composables skip and which parameters are unstable, written to build/compose_compiler.
// Opt-in, so ordinary builds don't pay for it: ./gradlew assembleBenchmark -PcomposeReports=true
if (providers.gradleProperty("composeReports").orNull == "true") {
    composeCompiler {
        reportsDestination = layout.buildDirectory.dir("compose_compiler")
        metricsDestination = layout.buildDirectory.dir("compose_compiler")
    }
}

dependencies {

    // Gson — the drafts' items_json and the wilaya list. It used to arrive through Retrofit's
    // converter-gson; declared on its own, at the version that dependency resolved, now that the
    // unused Retrofit client is gone.
    implementation("com.google.code.gson:gson:2.8.5")
    implementation("androidx.compose.material:material-icons-extended:1.6.0")
    // Coroutines — للعمليات غير المتزامنة
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // ViewModel
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")
    implementation("io.coil-kt:coil-compose:2.5.0")
    // Installs the Baseline Profile (src/main/baselineProfiles) on a sideloaded install, as the Play
    // Store does from the cloud. It came in through Compose already; named here because it matters.
    implementation(libs.androidx.profileinstaller)
    // Composable names in a Perfetto trace: the tracing build only. It brings Compose runtime 1.7.3 with
    // it, which is one more reason to keep it out of the builds that are measured or shipped.
    "tracingImplementation"(libs.androidx.compose.runtime.tracing)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    // collectAsStateWithLifecycle: screens stop collecting while the app is in the background (PERF-02)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    testImplementation(libs.junit)
    // Virtual time for the flows tested off the device: DraftAutosave's debounce is measured, not waited out.
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
    // A local HTTP server for the tests of the accounts and license clients.
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)

    // Accounts and licenses (docs/license_architecture.md): HTTPS to Supabase, already in the app through Coil and
    // named here because the license depends on it; Google sign-in through Credential Manager.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.credentials:credentials:1.5.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    // Google Drive backup (docs/cloud_backup_drive_plan.md §4): the Authorization API for the drive.appdata scope.
    // Named at the version credentials-play-services-auth already resolves, so the build does not change.
    implementation("com.google.android.gms:play-services-auth:21.1.1")
    // Google Play Billing (docs/play_billing.md): subscriptions, behind BILLING_ENABLED
    implementation("com.android.billingclient:billing:8.0.0")

    implementation("org.osmdroid:osmdroid-android:6.1.18")
    implementation("com.google.maps.android:maps-compose:6.5.3")
    // Barcode scanning
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("androidx.camera:camera-core:1.6.1")
    implementation("androidx.camera:camera-camera2:1.6.1")
    implementation("androidx.camera:camera-lifecycle:1.6.1")
    implementation("androidx.camera:camera-view:1.6.1")
    // Transitively pulled in by androidx.compose.ui:ui-graphics (still on 1.0.1 as of Compose BOM 2026.06.01) — force the 16KB-aligned release
    implementation("androidx.graphics:graphics-path:1.1.0")
    // WorkManager — automatic backups run as a periodic job, with workers built by Hilt.
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    androidTestImplementation(libs.androidx.work.testing)
    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    androidTestImplementation(libs.androidx.room.testing)

    // Paging — pagination Room + Compose (historique complet paginé)
    implementation(libs.androidx.paging.runtime.ktx)
    implementation(libs.androidx.paging.compose)

    // QR code generation
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("androidx.compose.foundation:foundation")

    // Navigation Compose — POC step, Dashboard tab only
    implementation("androidx.navigation:navigation-compose:2.8.4")

    // Hilt — dependency injection
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
}