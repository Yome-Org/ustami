import java.net.URI

plugins {
    id("com.android.application") version "8.13.2"
    id("org.jetbrains.kotlin.android") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
    id("io.github.takahirom.roborazzi") version "1.50.0"
}
val releaseApi = providers.gradleProperty("ustamiApi").map(String::trim).orElse("")
val validateReleaseApi = tasks.register("validateReleaseApi") {
    inputs.property("ustamiApi", releaseApi)
    doLast {
        val url = runCatching { URI(releaseApi.get()) }.getOrNull()
        require(url?.scheme.equals("https", ignoreCase = true) && url?.host != null && url.userInfo == null
            && url.query == null && url.fragment == null) {
            "Set -PustamiApi to the HTTPS base URL before building a release."
        }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(validateReleaseApi) }
android {
    namespace = "org.ustami.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "org.ustami.android"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }
    // Lets learners choose the app language in system settings.
    androidResources { generateLocaleConfig = true }
    buildFeatures { compose = true; buildConfig = true }
    buildTypes {
        debug { buildConfigField("String", "API_URL", "\"http://10.0.2.2:8091\"") }
        // The production server address is set at build time: ./gradlew assembleRelease -PustamiApi=https://…
        release { buildConfigField("String", "API_URL", "\"${releaseApi.get()}\"") }
    }
    testOptions.unitTests.isIncludeAndroidResources = true
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.15.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.50.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.50.0")
}
