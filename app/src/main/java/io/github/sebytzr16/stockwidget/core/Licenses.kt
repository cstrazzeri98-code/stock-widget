package io.github.sebytzr16.stockwidget.core

/** One third-party library listed on the licences screen. */
data class LicenseEntry(
    val name: String,
    /** Gradle coordinate, `group:name`, so the catalog and the screen stay in step. */
    val coordinate: String,
    val license: String,
    val url: String,
    /** Bundled into test runs only, never into the APK, so the screen can say so. */
    val testOnly: Boolean = false,
)

/**
 * The app's own licence, every library the Gradle files pull in (test-only entries carry
 * [LicenseEntry.testOnly]) and the icon set copied into `res/drawable`. Hand maintained because
 * adding a licence plugin would be a dependency we don't need; LicensesTest checks that each
 * dependency in `gradle/libs.versions.toml` and `app/build.gradle.kts` appears here, so a new
 * dependency fails the build until its licence is listed.
 */
object Licenses {
    const val APP_URL = "https://github.com/sebytzr16/stock-widget/blob/main/LICENSE"

    private const val APACHE_2 = "Apache License 2.0"
    private const val APACHE_URL = "https://www.apache.org/licenses/LICENSE-2.0"

    val LIBRARIES: List<LicenseEntry> = listOf(
        LicenseEntry("AndroidX Core", "androidx.core:core-ktx", APACHE_2, APACHE_URL),
        LicenseEntry("AndroidX Activity", "androidx.activity:activity-compose", APACHE_2, APACHE_URL),
        LicenseEntry("AndroidX Lifecycle", "androidx.lifecycle:lifecycle-runtime-compose", APACHE_2, APACHE_URL),
        LicenseEntry("AndroidX Lifecycle ViewModel", "androidx.lifecycle:lifecycle-viewmodel-ktx", APACHE_2, APACHE_URL),
        LicenseEntry("Compose BOM", "androidx.compose:compose-bom", APACHE_2, APACHE_URL),
        LicenseEntry("Jetpack Compose UI", "androidx.compose.ui:ui", APACHE_2, APACHE_URL),
        LicenseEntry("Material 3", "androidx.compose.material3:material3", APACHE_2, APACHE_URL),
        LicenseEntry("AndroidX WorkManager", "androidx.work:work-runtime-ktx", APACHE_2, APACHE_URL),
        LicenseEntry("AndroidX AppCompat", "androidx.appcompat:appcompat", APACHE_2, APACHE_URL),
        LicenseEntry("AndroidX Biometric", "androidx.biometric:biometric", APACHE_2, APACHE_URL),
        LicenseEntry("AndroidX Fragment", "androidx.fragment:fragment-ktx", APACHE_2, APACHE_URL),
        LicenseEntry("AndroidX Lifecycle Process", "androidx.lifecycle:lifecycle-process", APACHE_2, APACHE_URL),
        LicenseEntry(
            "Kotlin standard library",
            "org.jetbrains.kotlin:kotlin-stdlib",
            APACHE_2,
            "https://github.com/JetBrains/kotlin/blob/master/LICENSE.txt",
        ),
        LicenseEntry(
            "Kotlin Coroutines",
            "org.jetbrains.kotlinx:kotlinx-coroutines-android",
            APACHE_2,
            "https://github.com/Kotlin/kotlinx.coroutines/blob/master/LICENSE.txt",
        ),
        // Icon path data is copied into res/drawable/*.xml, so its ISC notice travels in NOTICE.md.
        LicenseEntry("Lucide icons", "assets:ic_*.xml", "ISC License", "https://lucide.dev/license"),
        LicenseEntry(
            "JUnit 4",
            "junit:junit",
            "Eclipse Public License 1.0",
            "https://junit.org/junit4/license.html",
            testOnly = true,
        ),
        LicenseEntry(
            "JSON in Java",
            "org.json:json",
            "JSON License",
            "https://github.com/stleary/JSON-java/blob/master/LICENSE",
            testOnly = true,
        ),
    )
}
