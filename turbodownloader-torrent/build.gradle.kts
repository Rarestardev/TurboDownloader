import com.vanniktech.maven.publish.AndroidSingleVariantLibrary
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.SourcesJar
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Optional BitTorrent add-on for TurboDownloader (since 1.9.0): magnet links and .torrent files,
// powered by libtorrent4j. It does not depend on the core module and adds no native code by
// itself: the app picks the libtorrent4j-android-<abi> artifacts it ships (see README).

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.dokka)
    alias(libs.plugins.maven.publish)
}

android {
    namespace = "com.rarestardev.turbodownloader.torrent"
    compileSdk {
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
        // android.net.Uri and android.util.Log are only stubs in JVM unit tests.
        unitTests.isReturnDefaultValues = true
    }
}

// Same rule as the core module: JitPack sets JITPACK=true and keeps the com.github.RareStarDev group.
val isJitPack = System.getenv("JITPACK") == "true"
val publishGroupId = if (isJitPack) "com.github.RareStarDev" else "io.github.rarestardev"

mavenPublishing {
    configure(
        AndroidSingleVariantLibrary(
            javadocJar = if (isJitPack) JavadocJar.Empty() else JavadocJar.Dokka("dokkaGeneratePublicationHtml"),
            sourcesJar = SourcesJar.Sources(),
            variant = "release",
        )
    )

    coordinates(
        groupId = publishGroupId,
        artifactId = "turbodownloader-torrent",
        version = "1.9.0-rc1" // keep in sync with TurboDownloader/build.gradle.kts
    )

    publishToMavenCentral(automaticRelease = false)

    if (providers.gradleProperty("signingInMemoryKey").isPresent) {
        signAllPublications()
    }

    pom {
        name.set("TurboDownloader Torrent")
        description.set(
            "Optional BitTorrent add-on for TurboDownloader: magnet links and .torrent files with " +
                "file selection, pause/resume that survives process death, a foreground " +
                "notification and saving into the public Download folder. Powered by libtorrent4j."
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
    moduleName.set("TurboDownloader Torrent")
    dokkaSourceSets.configureEach {
        includes.from("Module.md")
        reportUndocumented.set(providers.gradleProperty("dokkaReportUndocumented").isPresent)
        sourceLink {
            localDirectory.set(file("src/main/java"))
            remoteUrl("https://github.com/Rarestardev/TurboDownloader/tree/master/turbodownloader-torrent/src/main/java")
            remoteLineSuffix.set("#L")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    // StateFlow is part of the public API.
    api(libs.kotlinx.coroutines.android)
    // Java API of libtorrent4j only. The native engine (libtorrent4j-android-<abi>) is chosen by
    // the app, so this module never forces ~14-16 MB of native code per ABI on anyone.
    implementation(libs.libtorrent4j)

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.junit)
    // Brings androidx.test:runner (AndroidJUnitRunner), as in the core module.
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.libtorrent4j.android.arm)
    androidTestImplementation(libs.libtorrent4j.android.arm64)
    androidTestImplementation(libs.libtorrent4j.android.x86)
    androidTestImplementation(libs.libtorrent4j.android.x64)
}
