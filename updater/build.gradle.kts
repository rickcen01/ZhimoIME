plugins { id("com.android.application") }
val releaseVersion = java.util.Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }
android {
    namespace = "dev.zhimo.hotwords"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.zhimo.hotwords"
        minSdk = 26
        targetSdk = 35
        versionName = releaseVersion.getProperty("versionName")
        versionCode = releaseVersion.getProperty("versionCode").toInt()
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
