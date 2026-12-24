import org.gradle.api.GradleException

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.pdflab.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.pdflab.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            excludes += "/META-INF/LICENSE.md"
            excludes += "/META-INF/NOTICE.md"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.exifinterface)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.coil.compose)
    implementation(libs.pdfbox.android) {
        exclude(group = "org.bouncycastle")
    }
    implementation(libs.bcprov)
    implementation(libs.bcpkix)
    implementation(libs.tesseract4android)
    implementation(libs.commonmark)
    implementation(libs.commonmark.tables)
    implementation(libs.commons.csv)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.effect)
    implementation(libs.zxing.core)
    implementation(libs.mlkit.document.scanner)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.work.testing)
}

val forbiddenPermissions = listOf(
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.ACCESS_WIFI_STATE",
    "com.google.android.gms.permission.AD_ID",
    "android.permission.READ_EXTERNAL_STORAGE",
    "android.permission.WRITE_EXTERNAL_STORAGE",
    "android.permission.MANAGE_EXTERNAL_STORAGE"
)

// Ad SDKs, analytics/trackers, and direct app-level networking libraries are strictly forbidden.
// Exception: play-services-mlkit-document-scanner delegates one-time model delivery to Google Play
// Services via IPC without adding INTERNET/ACCESS_NETWORK_STATE to PdfLab's merged manifest.
val forbiddenDependencyPrefixes = listOf(
    "com.google.android.gms:play-services-ads",
    "com.google.android.gms:play-services-measurement",
    "com.google.firebase:firebase-analytics",
    "com.google.firebase:firebase-crashlytics",
    "com.squareup.okhttp3:",
    "com.squareup.retrofit2:",
    "io.ktor:ktor-client",
    "com.android.volley:",
    "com.facebook.android:",
    "com.appsflyer:"
)

tasks.register("verifyOfflineManifest") {
    group = "verification"
    description = "Fails the build if the merged debug manifest contains forbidden permissions or the classpath includes ad/analytics/networking SDKs."
    dependsOn("processDebugMainManifest")
    doLast {
        val manifestFile = layout.buildDirectory
            .file("intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml")
            .get()
            .asFile
        if (!manifestFile.exists()) {
            throw GradleException("Merged manifest not found at: ${manifestFile.absolutePath}")
        }
        val content = manifestFile.readText()
        val found = forbiddenPermissions.filter { perm ->
            Regex("""<uses-permission[^>]*android:name\s*=\s*"$perm"""")
                .containsMatchIn(content)
        }
        if (found.isNotEmpty()) {
            throw GradleException(
                "Offline guard failed! Forbidden permissions present in merged manifest: ${found.joinToString(", ")}"
            )
        }

        val resolvedCoords = configurations.getByName("debugRuntimeClasspath")
            .resolvedConfiguration
            .resolvedArtifacts
            .map { "${it.moduleVersion.id.group}:${it.moduleVersion.id.name}:${it.moduleVersion.id.version}" }
        val forbiddenDeps = resolvedCoords.filter { coord ->
            forbiddenDependencyPrefixes.any { prefix -> coord.startsWith(prefix, ignoreCase = true) }
        }.sorted()
        if (forbiddenDeps.isNotEmpty()) {
            throw GradleException(
                "Offline guard failed! Forbidden ad/analytics/networking libraries present: ${forbiddenDeps.joinToString(", ")}"
            )
        }

        logger.lifecycle("Offline guard passed: zero forbidden permissions in ${manifestFile.name} and zero forbidden ad/analytics/networking SDKs")
    }
}
