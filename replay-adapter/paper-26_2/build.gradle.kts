plugins {
    `java-library`
    `java-test-fixtures`
    alias(libs.plugins.paperweight.userdev)
}

// This module owns what depends on Minecraft 26.2: its packets and its access to
// what the version names or shapes differently. The rest of the adapter is the
// module paper-nms, whose sources are compiled here against this version's Paper.
val nmsSources = configurations.dependencyScope("nmsSources")
val nmsTestSources = configurations.dependencyScope("nmsTestSources")
val nmsSourcePath = configurations.resolvable("nmsSourcePath") { extendsFrom(nmsSources.get()) }
val nmsTestSourcePath = configurations.resolvable("nmsTestSourcePath") { extendsFrom(nmsTestSources.get()) }

// -Ppaper262=<build> runs the adapter's tests against another build, such as a hotfix.
val paperBuild = providers.gradleProperty("paper262").orElse(libs.versions.paper262)

dependencies {
    val shared = project(":replay-adapter:paper-nms")
    // Without the shared classes, which were compiled against another version.
    val sharedFixtures = testFixtures(shared) as ModuleDependency
    sharedFixtures.isTransitive = false

    nmsSources(project(shared.path, "mainSources"))
    nmsTestSources(project(shared.path, "testSources"))
    // The sources win over these classes; an IDE needs them to resolve the module.
    compileOnly(shared)

    implementation(project(":replay-adapter:api"))
    implementation(project(":replay-adapter:paper-common"))
    compileOnly(project(":replay-adapter:server-hook"))
    paperweight.paperDevBundle(paperBuild.get())
    testFixturesCompileOnly(sharedFixtures)
    testFixturesImplementation(project(":replay-adapter:api"))
    testImplementation(sharedFixtures)
    testImplementation(libs.junit.jupiter)
    testImplementation(testFixtures(project(":replay-format")))
    testImplementation(testFixtures(project(":replay-adapter:api")))
    testImplementation(testFixtures(project(":replay-adapter:server-hook")))
    testRuntimeOnly(libs.junit.platform.launcher)
}

configurations.testFixturesCompileOnly {
    extendsFrom(configurations.mojangMappedServer.get())
}

tasks.compileJava {
    source(nmsSourcePath)
}

tasks.compileTestJava {
    source(nmsTestSourcePath)
}

tasks.named<Jar>("sourcesJar") {
    from(nmsSourcePath)
}

paperweight.reobfArtifactConfiguration =
    io.papermc.paperweight.userdev.ReobfArtifactConfiguration.MOJANG_PRODUCTION
