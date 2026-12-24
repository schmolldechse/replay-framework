import org.gradle.api.file.DuplicatesStrategy
import org.gradle.jvm.tasks.Jar

plugins {
    `java-library`
    alias(libs.plugins.run.paper)
}

dependencies {
    implementation(project(":replay-api"))
    implementation(project(":replay-core"))
    implementation(project(":replay-format"))
    implementation(project(":replay-adapter:api"))
    compileOnly(project(":replay-adapter:server-hook"))
    implementation(project(":replay-adapter:paper-common"))
    implementation(project(":replay-storage:api"))
    implementation(project(":replay-storage:local"))
    implementation(project(":replay-storage:s3"))
    implementation(project(":replay-storage:sftp"))
    implementation(project(":replay-database:postgresql"))
    implementation(libs.guice)
    compileOnly(libs.paper.api)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.gson)
    testImplementation(libs.paper.api)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// Each adapter compiles against one Paper dev bundle. The development server
// runs the same build.
val serverMinecraftVersion = providers.gradleProperty("minecraftVersion").orElse("26.2").get()
val pinnedPaperBuilds = mapOf(
    "26.2" to libs.versions.paper262.get(),
    "26.3" to libs.versions.paper263.get(),
)

// The adapters of all versions have the same class names, so each lies in a
// directory of its own in the plugin jar. AdapterLoader reads the one it needs.
val adapters = mapOf("26.2" to ":replay-adapter:paper-26_2", "26.3" to ":replay-adapter:paper-26_3")
    .mapValues { (version, module) ->
        val adapter = configurations.create("adapter-$version") {
            isCanBeConsumed = false
            isTransitive = false
        }
        dependencies {
            adapter(project(path = module, configuration = "runtimeElements"))
        }
        adapter
    }

// The development server starts with the agent, like any server running the plugin.
val serverHook = configurations.create("serverHook") {
    isTransitive = false
}
dependencies {
    serverHook(project(":replay-adapter:server-hook"))
}

tasks.runServer {
    inputs.files(serverHook)
    doFirst {
        jvmArgs("-javaagent:${serverHook.singleFile.absolutePath}")
    }
    minecraftVersion(serverMinecraftVersion)
    pinnedPaperBuilds[serverMinecraftVersion]?.let { devBundle ->
        build(devBundle.substringAfter(".build.").substringBefore("-").toInt())
    }
}

tasks.test {
    inputs.files(serverHook, rootProject.file("docs/configuration.md"))
    systemProperty("replay.version", project.version)
    doFirst { systemProperty("replay.agent", serverHook.singleFile.absolutePath) }
}

tasks.processResources {
    filesMatching("paper-plugin.yml") {
        expand("version" to project.version)
    }
}

// Paper ships these libraries on the server class path, in the same version
// or a newer one. zstd-jni is not one of them: the server has it, but plugins
// do not see it. Bundling a second copy only adds weight, and for Netty it
// would put two major versions into one process.
val providedByPaper = listOf(
    "io.netty",
    "com.google.guava",
    "com.google.code.gson",
    "org.slf4j",
    "org.checkerframework",
)
configurations.runtimeClasspath {
    providedByPaper.forEach { exclude(group = it) }
}

// Paper resolves these from Maven at startup, see ReplayPluginLoader. They
// are the dependencies the modules declare. Their own dependencies follow.
val pluginLibraries = listOf(
    libs.guice,
    libs.hikari,
    libs.jooq.core,
    libs.flyway.core,
    libs.flyway.postgresql,
    libs.postgresql,
    libs.aws.s3,
    libs.aws.apache5.client,
    libs.sshj,
    libs.zstd.jni,
).map { it.get() }

val runtimeClasspath = configurations.runtimeClasspath
val loadedByPaper = configurations.create("loadedByPaper") {
    isCanBeConsumed = false
    isCanBeResolved = true
    pluginLibraries.forEach { dependencies.add(project.dependencies.create(it.toString())) }
    providedByPaper.forEach { exclude(group = it) }
}
// What is put into the jar: the modules of the project and all libraries that the loader does not
// load.
val bundledFiles = provider {
    val loaded = loadedByPaper.resolvedConfiguration.resolvedArtifacts
        .map { it.moduleVersion.id.module }.toSet()
    runtimeClasspath.get().resolvedConfiguration.resolvedArtifacts
        .filter { it.moduleVersion.id.module !in loaded }
        .map { it.file }
}

val libraryList = layout.buildDirectory.file("generated/runtime-libraries/replay-libraries.txt")
val writeLibraryList = tasks.register("writeLibraryList") {
    val coordinates = pluginLibraries.map { "${it.module}:${it.versionConstraint.requiredVersion}" }
    inputs.property("coordinates", coordinates)
    inputs.property("providedByPaper", providedByPaper)
    outputs.file(libraryList)
    doLast {
        val file = libraryList.get().asFile
        file.parentFile.mkdirs()
        file.writeText((coordinates.map { "library $it" } + providedByPaper.map { "exclude $it" })
                .joinToString("\n", postfix = "\n"))
    }
}

tasks.processResources {
    from(writeLibraryList)
}

val mergedRuntimeServices = layout.buildDirectory.dir("generated/runtime-services")
val mergeRuntimeServices = tasks.register("mergeRuntimeServices") {
    dependsOn(runtimeClasspath)
    inputs.files(bundledFiles)
    outputs.dir(mergedRuntimeServices)
    doLast {
        val providersByService = linkedMapOf<String, LinkedHashSet<String>>()
        bundledFiles.get().filter { it.isFile }.forEach { classpathEntry ->
            zipTree(classpathEntry)
                    .matching { include("META-INF/services/*") }
                    .files
                    .filter { it.isFile }
                    .forEach { serviceFile ->
                        val providers = providersByService.computeIfAbsent(serviceFile.name) {
                            linkedSetOf()
                        }
                        serviceFile.readLines()
                                .map(String::trim)
                                .filter { it.isNotEmpty() && !it.startsWith("#") }
                                .forEach(providers::add)
                    }
        }

        val outputRoot = mergedRuntimeServices.get().asFile
        outputRoot.deleteRecursively()
        providersByService.forEach { (serviceName, providers) ->
            val output = outputRoot.resolve("META-INF/services/$serviceName")
            output.parentFile.mkdirs()
            output.writeText(providers.joinToString("\n", postfix = "\n"))
        }
    }
}

tasks.named<Jar>("jar") {
    // Paper installs one plugin artifact, so project modules and runtime
    // libraries must be available from the same classloader boundary.
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    dependsOn(runtimeClasspath, mergeRuntimeServices)
    from(bundledFiles.map { files -> files.map { classpathEntry -> zipTree(classpathEntry) } }) {
        exclude("META-INF/MANIFEST.MF")
        exclude("META-INF/services/**")
        exclude("META-INF/*.SF", "META-INF/*.RSA", "META-INF/*.DSA")
    }
    from(mergedRuntimeServices)
    adapters.forEach { (version, adapter) ->
        dependsOn(adapter)
        from(adapter.elements.map { jars -> jars.map { zipTree(it) } }) {
            into("adapters/$version")
            exclude("META-INF/MANIFEST.MF", "META-INF/LICENSE", "META-INF/NOTICE")
        }
    }
}
