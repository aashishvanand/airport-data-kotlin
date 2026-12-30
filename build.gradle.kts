import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.zip.GZIPOutputStream

plugins {
    kotlin("jvm") version "2.4.21"
    kotlin("plugin.serialization") version "2.4.21"
    id("org.jetbrains.kotlinx.kover") version "0.9.11"
    id("org.jlleitschuh.gradle.ktlint") version "15.0.1"
    id("maven-publish")
    id("signing")
}

group = "dev.airportdata"
version = "2.0.0"

repositories {
    mavenCentral()
}

dependencies {
    // api: ToolDefinition and executeTool have JsonObject in their signatures.
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")

    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
    jvmToolchain(21)

    // `check` compares the public API with api/*.api; run updateKotlinAbi after an intended change.
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation()
}

ktlint {
    version.set("1.8.0")
}

kover {
    reports {
        verify {
            rule { minBound(85) }
        }
    }
}

java {
    withSourcesJar()
    withJavadocJar()
}

tasks.withType<Jar>().configureEach {
    manifest { attributes("Automatic-Module-Name" to "dev.airportdata") }
}

// ---------------------------------------------------------------------------
// airport-data-lite: the same classes with a smaller dataset
// ---------------------------------------------------------------------------

/** Writes the lite dataset with the same rules as airport-data-js/lite (scripts/compress_json.ts). */
@CacheableTask
abstract class CompressLiteAirportData : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val source: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun run() {
        val urlFields = setOf("wikipedia", "website", "flightradar24_url", "radarbox_url", "flightaware_url")

        @Suppress("UNCHECKED_CAST")
        val records = JsonSlurper().parse(source.get().asFile, "UTF-8") as List<Map<String, Any?>>
        val lite =
            records.filter { (it["iata"] as String).isNotEmpty() }.map { record ->
                (record - urlFields).mapValues { (key, value) ->
                    if (key == "latitude" || key == "longitude") {
                        BigDecimal(value.toString()).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros()
                    } else {
                        value
                    }
                }
            }
        val output = outputDirectory.file("airports.json.gz").get().asFile
        GZIPOutputStream(output.outputStream()).use { it.write(JsonOutput.toJson(lite).toByteArray(Charsets.UTF_8)) }
        logger.lifecycle("Wrote ${lite.size} airports to ${output.name} (${output.length()} bytes)")
    }
}

val compressLiteAirportData =
    tasks.register<CompressLiteAirportData>("compressLiteAirportData") {
        source.set(layout.projectDirectory.file("data/airports.json"))
        outputDirectory.set(layout.buildDirectory.dir("lite-resources"))
    }

val liteJar =
    tasks.register<Jar>("liteJar") {
        description = "Assembles the airport-data-lite JAR."
        group = LifecycleBasePlugin.BUILD_GROUP
        archiveBaseName.set("airport-data-lite")
        from(sourceSets.main.map { it.output }) { exclude("airports.json.gz") }
        from(compressLiteAirportData)
    }

val liteSourcesJar =
    tasks.register<Jar>("liteSourcesJar") {
        archiveBaseName.set("airport-data-lite")
        archiveClassifier.set("sources")
        from(sourceSets.main.map { it.allSource }) { exclude("airports.json.gz") }
        from(compressLiteAirportData)
    }

// Its own task: two publications signing one shared file would write the same signature.
val liteJavadocJar =
    tasks.register<Jar>("liteJavadocJar") {
        archiveBaseName.set("airport-data-lite")
        archiveClassifier.set("javadoc")
        from(tasks.named("javadoc"))
    }

interface ComponentFactory {
    @get:Inject
    val factory: SoftwareComponentFactory
}

val liteComponent = objects.newInstance<ComponentFactory>().factory.adhoc("lite")

// The full library's variants, with the lite JAR in place of the main one.
fun liteVariant(
    original: String,
    mavenScope: String,
) {
    val source = configurations.named(original).get()
    val variant =
        configurations.create("lite" + original.replaceFirstChar { it.uppercase() }) {
            isCanBeConsumed = false
            isCanBeResolved = false
            extendsFrom(source)
            source.attributes.keySet().forEach { key ->
                @Suppress("UNCHECKED_CAST")
                attributes.attribute(key as Attribute<Any>, source.attributes.getAttribute(key)!!)
            }
            outgoing.artifact(liteJar)
            // Both libraries hold the same classes: sharing a capability makes Gradle
            // report a conflict when a build ends up with both.
            outgoing.capability("dev.airportdata:airport-data-lite:$version")
            outgoing.capability("dev.airportdata:airport-data:$version")
        }
    liteComponent.addVariantsFromConfiguration(variant) { mapToMavenScope(mavenScope) }
}
liteVariant("apiElements", "compile")
liteVariant("runtimeElements", "runtime")

