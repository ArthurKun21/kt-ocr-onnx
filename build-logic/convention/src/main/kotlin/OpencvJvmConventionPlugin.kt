import koo.buildlogic.libs
import koo.buildlogic.moduleWithVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.ModuleDependency
import org.gradle.kotlin.dsl.configure
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

@Suppress("unused")
class OpencvJvmConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            with(pluginManager) {
                apply("koo.kmp.base")
            }

            extensions.configure<KotlinMultiplatformExtension> {
                jvm()

                sourceSets.apply {
                    jvmMain.dependencies {
                        // Mat is part of the consumer API. A POM cannot select the consumer's
                        // OS, so include just the desktop classifiers common to all three presets.
                        api(libs.moduleWithVersion("opencv-jvm"))
                        for (preset in presets) {
                            val module = libs.moduleWithVersion(preset)
                            for (platform in desktopPlatforms) runtimeOnly("$module:$platform")
                        }
                    }
                }
            }
        }
    }
}

private val presets = listOf("javacpp-jvm", "openblas-jvm", "opencv-jvm")
private val desktopPlatforms = listOf(
    "windows-x86_64", "macosx-x86_64", "macosx-arm64", "linux-x86_64", "linux-arm64",
)

// Keep test downloads local to the host without leaking that choice into publication metadata.
internal fun Project.useHostOpenCvForTests() {
    val host = jvmClassifier()
    check(host in desktopPlatforms) { "No OpenCV natives for $host; supported: $desktopPlatforms" }
    val testJars = presets.flatMap { preset ->
        val module = libs.moduleWithVersion(preset)
        listOf(module, "$module:$host").map { dependencies.create(it) as ModuleDependency }
    }
    val natives = configurations.detachedConfiguration(*testJars.toTypedArray()).apply { isTransitive = false }
    configurations.named("jvmTestRuntimeClasspath") { exclude(mapOf("group" to "org.bytedeco")) }
    dependencies.add("jvmTestRuntimeOnly", files(natives))
}

private fun jvmClassifier(): String {
    val os = System.getProperty("os.name").lowercase()
    val arch = System.getProperty("os.arch").lowercase()

    val osName = when {
        os.contains("win") -> "windows"
        os.contains("mac") -> "macosx"
        os.contains("linux") -> "linux"
        else -> error("Unsupported OS: $os ($arch)")
    }

    val archName = when {
        arch == "x86_64" || arch == "amd64" -> "x86_64"
        arch == "aarch64" || arch == "arm64" -> "arm64"
        arch == "ppc64le" -> "ppc64le"
        arch == "riscv64" -> "riscv64"
        else -> error("Unsupported architecture: $arch ($os); no OpenCV JVM natives are published for it")
    }

    return "$osName-$archName"
}
