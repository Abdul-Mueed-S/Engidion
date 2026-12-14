plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.evu.engidion"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.evu.engidion"
        minSdk = 24
        targetSdk = 37
        versionCode = 33
        versionName = "10.72.104"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.recyclerview)
    implementation(libs.mlkit.document.scanner)
    implementation(libs.material)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.androidx.work)
    implementation(libs.androidx.documentfile)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}