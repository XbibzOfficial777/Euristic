plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    // atomicfu runtime is used in commonMain; its Gradle transform plugin
    // does not know the android-KMP-library task names (CI-proven), so the
    // plugin is not applied and the runtime library carries the feature.
}

// Compose Multiplatform shared module: Android target only (the app's sole
// platform). Pure model/parser/matcher logic lives in commonMain so it stays
// JVM-testable via host tests; no Material3 here (the app owns androidx
// Material3, duplicating it via CMP would clash).
kotlin {
    android {
        namespace = "com.app.euristic.shared"
        compileSdk {
            version = release(37) {
                minorApiLevel = 2
            }
        }
        minSdk = 26
        withJava()
        withHostTest {}
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
            allWarningsAsErrors.set(true)
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.cmp.runtime)
            implementation(libs.cmp.foundation)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.atomicfu)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        androidMain.dependencies {
            // Jakarta DI is used only by the shared factory (SharedFactory);
            // the app graph is Dagger + javax.inject. They are separate.
            implementation(libs.jakarta.inject.api)
            // Annotation-only libraries: compile-time contracts for the Java
            // interop surface, never shipped in the APK.
            compileOnly(libs.jetbrains.annotations)
            compileOnly(libs.jspecify)
            compileOnly(libs.checker.qual)
            compileOnly(libs.error.prone.annotations)
            compileOnly(libs.j2objc.annotations)
            compileOnly(libs.jsr305)
        }
    }
}
