plugins {
    id("com.android.library")
}

android {
    namespace = "com.indidevs.virtumic.core"
    compileSdk = 37
    defaultConfig { minSdk = 31 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["main"].java.srcDirs("src/main/kotlin")
    sourceSets["main"].manifest.srcFile("src/main/AndroidManifest.xml")
}


dependencies {
    compileOnly(files("../libs/aosp-framework-library-37.jar"))
}
