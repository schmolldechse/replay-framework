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
    when (providers.gradleProperty("testMinecraftVersion").orElse("26.2").get()) {
        "26.2" -> testImplementation(libs.mockbukkit262)
        "26.3" -> {
            testImplementation(libs.mockbukkit263)
            testImplementation(libs.paper.api263)
        }
        else -> error("testMinecraftVersion must be 26.2 or 26.3")
    }
    testRuntimeOnly(libs.paper.api)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}

// Where the pack of this version is published, and what it must hash to. The release carries
// the ZIP of the same build as the plugin.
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
        target.get().file("resource-pack.properties").asFile.writeText(
            "url=https://github.com/schmolldechse/replay-framework/releases/download/" +
                "v$packVersion/replay-studio-resource-pack-$packVersion.zip\nsha1=$sha1\n")
    }
}

sourceSets.main {
    resources.srcDir(resourcePackProperties)
    resources.srcDir(guiLayout)
}

tasks.processResources {
    val frameworkVersion = project.version.toString()
    inputs.property("frameworkVersion", frameworkVersion)
    filesMatching("paper-plugin.yml") {
        expand("frameworkVersion" to frameworkVersion)
    }
}
