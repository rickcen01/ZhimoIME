import java.util.Properties

plugins { id("com.android.application") }
dependencies { implementation(files("../third_party/ocr/tesseract4android-4.9.0.aar")) }
val releaseVersion = Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }
val communityMetadata = tasks.register<Copy>("copyCommunityMetadata") {
    from(rootProject.file("updates/community-lexicon.json"))
    from(rootProject.file("updates/extended-lexicon.json"))
    into(layout.buildDirectory.dir("generated/communityAssets"))
}

android {
    namespace = "dev.zhimo.ime"
    compileSdk = 35
    ndkVersion = "30.0.16248370"
    defaultConfig {
        applicationId = "dev.zhimo.ime"
        minSdk = 26
        targetSdk = 35
        versionCode = releaseVersion.getProperty("versionCode").toInt()
        versionName = releaseVersion.getProperty("versionName")
        testInstrumentationRunner = "dev.zhimo.ime.SmokeInstrumentation"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        externalNativeBuild { cmake { arguments("-DANDROID_STL=c++_static") } }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        debug { externalNativeBuild { cmake { arguments("-DCMAKE_BUILD_TYPE=Release") } } }
        release { isMinifyEnabled = false }
    }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.31.6" } }
    sourceSets["main"].assets.srcDir("../third_party/sime/save")
    sourceSets["main"].assets.srcDir(communityMetadata)
    sourceSets["main"].assets.exclude("emoji.txt", "sime.ft.dict.txt")
    packaging { jniLibs { useLegacyPackaging = false } }
}

tasks.named("preBuild") { dependsOn(communityMetadata) }
