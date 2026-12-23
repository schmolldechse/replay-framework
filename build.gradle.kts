import org.gradle.api.plugins.JavaPlugin
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.bundling.Jar
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.javadoc.Javadoc
import org.gradle.jvm.toolchain.JavaLanguageVersion

plugins {
    base
    alias(libs.plugins.paperweight.userdev) apply false
    alias(libs.plugins.run.paper) apply false
}

group = "dev.voldechse.replayframework"
version = providers.gradleProperty("frameworkVersion")
    .orElse("0.1.0-SNAPSHOT")
    .get()

subprojects {
    group = rootProject.group
    version = rootProject.version

    plugins.withType<JavaPlugin> {
        extensions.configure<JavaPluginExtension> {
            toolchain.languageVersion.set(JavaLanguageVersion.of(26))
            withSourcesJar()
            withJavadocJar()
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