tasks.test {
    useJUnitPlatform()

    // DatasetValidationTest reads the source dataset, AirportDatasetTest the generated lite one.
    val sourceData = layout.projectDirectory.file("data/airports.json")
    val liteData = compressLiteAirportData.flatMap { it.outputDirectory.file("airports.json.gz") }
    inputs.file(sourceData).withPropertyName("sourceData").withPathSensitivity(PathSensitivity.NONE)
    inputs.file(liteData).withPropertyName("liteData").withPathSensitivity(PathSensitivity.NONE)
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            listOf(
                "-Dairports.source=${sourceData.asFile.absolutePath}",
                "-Dairports.lite=${liteData.get().asFile.absolutePath}",
            )
        },
    )

    // Bytecode targets JDK 21; run the suite on a newer JDK with e.g. ./gradlew test -PtestJdk=27
    providers.gradleProperty("testJdk").orNull?.let { testJdk ->
        javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(testJdk.toInt())) })
    }
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            artifactId = "airport-data"
            from(components["java"])
            pom {
                name.set("Airport Data")
                description.set(
                    "A comprehensive Kotlin library for retrieving airport information by IATA codes, ICAO codes, " +
                        "and various other criteria."
                )
            }
        }
        create<MavenPublication>("lite") {
            artifactId = "airport-data-lite"
            from(liteComponent)
            artifact(liteSourcesJar)
            artifact(liteJavadocJar)
            // Maven has no capabilities, so the shared one only exists in the Gradle metadata.
            suppressAllPomMetadataWarnings()
            pom {
                name.set("Airport Data Lite")
                description.set("airport-data with a smaller dataset: airports with an IATA code only, without website and tracking links.")
            }
        }
        withType<MavenPublication>().configureEach {
            pom {
                url.set("https://github.com/aashishvanand/airport-data-kotlin")

                licenses {
                    license {
                        name.set("Creative Commons Attribution 4.0 International")
                        url.set("https://creativecommons.org/licenses/by/4.0/")
                    }
                }

                developers {
                    developer {
                        id.set("aashishvanand")
                        name.set("Aashish Vivekanand")
                        url.set("https://airportdata.dev")
                    }
                }

                scm {
                    connection.set("scm:git:git://github.com/aashishvanand/airport-data-kotlin.git")
                    developerConnection.set("scm:git:ssh://github.com/aashishvanand/airport-data-kotlin.git")
                    url.set("https://github.com/aashishvanand/airport-data-kotlin")
                }
            }
        }
    }

    repositories {
        // Maven Central via Central Portal (OSSRH Staging API)
        maven {
            name = "MavenCentral"
            val releasesRepoUrl = uri("https://ossrh-staging-api.central.sonatype.com/service/local/staging/deploy/maven2/")
            val snapshotsRepoUrl = uri("https://central.sonatype.com/repository/maven-snapshots/")
            url = if (version.toString().endsWith("SNAPSHOT")) snapshotsRepoUrl else releasesRepoUrl
            credentials {
                username = project.findProperty("centralUsername") as String? ?: System.getenv("CENTRAL_USERNAME")
                password = project.findProperty("centralPassword") as String? ?: System.getenv("CENTRAL_PASSWORD")
            }
        }

        // GitHub Packages
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/aashishvanand/airport-data-kotlin")
            credentials {
                username = project.findProperty("gpr.user") as String? ?: System.getenv("GITHUB_ACTOR")
                password = project.findProperty("gpr.key") as String? ?: System.getenv("GITHUB_TOKEN")
            }
        }
    }
}

signing {
    // Use in-memory keys from environment variables (CI-friendly)
    val signingKeyId = project.findProperty("signing.keyId") as String? ?: System.getenv("SIGNING_KEY_ID")
    val signingKey = project.findProperty("signing.key") as String? ?: System.getenv("SIGNING_KEY")
    val signingPassword = project.findProperty("signing.password") as String? ?: System.getenv("SIGNING_PASSWORD")

    if (signingKey != null) {
        useInMemoryPgpKeys(signingKeyId, signingKey, signingPassword)
    }

    sign(publishing.publications)
}

// Don't fail the build if signing credentials are not available (e.g., local development).
// Resolved at configuration time so the check stays configuration-cache compatible.
tasks.withType<Sign>().configureEach {
    val hasSigningKey = providers.gradleProperty("signing.key").orElse(providers.environmentVariable("SIGNING_KEY")).isPresent
    onlyIf { hasSigningKey }
}

// Task to compress airports.json into gzip for embedding
tasks.register("compressAirportData") {
    val inputFile = file("data/airports.json")
    val outputFile = file("src/main/resources/airports.json.gz")

    inputs.file(inputFile)
    outputs.file(outputFile)

    doLast {
        GZIPOutputStream(outputFile.outputStream()).use { gzip -> inputFile.inputStream().use { it.copyTo(gzip) } }
        println("Compressed ${inputFile.length()} bytes -> ${outputFile.length()} bytes")
    }
}

tasks.named("processResources") {
    dependsOn("compressAirportData")
}

tasks.named("sourcesJar") {
    dependsOn("compressAirportData")
}
