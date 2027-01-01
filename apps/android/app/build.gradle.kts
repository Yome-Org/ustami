import java.net.URI

plugins {
    id("com.android.application") version "8.13.2"
    id("org.jetbrains.kotlin.android") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
    id("io.github.takahirom.roborazzi") version "1.50.0"
}
// Learners cannot change the server. For another one build with -PustamiApi=https://…
val customApi = providers.gradleProperty("ustamiApi").map(String::trim)
val releaseApi = customApi.orElse("https://api.ustami.org")
val validateReleaseApi = tasks.register("validateReleaseApi") {
    inputs.property("ustamiApi", releaseApi)
    doLast {
        val url = runCatching { URI(releaseApi.get()) }.getOrNull()
        require(url?.scheme.equals("https", ignoreCase = true) && url?.host != null && url.userInfo == null
            && url.query == null && url.fragment == null) {
            "-PustamiApi has to be an HTTPS base URL in a release."
        }
    }
}
// Google Play takes every build number once. Local builds keep 1, an upload names its own, see GooglePlay.md.
val buildNumber = providers.gradleProperty("ustamiBuild").map { value ->
    requireNotNull(value.trim().toIntOrNull()?.takeIf { it in 1..2_100_000_000 }) {
        "-PustamiBuild has to be a whole number from 1 to 2100000000."
    }
}
// The upload key and its password stay outside the repository. Without them a release is built unsigned.
val uploadKey = providers.gradleProperty("ustamiUploadKey").map(String::trim).orNull.orEmpty()
val uploadPassword = providers.gradleProperty("ustamiUploadPassword").orNull.orEmpty()
require(uploadKey.isEmpty() == uploadPassword.isEmpty()) {
    "ustamiUploadKey and ustamiUploadPassword belong together, one of them is missing."
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(validateReleaseApi) }
android {
    namespace = "org.ustami.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "org.ustami.android"
        minSdk = 26
        targetSdk = 36
        versionCode = buildNumber.getOrElse(1)
        // The same version as MARKETING_VERSION in apps/ios/project.yml.
        versionName = "1.0"
    }
    signingConfigs {
        if (uploadKey.isNotEmpty()) create("upload") {
            storeFile = file(uploadKey)
            storePassword = uploadPassword
            keyAlias = "upload"
            keyPassword = uploadPassword
        }
    }
    // Learners choose the app language apart from the language of the phone, so every download has all of them.
    bundle { language { enableSplit = false } }
    // Lets learners choose the app language in system settings.
    androidResources { generateLocaleConfig = true }
    buildFeatures { compose = true; buildConfig = true }
    buildTypes {
        debug { buildConfigField("String", "API_URL", "\"${customApi.getOrElse("http://10.0.2.2:8091")}\"") }
        release {
            buildConfigField("String", "API_URL", "\"${releaseApi.get()}\"")
            signingConfig = signingConfigs.findByName("upload")
        }
    }
    testOptions.unitTests.isIncludeAndroidResources = true
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
// Robolectric would download its Android runtime while the tests run, in one attempt and outside the
// Gradle cache. Gradle resolves it instead, with its retries and cache, and the tests read that file.
val robolectricRuntime = configurations.create("robolectricRuntime") {
    isCanBeConsumed = false
    isTransitive = false
}
tasks.withType<Test>().configureEach {
    val runtime: FileCollection = robolectricRuntime
    inputs.files(runtime).withPropertyName("robolectricRuntime").withPathSensitivity(PathSensitivity.NAME_ONLY)
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("-Drobolectric.dependency.dir=${runtime.singleFile.parent}")
    })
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
    // The runtime that Robolectric 4.15.1 expects for @Config(sdk = [35]). Change it together with either of them.
    robolectricRuntime("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.50.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.50.0")
}
