import java.awt.image.BufferedImage
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.MessageDigest
import javax.imageio.ImageIO
import org.gradle.api.file.DuplicatesStrategy
import org.gradle.api.tasks.bundling.Zip

plugins {
    // The Java code is the generator of the GUI font, which only this build runs.
    java
}

val resourcePackDirectory = layout.projectDirectory.dir("src/main/resources")
val itemAssetNames = listOf(
    "play",
    "pause",
    "restart",
    "rewind",
    "forward",
    "speed_0_25",
    "speed_0_5",
    "speed_1",
    "speed_2",
    "speed_4",
    "leave",
    "empty_helmet",
    "empty_chestplate",
    "empty_leggings",
    "empty_boots",
    "empty_offhand"
)

fun readPng(path: File): BufferedImage {
    require(path.isFile) { "Missing PNG asset: ${path.path}" }
    FileInputStream(path).use { input ->
        DataInputStream(input).use { data ->
            val signature = ByteArray(8)
            data.readFully(signature)
            require(signature.contentEquals(byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
            ))) { "Invalid PNG signature: ${path.path}" }
        }
    }
    return ImageIO.read(path) ?: error("Unreadable PNG asset: ${path.path}")
}

val verifyResourcePackAssets = tasks.register("verifyResourcePackAssets") {
    inputs.dir(resourcePackDirectory)
    doLast {
        val root = resourcePackDirectory.asFile
        val packMetadata = root.resolve("pack.mcmeta")
        require(packMetadata.isFile) { "Missing pack metadata: ${packMetadata.path}" }
        val metadataText = packMetadata.readText(StandardCharsets.UTF_8)
        require(Regex("\\\"pack_format\\\"\\s*:\\s*88").containsMatchIn(metadataText)) {
            "pack.mcmeta must declare pack_format 88"
        }
        require(metadataText.contains("Replay Studio Resource Pack")) {
            "pack.mcmeta must contain the stable Studio Pack description"
        }

        itemAssetNames.forEach { assetName ->
            val model = root.resolve("assets/replay_studio/models/item/$assetName.json")
            require(model.isFile) { "Missing item model: ${model.path}" }
            val itemDefinition = root.resolve("assets/replay_studio/items/$assetName.json")
            require(itemDefinition.isFile) { "Missing item definition: ${itemDefinition.path}" }
            val itemDefinitionText = itemDefinition.readText(StandardCharsets.UTF_8)
            require(itemDefinitionText.contains("minecraft:model")) {
                "Item definition does not use minecraft:model: ${itemDefinition.path}"
            }
            require(itemDefinitionText.contains("replay_studio:item/$assetName")) {
                "Item definition does not reference its model: ${itemDefinition.path}"
            }
            val modelText = model.readText(StandardCharsets.UTF_8)
            require(modelText.contains("minecraft:item/generated")) {
                "Item model does not use minecraft:item/generated: ${model.path}"
            }
            require(modelText.contains("replay_studio:item/$assetName")) {
                "Item model does not reference its namespaced texture: ${model.path}"
            }

            val texture = readPng(root.resolve("assets/replay_studio/textures/item/$assetName.png"))
            require(texture.width == 128 && texture.height == 128) {
                "Item texture must be 128x128: $assetName"
            }
            require(texture.colorModel.hasAlpha()) {
                "Item texture must contain an alpha channel: $assetName"
            }
        }

        val allowedFiles = buildSet {
            add("pack.mcmeta")
            add("licenses/lucide.txt")
            itemAssetNames.forEach { assetName ->
                add("assets/replay_studio/items/$assetName.json")
                add("assets/replay_studio/models/item/$assetName.json")
                add("assets/replay_studio/textures/item/$assetName.png")
            }
        }
        val actualFiles = Files.walk(root.toPath()).use { paths ->
            paths.filter { Files.isRegularFile(it) }
                .map { root.toPath().relativize(it).toString().replace(File.separatorChar, '/') }
                .toList()
                .toSet()
        }
        require(actualFiles == allowedFiles) {
            "Resource-Pack file set differs. Expected $allowedFiles but found $actualFiles"
        }
    }
}

dependencies {
    implementation(libs.gson)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}

// The graphics are drawn by art/ (`bun run render`) into generated/, which is committed. This task
// cuts them into the pack's fonts and writes the manifest the plugin reads; it needs no Bun.
val guiOutput = layout.buildDirectory.dir("generated/gui")
val generateGuiAssets = tasks.register<JavaExec>("generateGuiAssets") {
    val manifest = layout.projectDirectory.file("generated/pack.json")
    inputs.dir(layout.projectDirectory.dir("generated"))
    inputs.dir(layout.projectDirectory.dir("art/fonts"))
    outputs.dir(guiOutput)
    val outputFolder = guiOutput
    doFirst { outputFolder.get().asFile.deleteRecursively() }
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("dev.voldechse.replayframework.studio.pack.PackGenerator")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(manifest.asFile.absolutePath, guiOutput.get().asFile.absolutePath)
    })
}

val resourcePackZip = tasks.register<Zip>("resourcePackZip") {
    dependsOn(verifyResourcePackAssets)
    from(resourcePackDirectory)
    from(guiOutput.map { it.dir("pack") })
    from(rootProject.file("LICENSE")) {
        into("licenses")
        rename { "replay-framework.txt" }
    }
    from(rootProject.file("NOTICE")) { into("licenses") }
    from(rootProject.file("THIRD-PARTY.md")) { into("licenses") }
    dependsOn(generateGuiAssets)
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
    archiveBaseName.set("replay-studio-resource-pack")
    archiveVersion.set(project.version.toString())
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    duplicatesStrategy = DuplicatesStrategy.FAIL
}

val resourcePackSha1 = tasks.register("resourcePackSha1") {
    dependsOn(resourcePackZip)
    val archive = resourcePackZip.flatMap { it.archiveFile }
    val hashFile = layout.buildDirectory.file("libs/replay-studio-resource-pack-${project.version}.zip.sha1")
    inputs.file(archive)
    outputs.file(hashFile)
    doLast {
        val digest = MessageDigest.getInstance("SHA-1")
        val hash = digest.digest(archive.get().asFile.readBytes())
            .joinToString(separator = "") { byte -> "%02x".format(byte) }
        hashFile.get().asFile.writeText("$hash\n", StandardCharsets.UTF_8)
    }
}

tasks.named("assemble") {
    dependsOn(resourcePackSha1)
}

tasks.named("check") {
    dependsOn(verifyResourcePackAssets)
}

// Replay Studio reads the hash of this build's ZIP.
val resourcePack = configurations.create("resourcePack") {
    isCanBeConsumed = true
    isCanBeResolved = false
}

val guiLayout = configurations.create("guiLayout") {
    isCanBeConsumed = true
    isCanBeResolved = false
}

artifacts {
    add(resourcePack.name, resourcePackZip)
    add(guiLayout.name, guiOutput.map { it.dir("layout") }) {
        builtBy(generateGuiAssets)
    }
}
