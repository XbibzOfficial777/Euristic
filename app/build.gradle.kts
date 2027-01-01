plugins {
    alias(libs.plugins.android.application)
    // AGP 9 has built-in Kotlin; org.jetbrains.kotlin.android is not applied.
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room3)
    alias(libs.plugins.protobuf)
    alias(libs.plugins.poko)
}

val appVersionName = "1.1.8"
val appVersionCode = 118

android {
    namespace = "com.app.euristic"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.app.euristic"
        minSdk = 26
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
        vectorDrawables.useSupportLibrary = true
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val keystorePath = System.getenv("KEYSTORE_PATH").orEmpty()
    val hasSigning = keystorePath.isNotBlank() &&
        !System.getenv("KEYSTORE_PASSWORD").isNullOrBlank() &&
        !System.getenv("KEY_ALIAS").isNullOrBlank() &&
        !System.getenv("KEY_PASSWORD").isNullOrBlank()
    if (hasSigning) {
        signingConfigs {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        }
    }

    // Stable preview signing: debug builds in CI are signed with
    // the dedicated preview keystore (secrets EURISTIC_PREVIEW_*),
    // never the ephemeral AGP debug key, so the integrity gate can
    // allowlist exactly one preview certificate.
    val previewKeystorePath = System.getenv("PREVIEW_KEYSTORE_PATH").orEmpty()
    val hasPreviewSigning = previewKeystorePath.isNotBlank() &&
        !System.getenv("PREVIEW_KEYSTORE_PASSWORD").isNullOrBlank() &&
        !System.getenv("PREVIEW_KEY_ALIAS").isNullOrBlank() &&
        !System.getenv("PREVIEW_KEY_PASSWORD").isNullOrBlank()
    if (hasPreviewSigning) {
        signingConfigs {
            create("preview") {
                storeFile = file(previewKeystorePath)
                storePassword = System.getenv("PREVIEW_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("PREVIEW_KEY_ALIAS")
                keyPassword = System.getenv("PREVIEW_KEY_PASSWORD")
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        }
    }

    buildTypes {
        release {
            // Release only: R8 full mode + minify + shrink + PNG crunch ON.
            isMinifyEnabled = true
            isShrinkResources = true
            isCrunchPngs = true
            // Compress native .so inside the APK too (user: every
            // compressor on for release); debug keeps fast packaging.
            packaging {
                jniLibs {
                    useLegacyPackaging = true
                }
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasSigning) signingConfig = signingConfigs.getByName("release")
            buildConfigField("int", "SPOOF_SDK_INT", "0")
            buildConfigField("boolean", "PREVIEW_BUILD", "false")
        }
        debug {
            // Test builds are fast: no R8/minify/shrink/crunch (user rule
            // 2026-12-27). Release keeps all optimizations on.
            isMinifyEnabled = false
            isShrinkResources = false
            isCrunchPngs = false
            if (hasPreviewSigning) {
                signingConfig = signingConfigs.getByName("preview")
            }
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            // CI experiment only (tinydroid Android 15+ trial): build with
            // -PspoofSdk=35 to make the debug app lie about SDK_INT.
            // Default 0 = off; release below hardcodes 0.
            buildConfigField(
                "int", "SPOOF_SDK_INT",
                providers.gradleProperty("spoofSdk").getOrElse("0"),
            )
            buildConfigField("boolean", "PREVIEW_BUILD", "true")
        }
        // Release-mode preview (user verdict 2027-01-01: debug felt
        // laggy, judge fairly): R8/minify/shrink/crunch ON like
        // release, but .debug package + preview cert so it installs
        // beside the release and the integrity gate allowlists it.
        create("previewRelease") {
            initWith(getByName("release"))
            isDebuggable = false
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-preview"
            if (hasPreviewSigning) {
                signingConfig = signingConfigs.getByName("preview")
            }
            buildConfigField("boolean", "PREVIEW_BUILD", "true")
        }
    }

    // In-app language switching needs every locale in one artifact.
    bundle {
        language {
            enableSplit = false
        }
    }
    // Per-ABI APKs plus universal; disable with -PabiSplits=false for bundles.
    splits {
        abi {
            isEnable = providers.gradleProperty("abiSplits").map { it.toBoolean() }.getOrElse(true)
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
            allWarningsAsErrors.set(true)
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // Annotation-only jars (compileOnly) must never leak metadata that
            // collides at packaging time.
            excludes += "/META-INF/versions/**"
            // Kuromoji IPADIC dictionary is on-demand (downloaded/extracted
            // by OnDemandAssets), never bundled: keep only the tokenizer
            // code from the jar, drop its .bin dictionary resources.
            excludes += "com/atilika/kuromoji/ipadic/*.bin"
            excludes += "/META-INF/CONTRIBUTORS.md"
            excludes += "/META-INF/LICENSE.md"
            excludes += "/META-INF/NOTICE.md"
        }
        jniLibs {
            // ONNX Runtime / libyuv ship per-ABI .so; keep first copy only.
            pickFirsts += "**/libonnxruntime.so"
        }
    }
    androidResources {
        // App ships exactly id/en/zh-CN; library locale resources beyond
        // those (~80 configs from AppCompat/Material/CameraX) are dead weight.
        localeFilters += listOf("en", "in", "zh-rCN")
    }
    lint {
        warningsAsErrors = true
        abortOnError = true
        checkReleaseBuilds = true
        // Selective disables, each with a reason; everything else stays an
        // error (including NewApi and DefaultLocale, fixed at the root):
        // - GradleDependency: versions are pinned deliberately in the catalog
        //   and audited per release; "newer available" is not a defect.
        // - UnusedResources: resources are added ahead of the screens that
        //   consume them during feature work.
        // - IconMissingDensityFolder: launcher icon is adaptive (anydpi).
        // - ImpliedQuantity: plural handling lives in string resources owned
        //   by the UI/i18n workstream.
        disable += listOf(
            "GradleDependency",
            "UnusedResources",
            "IconMissingDensityFolder",
            "ImpliedQuantity",
        )
    }
    androidComponents {
        onVariants { variant ->
            variant.outputs.forEach { output ->
                val abi = output.filters
                    .firstOrNull {
                        it.filterType ==
                            com.android.build.api.variant.FilterConfiguration.FilterType.ABI
                    }?.identifier
                // Split APKs get a higher versionCode than universal so a
                // device that installed universal can always update to its
                // ABI split; the reverse (split -> universal) is a downgrade
                // and intentionally not offered.
                val abiOffset = when (abi) {
                    "armeabi-v7a" -> 1
                    "arm64-v8a" -> 2
                    "x86" -> 3
                    "x86_64" -> 4
                    else -> 0
                }
                output.versionCode.set(appVersionCode * 10 + abiOffset)
            }
        }
    }
}

// Compose compiler stability reports (developer.android.com
// "Diagnose stability issues"): opt-in via -PcomposeReports so
// normal CI/device builds pay nothing. Output:
// app/build/compose_compiler/*-{classes,composables}.txt — check
// skippable/restartable there instead of sprinkling @Immutable
// (strong skipping already identity-compares unstable params).
composeCompiler {
    if (providers.gradleProperty("composeReports").isPresent) {
        reportsDestination = layout.buildDirectory.dir("compose_compiler")
        metricsDestination = layout.buildDirectory.dir("compose_compiler")
    }
}

// Room 3 schema export (checked in under app/schemas).
room3 {
    schemaDirectory("$projectDir/schemas")
}

// Protocol Buffers: lite runtime + Kotlin lite codegen for backup/settings.
protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:${libs.versions.protobuf.get()}"
    }
    generateProtoTasks {
        all().configureEach {
            builtins {
                register("java") {
                    option("lite")
                }
                register("kotlin") {
                    option("lite")
                }
            }
        }
    }
}

