plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

fun cfg(env: String, prop: String) =
    System.getenv(env)?.takeIf { it.isNotBlank() } ?: (findProperty(prop) as String? ?: "")

android {
    namespace = "com.bayan.dictionary"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.bayan.dictionary"
        minSdk = 24
        targetSdk = 35
        versionCode = 4
        versionName = "1.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The app downloads its dictionaries from this repository's /dictionaries folder.
        buildConfigField("String", "REPO", "\"${cfg("GITHUB_REPOSITORY", "bayan.repo")}\"")
        buildConfigField("String", "BRANCH", "\"${cfg("GITHUB_REF_NAME", "bayan.branch")}\"")
    }
    signingConfigs {
        // A fixed key kept in the project, so that every build installs over the previous one.
        create("personal") {
            storeFile = file("bayan.keystore"); storePassword = "bayan-app"
            keyAlias = "bayan"; keyPassword = "bayan-app"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("personal")
        }
        debug { signingConfig = signingConfigs.getByName("personal") }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    androidResources { noCompress += "zip" }
    lint { checkReleaseBuilds = false }
    packaging { resources.excludes += setOf("META-INF/*.kotlin_module", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*") }
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/bayanAssets"))
}

// The catalog and three small starter dictionaries ship inside the APK; the rest are downloaded on demand.
val copyStarter by tasks.registering(Sync::class) {
    from(rootProject.file("dictionaries")) {
        include("catalog.json", "sihah.zip", "buckwalter-ar-en.zip", "modern-en-ar.zip")
        into("dictionaries")
    }
    into(layout.buildDirectory.dir("generated/bayanAssets"))
}
tasks.named("preBuild") { dependsOn(copyStarter) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
