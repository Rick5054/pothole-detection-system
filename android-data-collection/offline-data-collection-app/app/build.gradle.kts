plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.datacollectionapp"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.datacollectionapp"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        
        setProperty("archivesBaseName", "DataCollectionApp-$versionName")
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
    }
    composeOptions {
        // Use a Kotlin compiler extension version compatible with your setup.
        kotlinCompilerExtensionVersion = "1.5.7"
    }

    // Add this block for icon configuration
    android.applicationVariants.all {
        resValue("mipmap", "ic_launcher", "@mipmap/ic_launcher")
        resValue("mipmap", "ic_launcher_round", "@mipmap/ic_launcher_round")
    }
}

dependencies {
    implementation("androidx.compose.foundation:foundation")

    implementation("androidx.compose.foundation:foundation:1.7.8")
    implementation("androidx.navigation:navigation-compose:2.8.7")

    implementation("androidx.compose.material:material:1.7.8")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")

    implementation("com.google.android.gms:play-services-auth:21.3.0")
    // Updated location dependency:
    implementation("com.google.android.gms:play-services-location:21.3.0")

    // Import the Compose BOM for consistent versioning.
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.02.00"))

    // Core Compose dependencies (versions managed by the BOM)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // Material dependencies.
    implementation("androidx.compose.material:material:1.7.7")
    implementation("androidx.compose.material:material-icons-extended:1.7.7")



    // AndroidX and other dependencies.
    implementation("androidx.core:core-ktx:1.9.0")
    implementation("org.osmdroid:osmdroid-android:6.1.10")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.5.1")
    implementation("androidx.activity:activity-compose:1.7.2")

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
