plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

repositories {
    maven {
        url = uri("../../build/consumer-repo")
        content { includeGroup("com.github.ArthurKun21") }
        if (providers.gradleProperty("pomOnly").isPresent) {
            metadataSources {
                mavenPom()
                ignoreGradleMetadataRedirection()
            }
        }
    }
    mavenCentral()
    google()
    maven("https://jitpack.io") { content { includeGroup("com.github.micycle1") } }
}

kotlin {
    jvm()
    sourceSets.jvmTest.dependencies {
        implementation("com.github.ArthurKun21:kt-ocr-onnx-jvm:consumer-test")
        implementation(libs.kotlinx.coroutines.core)
        implementation(kotlin("test"))
    }
}

tasks.withType<Test>().configureEach {
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    inputs.property("pomOnly", providers.gradleProperty("pomOnly").isPresent)
}
