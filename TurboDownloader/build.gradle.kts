import com.vanniktech.maven.publish.AndroidSingleVariantLibrary
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.SourcesJar
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    id("com.google.devtools.ksp")
    id("androidx.room")
    alias(libs.plugins.dokka)
    alias(libs.plugins.maven.publish)
}

android {
    namespace = "com.rarestardev.turbodownloader"
    compileSdk {
        // Android 17 (API 37.0), the stable platform required by androidx.core 1.19.1 and
        // okhttp-android 5.5.1 (their AAR metadata sets minCompileSdk = 37, minor 0).
        version = release(37)
    }

    defaultConfig {
        minSdk = 24

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        // android.jar stubs return defaults (Log, Intent, ...) so JVM tests can drive the manager.
        unitTests.isReturnDefaultValues = true
    }
}

// JitPack sets JITPACK=true. It keeps the coordinate com.github.RareStarDev:TurboDownloader.
// Every other build (local, CI, Maven Central) uses the Maven Central group.
val isJitPack = System.getenv("JITPACK") == "true"
val publishGroupId = if (isJitPack) "com.github.RareStarDev" else "io.github.rarestardev"

mavenPublishing {
    configure(
        AndroidSingleVariantLibrary(
            // Dokka HTML in the -javadoc jar for Maven Central; JitPack keeps its old, faster build.
            javadocJar = if (isJitPack) JavadocJar.Empty() else JavadocJar.Dokka("dokkaGeneratePublicationHtml"),
            sourcesJar = SourcesJar.Sources(),
            variant = "release",
        )
    )

    // Must match include(":turbodownloader") so JitPack publishes one
    // coordinate, not both TurboDownloader and turbodownloader.
    coordinates(
        groupId = publishGroupId,
        artifactId = "turbodownloader",
        version = "1.9.0-rc1" // keep in sync with the git tag used by JitPack and turbodownloader-torrent
    )

    // Central Portal credentials come only from the Gradle properties mavenCentralUsername /
    // mavenCentralPassword (or ORG_GRADLE_PROJECT_* environment variables). See docs/PUBLISHING.md.
    publishToMavenCentral(automaticRelease = false)

    // Sign only when a key is provided (signingInMemoryKey property or
    // ORG_GRADLE_PROJECT_signingInMemoryKey), so JitPack and publishToMavenLocal work without keys.
    if (providers.gradleProperty("signingInMemoryKey").isPresent) {
        signAllPublications()
    }

    pom {
        name.set("TurboDownloader")
        description.set(
            "Resumable, multi-threaded download manager library for Android with a persistent " +
                "queue, batch downloads, scheduling, retries and foreground notifications."
        )
        inceptionYear.set("2026")
        url.set("https://github.com/Rarestardev/TurboDownloader")
        licenses {
            license {
                name.set("The Apache License, Version 2.0")
                url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                distribution.set("repo")
            }
        }
        developers {
            developer {
                id.set("Rarestardev")
                name.set("Soheyl Darzi")
                url.set("https://github.com/Rarestardev")
            }
        }
        scm {
            url.set("https://github.com/Rarestardev/TurboDownloader")
            connection.set("scm:git:git://github.com/Rarestardev/TurboDownloader.git")
            developerConnection.set("scm:git:ssh://git@github.com/Rarestardev/TurboDownloader.git")
        }
        issueManagement {
            system.set("GitHub Issues")
            url.set("https://github.com/Rarestardev/TurboDownloader/issues")
        }
    }
}

dokka {
    moduleName.set("TurboDownloader")
    dokkaSourceSets.configureEach {
        includes.from("Module.md")
        reportUndocumented.set(providers.gradleProperty("dokkaReportUndocumented").isPresent)
        sourceLink {
            localDirectory.set(file("src/main/java"))
            remoteUrl("https://github.com/Rarestardev/TurboDownloader/tree/master/TurboDownloader/src/main/java")
            remoteLineSuffix.set("#L")
        }
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

ksp {
    allWarningsAsErrors = true
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)

    implementation(libs.okhttp)
    // Explicit since 1.9.0: the CompletableFuture wrappers use kotlinx.coroutines.future.
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.startup.runtime)
}
