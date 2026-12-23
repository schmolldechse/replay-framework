import org.gradle.api.plugins.JavaPlugin
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.bundling.Jar
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.javadoc.Javadoc
import org.gradle.external.javadoc.StandardJavadocDocletOptions
import org.gradle.jvm.toolchain.JavaLanguageVersion

plugins {
    base
    alias(libs.plugins.paperweight.userdev) apply false
    alias(libs.plugins.run.paper) apply false
}

val serverFiles = configurations.create("serverFiles") {
    isCanBeConsumed = false
    isTransitive = false
}
dependencies {
    serverFiles(project(":replay-runtime-paper"))
    serverFiles(project(":replay-adapter:server-hook"))
    serverFiles(project(":replay-studio"))
    serverFiles(project(":replay-studio-resource-pack", "resourcePack"))
}

// Exactly the files of a release, side by side as GitHub offers them.
val release = tasks.register<Sync>("release") {
    description = "Collects the files of a release in build/release."
    group = "distribution"
    from(serverFiles, "replay-viewer/docker-compose.yml")
    into(layout.buildDirectory.dir("release"))
}

subprojects {
    plugins.withType<JavaPlugin> {
        extensions.configure<JavaPluginExtension> {
            toolchain.languageVersion.set(JavaLanguageVersion.of(26))
        }
        tasks.withType<JavaCompile>().configureEach {
            options.release.set(26)
            options.encoding = "UTF-8"
        }
        tasks.withType<Javadoc>().configureEach {
            options.encoding = "UTF-8"
        }
        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
            // A test that did not run has proven nothing, so the build does not pass.
            val skipped = mutableListOf<String>()
            addTestListener(object : TestListener {
                override fun beforeSuite(suite: TestDescriptor) = Unit
                override fun afterSuite(suite: TestDescriptor, result: TestResult) = Unit
                override fun beforeTest(test: TestDescriptor) = Unit
                override fun afterTest(test: TestDescriptor, result: TestResult) {
                    if (result.resultType == TestResult.ResultType.SKIPPED) {
                        skipped += "${test.className} > ${test.displayName}"
                    }
                }
            })
            doLast {
                if (skipped.isNotEmpty()) {
                    throw GradleException("Skipped tests count as failed:\n  " + skipped.joinToString("\n  "))
                }
            }
        }
        // The license and the notices travel with every artifact.
        tasks.withType<Jar>().configureEach {
            from(rootProject.file("LICENSE")) { into("META-INF") }
            from(rootProject.file("NOTICE")) { into("META-INF") }
            from(rootProject.file("THIRD-PARTY.md")) { into("META-INF") }
        }
    }
}

// What other projects compile against; every other module is internal. The files of a release are
// their repository, so nothing but the module name and the version finds them there.
listOf("replay-document", "replay-api").map(::project).forEach { module ->
    module.group = "io.github.schmolldechse"
    module.plugins.withType<JavaPlugin> {
        module.extensions.configure<JavaPluginExtension> {
            withSourcesJar()
            withJavadocJar()
        }
        module.tasks.withType<Javadoc>().configureEach {
            (options as StandardJavadocDocletOptions).apply {
                locale = "en_US"
                addBooleanOption("Xdoclint:all", true)
                addBooleanOption("Werror", true)
            }
        }
        release.configure {
            from(listOf("jar", "sourcesJar", "javadocJar").map(module.tasks::named))
        }
    }
}
