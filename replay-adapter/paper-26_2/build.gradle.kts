plugins {
    `java-library`
    alias(libs.plugins.paperweight.userdev)
}

dependencies {
    implementation(project(":replay-adapter:api"))
    implementation(project(":replay-adapter:paper-common"))
    compileOnly(project(":replay-adapter:server-hook"))
    paperweight.paperDevBundle(libs.versions.paper262.get())
    testImplementation(libs.junit.jupiter)
    testImplementation(testFixtures(project(":replay-adapter:api")))
    testImplementation(testFixtures(project(":replay-adapter:server-hook")))
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}

paperweight.reobfArtifactConfiguration =
    io.papermc.paperweight.userdev.ReobfArtifactConfiguration.MOJANG_PRODUCTION
