import java.security.MessageDigest

plugins {
    `java-library`
}

val resourcePack = configurations.create("resourcePack") {
    isCanBeConsumed = false
}

val guiLayout = configurations.create("guiLayout") {
    isCanBeConsumed = false
}

dependencies {
    guiLayout(project(":replay-studio-resource-pack", "guiLayout"))
    resourcePack(project(":replay-studio-resource-pack", "resourcePack"))
    compileOnly(project(":replay-api"))
    testImplementation(project(":replay-api"))
    compileOnly(libs.paper.api)
    testCompileOnly(libs.paper.api)
    testImplementation(libs.junit.jupiter)
    testCompileOnly(libs.mockbukkit262)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// One plugin serves every version. Its tests are compiled once, like the plugin itself, and run
// against each of them.
val mockServers = mapOf(
    "26.2" to listOf(libs.paper.api, libs.mockbukkit262),
    "26.3" to listOf(libs.paper.api263, libs.mockbukkit263),
).mapValues { (version, server) ->
    configurations.create("mockServer-$version") {
        isCanBeConsumed = false
        extendsFrom(configurations.testRuntimeClasspath.get())
        server.forEach { dependencies.addLater(it) }
    }
}

fun Test.runAgainst(version: String) {
    inputs.file(rootProject.file("docs/installation.md"))
    description = "Runs the tests against Minecraft $version."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = files(sourceSets.test.get().output, sourceSets.main.get().output, mockServers.getValue(version))
}

tasks.test { runAgainst("26.2") }
val testNewest = tasks.register<Test>("test26_3") { runAgainst("26.3") }
tasks.check { dependsOn(testNewest) }

// The hash of the pack this build belongs to: no other pack has the glyphs the plugin writes. Only
// a release is published, so only a release knows an address.
val resourcePackProperties = tasks.register("resourcePackProperties") {
    val archive: FileCollection = resourcePack
    val packVersion = project.version.toString()
    val target = layout.buildDirectory.dir("generated/resource-pack")
    inputs.files(archive)
    inputs.property("version", packVersion)
    outputs.dir(target)
    doLast {
        val sha1 = MessageDigest.getInstance("SHA-1").digest(archive.singleFile.readBytes())
            .joinToString("") { "%02x".format(it) }
        val address = if (packVersion.endsWith("-SNAPSHOT")) "" else
            "url=https://github.com/schmolldechse/replay-framework/releases/download/" +
                "v$packVersion/${archive.singleFile.name}\n"
        target.get().file("resource-pack.properties").asFile.writeText("sha1=$sha1\n$address")
    }
}

sourceSets.main {
    resources.srcDir(resourcePackProperties)
    resources.srcDir(guiLayout)
}

tasks.processResources {
    val version = project.version.toString()
    inputs.property("version", version)
    filesMatching("paper-plugin.yml") {
        expand("version" to version)
    }
}
