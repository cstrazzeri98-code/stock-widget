package io.github.sebytzr16.stockwidget.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards the release paperwork: a new Gradle dependency or a renamed string must be reflected in
 * the licences screen instead of silently shipping without attribution. The catalog and build-file
 * parsing lives in private helpers below so the guard itself is covered by tests.
 */
class LicensesTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "gradle/libs.versions.toml").isFile }

    /** alias -> `group:name` for both catalog spellings (`group`/`name` and `module`). */
    private fun catalogLibraries(text: String): Map<String, String> {
        val aliases = LinkedHashMap<String, String>()
        val groupName = Regex("""^\s*([A-Za-z0-9_.-]+)\s*=\s*\{\s*group\s*=\s*"([^"]+)"\s*,\s*name\s*=\s*"([^"]+)"""")
        val module = Regex("""^\s*([A-Za-z0-9_.-]+)\s*=\s*\{\s*module\s*=\s*"([^":]+):([^":]+)"""")
        text.lineSequence().forEach { row ->
            groupName.find(row)?.let { match ->
                aliases[match.groupValues[1]] = match.groupValues[2] + ":" + match.groupValues[3]
            } ?: module.find(row)?.let { match ->
                aliases[match.groupValues[1]] = match.groupValues[2] + ":" + match.groupValues[3]
            }
        }
        return aliases
    }

    /** `[bundles]` section: alias -> library aliases, written as the catalog names them. */
    private fun catalogBundles(text: String): Map<String, List<String>> {
        val bundles = LinkedHashMap<String, List<String>>()
        val line = Regex("""^\s*([A-Za-z0-9_.-]+)\s*=\s*\[([^\]]*)]""")
        text.lineSequence().forEach { row ->
            val match = line.find(row) ?: return@forEach
            bundles[match.groupValues[1]] = Regex(""""([^"]+)"""")
                .findAll(match.groupValues[2])
                .map { it.groupValues[1] }
                .toList()
        }
        return bundles
    }

    /** Gradle turns both `-` and `_` in an alias into a nested accessor separator. */
    private fun normalizeAlias(alias: String): String = alias.replace('-', '.').replace('_', '.')

    private fun usedAccessors(build: String): Set<String> =
        Regex("""libs\.([A-Za-z0-9_.]+)""")
            .findAll(build)
            .map { it.groupValues[1] }
            .filterNot { it.startsWith("versions.") || it.startsWith("plugins.") }
            .toSet()

    /** Dependencies written as `implementation("group:name:version")` instead of via the catalog. */
    private fun literalCoordinates(build: String): Set<String> {
        val dependencies = Regex("""dependencies\s*\{(.*?)^}""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.MULTILINE))
            .find(build)?.groupValues?.get(1) ?: return emptySet()
        return Regex(""""([A-Za-z0-9_.-]+):([A-Za-z0-9_.-]+)(?::[^" ]*)?"""")
            .findAll(dependencies)
            .map { it.groupValues[1] + ":" + it.groupValues[2] }
            .toSet()
    }

    /**
     * Every coordinate the app actually resolves: catalog accessors (expanding `libs.bundles.*`)
     * plus literal coordinates. Throws when an accessor has no catalog entry, so a typo or a
     * bundle the parser doesn't understand fails the build instead of passing silently.
     */
    private fun usedCoordinates(
        build: String,
        libraries: Map<String, String>,
        bundles: Map<String, List<String>>,
    ): Set<String> {
        val byAccessor = libraries.mapKeys { normalizeAlias(it.key) }
        val bundlesByAccessor = bundles.mapKeys { normalizeAlias(it.key) }
        val coordinates = LinkedHashSet<String>()
        val unresolved = LinkedHashSet<String>()

        usedAccessors(build).forEach { accessor ->
            if (accessor.startsWith("bundles.")) {
                val bundled = bundlesByAccessor[accessor.removePrefix("bundles.")]
                if (bundled == null) {
                    unresolved += accessor
                } else {
                    bundled.forEach { alias ->
                        val coordinate = byAccessor[normalizeAlias(alias)]
                        if (coordinate == null) unresolved += "bundle member $alias" else coordinates += coordinate
                    }
                }
            } else {
                val coordinate = byAccessor[accessor]
                if (coordinate == null) unresolved += accessor else coordinates += coordinate
            }
        }
        assertEquals("Unresolved library accessors: $unresolved", emptySet<String>(), unresolved)
        coordinates += literalCoordinates(build)
        return coordinates
    }

    @Test
    fun everyGradleDependencyHasALicense() {
        val catalog = File(root, "gradle/libs.versions.toml").readText()
        val libraries = catalogLibraries(catalog)
        assertTrue("version catalog has no libraries", libraries.isNotEmpty())

        val build = File(root, "app/build.gradle.kts").readText()
        assertTrue("no dependency accessors found in app/build.gradle.kts", usedAccessors(build).isNotEmpty())

        val used = usedCoordinates(build, libraries, catalogBundles(catalog))
        assertTrue("no catalog entries matched the build file", used.isNotEmpty())

        val licensed = Licenses.LIBRARIES.map { it.coordinate }.toSet()
        val missing = used - licensed
        assertTrue("Missing licenses for: $missing", missing.isEmpty())
    }

    @Test
    fun licencesCoverNonGradleAssetsAndFlagTestOnlyEntries() {
        val byName = Licenses.LIBRARIES.associateBy { it.name }
        assertEquals("ISC License", byName.getValue("Lucide icons").license)
        assertEquals("org.jetbrains.kotlin:kotlin-stdlib", byName.getValue("Kotlin standard library").coordinate)
        assertFalse(byName.getValue("Kotlin standard library").testOnly)
        assertTrue(byName.getValue("JUnit 4").testOnly)
        assertTrue(byName.getValue("JSON in Java").testOnly)
        assertFalse(byName.getValue("AndroidX Core").testOnly)
    }

    @Test
    fun catalogEntriesWrittenAsModuleAreMatched() {
        val libraries = catalogLibraries(
            """
            [libraries]
            some-lib = { module = "com.example:thing", version.ref = "thing" }
            other = { group = "com.example", name = "other", version.ref = "other" }
            """.trimIndent(),
        )
        assertEquals("com.example:thing", libraries["some-lib"])
        assertEquals("com.example:other", libraries["other"])
    }

    @Test
    fun bundlesAreExpandedIntoTheirMembers() {
        val catalog = """
            [libraries]
            one-lib = { module = "com.example:one" }
            two-lib = { group = "com.example", name = "two" }
            [bundles]
            sample = ["one-lib", "two-lib"]
        """.trimIndent()
        val used = usedCoordinates(
            "dependencies {\n    implementation(libs.bundles.sample)\n}",
            catalogLibraries(catalog),
            catalogBundles(catalog),
        )
        assertEquals(setOf("com.example:one", "com.example:two"), used)
    }

    @Test
    fun dashAndUnderscoreAliasesMatchAccessors() {
        val libraries = LinkedHashMap<String, String>()
        libraries["some_lib_name"] = "com.example:underscored"
        libraries["dash-lib"] = "com.example:dashed"
        val used = usedCoordinates(
            "dependencies {\n    implementation(libs.some.lib.name)\n    implementation(libs.dash.lib)\n}",
            libraries,
            emptyMap(),
        )
        assertEquals(setOf("com.example:underscored", "com.example:dashed"), used)
    }

    @Test
    fun literalCoordinatesInTheBuildFileAreScanned() {
        val used = usedCoordinates(
            """
            plugins {
                id("com.android.application")
            }
            dependencies {
                implementation("com.example:literal:1.2.3")
                testImplementation("com.example:test-literal")
            }
            """.trimIndent(),
            emptyMap(),
            emptyMap(),
        )
        assertEquals(setOf("com.example:literal", "com.example:test-literal"), used)
    }

    @Test
    fun unresolvedAccessorFailsTheGuard() {
        assertThrows(AssertionError::class.java) {
            usedCoordinates("dependencies {\n    implementation(libs.missing.lib)\n}", emptyMap(), emptyMap())
        }
    }

    @Test
    fun everyStringReferencedByLicensesAndAboutExists() {
        val values = Regex("""<string\s+name="([^"]+)"""")
            .findAll(File(root, "app/src/main/res/values/strings.xml").readText())
            .map { it.groupValues[1] }
            .toSet()

        val sources = listOf(
            "app/src/main/java/io/github/sebytzr16/stockwidget/ui/settings/LicensesScreen.kt",
            "app/src/main/java/io/github/sebytzr16/stockwidget/ui/settings/SettingsScreen.kt",
        )
        val referenced = sources
            .flatMap { relative ->
                Regex("""R\.string\.([A-Za-z0-9_]+)""")
                    .findAll(File(root, relative).readText())
                    .map { it.groupValues[1] }
                    .toList()
            }
            .toSet()

        val missing = referenced - values
        assertTrue("Missing string resources: $missing", missing.isEmpty())
    }
}
