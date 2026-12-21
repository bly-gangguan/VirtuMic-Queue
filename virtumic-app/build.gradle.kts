plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.indidevs.virtumic"
    compileSdk = 37
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "com.indidevs.virtumic"
        minSdk = 31
        targetSdk = 35
        versionCode = 6
        versionName = "0.3.0-queue"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    sourceSets["main"].java.srcDirs("src/main/kotlin")
    sourceSets["main"].manifest.srcFile("src/main/AndroidManifest.xml")
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            // Robolectric resolves its android-all jars through a local Maven repo under
            // ~/.m2; keep that inside the project so no write outside the sandbox is needed.
            test.systemProperty(
                "user.home",
                rootProject.projectDir.resolve(".testhome").absolutePath
            )
            test.systemProperty("robolectric.dependency.repo.url", "https://repo1.maven.org/maven2")
            // Set ROBOLECTRIC_OFFLINE_DIR to a folder holding the instrumented android-all jar to
            // run the JVM UI tests without network access.
            System.getenv("ROBOLECTRIC_OFFLINE_DIR")?.let { dir ->
                test.systemProperty("robolectric.offline", "true")
                test.systemProperty("robolectric.dependency.dir", dir)
            }
            test.testLogging { events("passed", "failed", "skipped") }
        }
    }
    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
        jniLibs.useLegacyPackaging = true
    }
}


dependencies {
    implementation(project(":virtumic-core"))
    implementation(project(":virtumic-service"))
    implementation(project(":lib:privilege-hub"))
    implementation(platform("androidx.compose:compose-bom:2026.04.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.foundation:foundation-layout")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.runtime:runtime")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.navigation:navigation-compose:2.7.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("androidx.media3:media3-datasource:1.5.1")
    implementation("androidx.media3:media3-extractor:1.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.google.guava:guava:33.7.2-android")
    implementation("org.bouncycastle:bcprov-jdk18on:1.83")
    implementation("com.github.alorma.compose-settings:ui-tiles-android:3.1.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.19-beta-1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.83")
}
