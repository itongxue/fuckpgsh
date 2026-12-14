plugins { id("com.android.application") version "9.5.0" }
android {
    namespace = "cn.dmtx.fuckpgsh"
    compileSdk = 37
    defaultConfig {
        applicationId = "cn.dmtx.fuckpgsh"
        minSdk = 34
        targetSdk = 37
        versionCode = 15
        versionName = "0.1.14"
    }
    buildFeatures { buildConfig = true }
    buildTypes {
        create("preview") {
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation(files("libs/core-3.5.3.jar"))
    testImplementation("junit:junit:4.13.2")
}