dependencies {
    implementation(project(":shared"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.common)
    implementation(libs.coil.compose)
    implementation(libs.lottie.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.okhttp)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.splashscreen)
    // Installs the manual baseline profile
    // (src/main/baselineProfiles/baseline-prof.txt; the sibling
    // startup-prof.txt is consumed by R8 at build time for DEX
    // layout, HSPL rules only) on sideloaded/GitHub installs,
    // where Play does not deliver it; without it the profile only
    // applies via Play/install-dm.
    implementation(libs.androidx.profileinstaller)
    // Auto-updater periodic background check (network-constrained).
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.room3.runtime)
    implementation(libs.androidx.sqlite.android)
    implementation(libs.material.components)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.serialization.protobuf)
    implementation(libs.atomicfu)
    implementation(libs.guava)
    implementation(libs.dagger)
    implementation(libs.javax.inject)
    implementation(libs.protobuf.javalite)
    implementation(libs.protobuf.kotlin.lite)
    implementation(libs.zxing.core)
    implementation(libs.accompanist.drawablepainter)
    implementation(libs.shapes)
    implementation(libs.concentus)
    implementation(libs.material.kolor)
    implementation(libs.colormath)
    implementation(libs.poko.annotations)
    implementation(libs.kuromoji.ipadic)
    implementation(libs.onnxruntime.android)
    implementation(libs.icons.lucide)
    implementation(libs.ionicons)
    implementation(libs.simple.icons)
    implementation(libs.libyuv.android)
    implementation(libs.okio)

    // Annotation-only contracts: compile-time only, never packaged.
    compileOnly(libs.jetbrains.annotations)
    compileOnly(libs.jspecify)
    compileOnly(libs.checker.qual)
    compileOnly(libs.error.prone.annotations)
    compileOnly(libs.j2objc.annotations)
    compileOnly(libs.jsr305)
    compileOnly(libs.auto.value.annotations)
    annotationProcessor(libs.auto.value)

    ksp(libs.androidx.room3.compiler)
    ksp(libs.dagger.compiler)

    // OkHttp stays on 4.x: 5.x changes nullability of response bodies and
    // would need a dedicated safe-call audit before upgrading.
    constraints {
        implementation(libs.okhttp) {
            because("pin OkHttp 4.x until the 5.x nullability audit is done")
        }
    }

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}

// Room3 passes schema options to KSP; javac (AutoValue) does not know them.
tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.addAll(listOf("-Xlint:-processing", "-Xlint:-options"))
}
