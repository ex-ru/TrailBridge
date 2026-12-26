plugins { id("com.android.application") version "9.1.1" }

android {
    buildFeatures { buildConfig = true }
    namespace = "org.trailbridge"
    compileSdk = 37
    defaultConfig {
        applicationId = "org.trailbridge"
        minSdk = 26
        targetSdk = 37
        versionCode = 13
        versionName = "0.11.0"
        buildConfigField("boolean","SIMULATOR",(providers.gradleProperty("trailSimulator").orNull=="true").toString())
    }
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("org.mapsforge:mapsforge-map-android:0.25.0")
    implementation("org.mapsforge:mapsforge-themes:0.25.0")
    implementation("org.mapsforge:mapsforge-map-reader:0.25.0")
    implementation("com.garmin.connectiq:ciq-companion-app-sdk:2.4.0")
    testImplementation("junit:junit:4.13.2")
}
