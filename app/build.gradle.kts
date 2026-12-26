import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.androiddevicemanager.app"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "com.androiddevicemanager.app"
        minSdk = 29 // Android 10: primera versión cuyo Conscrypt permite emparejar por TLS 1.3.
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // La clave está fuera de git (carpeta firma/). Sin ella se compila con la de depuración.
    val datos = rootProject.file("firma/firma.properties").takeIf { it.exists() }?.let { f -> Properties().apply { f.inputStream().use(::load) } }
    if (datos != null) signingConfigs.create("propia") {
        storeFile = rootProject.file("firma/adm.p12")
        storeType = "pkcs12"
        storePassword = datos.getProperty("clave")
        keyAlias = datos.getProperty("alias")
        keyPassword = datos.getProperty("clave")
    }
    buildTypes {
        all { signingConfig = signingConfigs.getByName(if (datos != null) "propia" else "debug") }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging.resources {
        merges += "META-INF/LICENSE.md"
        excludes += setOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/NOTICE.md", "META-INF/DEPENDENCIES")
    }
    testOptions.unitTests.isReturnDefaultValues = true
}

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("com.flyfishxu:kadb:2.2.0") {
        // GPLv3: se sustituye por la implementación propia de com.flyfish233.crypto.spake2.
        exclude(group = "com.github.Flyfish233", module = "spake2-java")
    }
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("org.json:json:20240303")
}
