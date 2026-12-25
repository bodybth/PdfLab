import com.android.build.api.variant.FilterConfiguration
import com.android.build.gradle.internal.api.BaseVariantOutputImpl
import org.gradle.api.GradleException
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.isFile) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

fun signingProp(envKey: String, propKey: String): String? =
    System.getenv(envKey)?.takeIf { it.isNotBlank() }
        ?: keystoreProperties.getProperty(propKey)?.takeIf { it.isNotBlank() }

val releaseKeystorePath = signingProp("PDFLAB_KEYSTORE_PATH", "storeFile")
val releaseKeystorePassword = signingProp("PDFLAB_KEYSTORE_PASSWORD", "storePassword")
val releaseKeyAlias = signingProp("PDFLAB_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = signingProp("PDFLAB_KEY_PASSWORD", "keyPassword")
val releaseKeystoreFile = releaseKeystorePath?.let { path ->
    val f = file(path)
    if (f.isFile) f else rootProject.file(path).takeIf { it.isFile }
}
val hasReleaseSigning = releaseKeystoreFile != null &&
    releaseKeystorePassword != null &&
    releaseKeyAlias != null &&
    releaseKeyPassword != null

// Enable ABI splits for release builds while keeping debug builds as a single app-debug.apk
val isReleaseTaskRequested = gradle.startParameter.taskNames.any {
    it.contains("Release", ignoreCase = true)
}

android {
    namespace = "com.pdflab.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.bodybth.pdflab"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = releaseKeystoreFile
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }

        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            } else {
                logger.lifecycle(
                    "PdfLab release signing not configured (set PDFLAB_KEYSTORE_* env vars or keystore.properties); building unsigned release APK."
                )
            }
        }
    }

    splits {
        abi {
            isEnable = isReleaseTaskRequested
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }

    // Clean output APK filenames for release builds: PdfLab-v1.0.0-arm64-v8a.apk, etc.
    applicationVariants.all {
        if (buildType.name == "release") {
            val vName = versionName
            outputs.all {
                val variantOutput = this as BaseVariantOutputImpl
                val abiFilter = variantOutput.getFilter(FilterConfiguration.FilterType.ABI.name)
                val abiLabel = abiFilter ?: "universal"
                variantOutput.outputFileName = "PdfLab-v${vName}-${abiLabel}.apk"
            }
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

val abiVersionOffsets = mapOf(
    "armeabi-v7a" to 1,
    "arm64-v8a" to 2
)

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.outputs.forEach { output ->
            val abi = output.filters.find { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier
            val offset = abiVersionOffsets[abi] ?: 0
            val baseCode = output.versionCode.orNull ?: 1
            output.versionCode.set(baseCode * 10 + offset)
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
    implementation(libs.zxing.core)
    implementation(libs.mlkit.document.scanner)
    implementation(libs.mlkit.subject.segmentation)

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
// Exception: play-services-mlkit-document-scanner and play-services-mlkit-subject-segmentation
// delegate one-time model delivery to Google Play Services via IPC without adding
// INTERNET/ACCESS_NETWORK_STATE to PdfLab's merged manifest.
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
    description = "Fails the build if the merged debug or release manifest contains forbidden permissions or the classpath includes ad/analytics/networking SDKs."
    dependsOn("processDebugMainManifest", "processReleaseMainManifest")
    doLast {
        val manifestPaths = listOf(
            "debug" to layout.buildDirectory.file("intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml").get().asFile,
            "release" to layout.buildDirectory.file("intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml").get().asFile
        )
        for ((variant, manifestFile) in manifestPaths) {
            if (!manifestFile.exists()) {
                throw GradleException("Merged $variant manifest not found at: ${manifestFile.absolutePath}")
            }
            val content = manifestFile.readText()
            val found = forbiddenPermissions.filter { perm ->
                Regex("""<uses-permission[^>]*android:name\s*=\s*"$perm"""")
                    .containsMatchIn(content)
            }
            if (found.isNotEmpty()) {
                throw GradleException(
                    "Offline guard failed for $variant! Forbidden permissions present in merged manifest: ${found.joinToString(", ")}"
                )
            }
        }

        for (classpathName in listOf("debugRuntimeClasspath", "releaseRuntimeClasspath")) {
            val resolvedCoords = configurations.getByName(classpathName)
                .resolvedConfiguration
                .resolvedArtifacts
                .map { "${it.moduleVersion.id.group}:${it.moduleVersion.id.name}:${it.moduleVersion.id.version}" }
            val forbiddenDeps = resolvedCoords.filter { coord ->
                forbiddenDependencyPrefixes.any { prefix -> coord.startsWith(prefix, ignoreCase = true) }
            }.sorted()
            if (forbiddenDeps.isNotEmpty()) {
                throw GradleException(
                    "Offline guard failed for $classpathName! Forbidden ad/analytics/networking libraries present: ${forbiddenDeps.joinToString(", ")}"
                )
            }
        }

        logger.lifecycle("Offline guard passed: zero forbidden permissions in debug & release manifests and zero forbidden ad/analytics/networking SDKs")
    }
}
