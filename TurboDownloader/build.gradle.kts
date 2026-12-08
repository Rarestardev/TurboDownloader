import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    id("com.google.devtools.ksp")
    id("androidx.room")
    id("maven-publish")
}

android {
    namespace = "com.rarestardev.turbodownloader"
    compileSdk {
        // 37.1 (same as :app): androidx.core 1.19.1 and okhttp-android 5.5.1 require compileSdk >= 37
        version = release(37) {
            minorApiLevel = 1
        }
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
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
}

publishing {
    publications {
        register<MavenPublication>("release") {
            afterEvaluate {
                from(
                    components["release"]
                )
            }
            groupId = "com.github.RareStarDev"
            // Must match include(":turbodownloader") so JitPack publishes one
            // coordinate, not both TurboDownloader and turbodownloader.
            artifactId = "turbodownloader"
            version = "1.7.0" // keep in sync with the git tag used by JitPack
            pom {
                licenses {
                    license {
                        name.set("The Apache License, Version 2.0")
                        url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                    }
                }
            }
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

    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.startup.runtime)
}