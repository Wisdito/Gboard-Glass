plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

fun env(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

android {
    namespace = "com.wisdito.gboardglass"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.wisdito.gboardglass"
        minSdk = 31
        targetSdk = 35
        versionCode = env("GITHUB_RUN_NUMBER")?.toInt() ?: 1
        versionName = "0.1.0"
    }

    signingConfigs {
        getByName("debug") {
            val path = env("KEYSTORE_PATH")
            if (path != null && file(path).exists()) {
                storeFile = file(path)
                storePassword = env("KEYSTORE_PASSWORD") ?: "android"
                keyAlias = env("KEY_ALIAS") ?: "androiddebugkey"
                keyPassword = env("KEY_PASSWORD") ?: "android"
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    compileOnly("de.robv.android.xposed:api:82")
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.1")
}
