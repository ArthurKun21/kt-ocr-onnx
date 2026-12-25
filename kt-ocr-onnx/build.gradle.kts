import com.android.build.gradle.tasks.MergeSourceSetFolders
import koo.buildlogic.MAVEN_PUBLISH_GROUP_ID

val sharedTestAssetsDir = "src/sharedTestAssets"
val sharedTestAssets = layout.projectDirectory.dir(sharedTestAssetsDir)

plugins {
    id("koo.library.kmp")
    id("koo.library.kmp.tests")
    id("koo.compose")
    id("koo.maven.publish")
}

kotlin {
    explicitApi()

    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation()

    android {
        namespace = "com.github.arthurkun.koo"

        optimization {
            consumerKeepRules.file("consumer-rules.pro")
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.resources)
            api(project(":kt-ocr-onnx-core"))
            api(libs.kotlinx.io.core)
            api(project(":recognition:recognition-model-core"))
            api(project(":recognition:recognition-model-base"))
            api(project(":detection:detection-model-core"))
            api(project(":detection:detection-model-base"))
            implementation(project(":detection:detection-core"))
            implementation(project(":recognition:recognition-core"))
        }

        val jvmCommonMain = create("jvmCommonMain") {
            dependsOn(commonMain.get())
        }
        androidMain.get().dependsOn(jvmCommonMain)
        jvmMain.get().dependsOn(jvmCommonMain)

        // Share test assets with jvmTest via classpath resources and Android device tests via assets.
        jvmTest {
            resources.srcDir(sharedTestAssetsDir)
            dependencies {
                implementation(project(":detection:detection-model-v5-base"))
                implementation(project(":recognition:recognition-model-v5-base"))
                implementation(project(":recognition:recognition-model-v5-kr"))
            }
        }

        getByName("androidDeviceTest") {
            resources.srcDir(sharedTestAssetsDir)
        }
    }
}

val copySharedAndroidDeviceTestAssets = tasks.register<Copy>("copySharedAndroidDeviceTestAssets") {
    from(sharedTestAssets)
    into(layout.buildDirectory.dir("intermediates/assets/androidDeviceTest/mergeAndroidDeviceTestAssets"))
    dependsOn("mergeAndroidDeviceTestAssets")
}

tasks {
    withType<MergeSourceSetFolders>().matching { it.name == "mergeAndroidDeviceTestAssets" }.configureEach {
        sourceFolderInputs.from(sharedTestAssets)
    }

    matching { it.name == "compressAndroidDeviceTestAssets" }.configureEach {
        dependsOn(copySharedAndroidDeviceTestAssets)
    }

    matching { it.name == "copyAndroidDeviceTestComposeResourcesToAndroidAssets" }.configureEach {
        enabled = false
    }

    // when running with jvm test with jetbrains runtime jdk 25
    withType<Test> {
        jvmArgs("--enable-native-access=ALL-UNNAMED")
        if (name == "jvmTest") {
            val benchmark = providers.environmentVariable("OCR_BENCHMARK").isPresent
            outputs.upToDateWhen { !benchmark }
            outputs.doNotCacheIf("Benchmark samples depend on local runtime conditions") { benchmark }
        }
    }
}

compose.resources {
    packageOfResClass = "com.github.arthurkun.koo.resources"
}

mavenPublishing {
    coordinates(
        groupId = MAVEN_PUBLISH_GROUP_ID,
        artifactId = "kt-ocr-onnx",
        version = version.toString(),
    )

    pom {
        name.set("Kt OCR ONNX")
        description.set("Kotlin Multiplatform OCR library using PaddleOCR v6 ONNX models.")
    }
}
