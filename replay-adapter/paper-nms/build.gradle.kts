plugins {
    `java-library`
    `java-test-fixtures`
    alias(libs.plugins.paperweight.userdev)
}

// The adapter code that is the same for every Minecraft version. Each version
// module compiles these sources again, against its own Paper, and only that
// result is shipped. Here they are compiled against the newest version, so that
// the module stands on its own in the build and in an IDE.
val newest = project(":replay-adapter:paper-26_3")

val mainSources = configurations.consumable("mainSources")
val testSources = configurations.consumable("testSources")
artifacts {
    sourceSets.main.get().java.srcDirs.forEach { add(mainSources.name, it) }
    sourceSets.test.get().java.srcDirs.forEach { add(testSources.name, it) }
}

dependencies {
    implementation(project(":replay-adapter:api"))
    implementation(project(":replay-adapter:paper-common"))
    compileOnly(project(":replay-adapter:server-hook"))
    paperweight.paperDevBundle(libs.versions.paper263.get())
    testFixturesImplementation(project(":replay-adapter:api"))
    // The tests of the packets need a version that defines them.
    testImplementation(newest)
    testImplementation(testFixtures(newest))
    testImplementation(libs.junit.jupiter)
    testImplementation(testFixtures(project(":replay-format")))
    testImplementation(testFixtures(project(":replay-adapter:api")))
    testImplementation(testFixtures(project(":replay-adapter:server-hook")))
    testRuntimeOnly(libs.junit.platform.launcher)
}

// The version modules run these tests, each against its own packets. Here they
// run only when somebody asks for them, such as an IDE for a single test.
val asked = gradle.startParameter.taskNames.any { it.endsWith("paper-nms:test") }
tasks.test {
    onlyIf("the version modules run the shared tests") { asked }
}

paperweight.reobfArtifactConfiguration =
    io.papermc.paperweight.userdev.ReobfArtifactConfiguration.MOJANG_PRODUCTION
