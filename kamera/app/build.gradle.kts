plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Der Signatur-Schlüssel kommt nie aus Git, sondern aus Umgebungsvariablen (siehe README).
val keystorePath: String? = System.getenv("BLICKWINKEL_KEYSTORE_PATH")
val keystorePassword: String? = System.getenv("BLICKWINKEL_KEYSTORE_PASSWORD")
val hasReleaseSigning = !keystorePath.isNullOrBlank() && !keystorePassword.isNullOrBlank()

val robolectricRuntime: Configuration by configurations.creating { isTransitive = false }
val robolectricJarsDir = layout.buildDirectory.dir("robolectric-jars")
val copyRobolectricJars = tasks.register<Copy>("copyRobolectricJars") {
    from(robolectricRuntime)
    into(robolectricJarsDir)
}

android {
    namespace = "app.blickwinkel"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.blickwinkel"
        minSdk = 31
        targetSdk = 35
        versionCode = 63
        versionName = "6.2"
        ndk { abiFilters += providers.gradleProperty("abi").getOrElse("arm64-v8a") } // -Pabi=x86_64 für den Emulator
    }
    // Unkomprimiert, damit die App die Dateien direkt einblenden kann (CameraEngine)
    androidResources { noCompress += listOf("onnx", "bin", "txt") }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = keystorePassword
                keyAlias = "blickwinkel"
                keyPassword = keystorePassword
            }
        }
    }

    buildTypes {
        release {
            // Wirft unbenutzten Bibliothekscode hinaus (allein die Symbole wären über 30 MB) und macht den Start schneller
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (hasReleaseSigning) "release" else "debug")
        }
        debug { applicationIdSuffix = ".debug" }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "3g"
                it.systemProperty("screenshots.dir", layout.buildDirectory.dir("screenshots").get().asFile.absolutePath)
                // Ein gemeinfreies Foto (CC0, aus PD12M), damit die Tests überall laufen; -Pphoto=… nimmt ein anderes
                it.systemProperty("photo", providers.gradleProperty("photo").getOrElse(file("src/test/probe/probe.jpg").path))
                // Alle Bildschirm-Tests mit anderer Breite und Schriftgröße: -Pschirm=w384dp-h832dp:1.3
                providers.gradleProperty("schirm").orNull?.let { s -> it.systemProperty("schirm", s); it.systemProperty("screenshots.dir", layout.buildDirectory.dir("screenshots_" + s.replace(":", "_")).get().asFile.absolutePath) }
                it.dependsOn(copyRobolectricJars)
                it.systemProperty("robolectric.offline", "true")
                it.systemProperty("robolectric.dependency.dir", robolectricJarsDir.get().asFile.absolutePath)
            }
        }
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":composer"))
    implementation(libs.onnxruntime.android)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.camera.extensions)
    implementation(libs.androidx.heifwriter)
    implementation(libs.androidx.exifinterface)
    compileOnly("com.google.guava:guava:33.3.1-android")
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    robolectricRuntime("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
}
