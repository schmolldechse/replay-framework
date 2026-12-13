plugins {
    `java-library`
}

dependencies {
    api(project(":replay-adapter:api"))
    compileOnly(libs.paper.api)
    // The server's own Netty; channel handlers are version-independent.
    compileOnly(libs.netty.transport)
    testImplementation(libs.paper.api)
    testImplementation(libs.netty.transport)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// The agent travels as a file inside the plugin and is loaded from there. It is
// no dependency: its classes must not be visible to the plugin's class loader.
val serverHook = configurations.create("serverHook") {
    isTransitive = false
}
dependencies {
    serverHook(project(":replay-adapter:server-hook"))
}
tasks.processResources {
    from(serverHook) {
        rename { "replay-server-hook.jar" }
    }
}

tasks.test {
    useJUnitPlatform()
    systemProperty("replay.projectDir", rootProject.projectDir.absolutePath)
    // The adapter drift check reads the sibling version modules and the
    // allowlist, so changes there must invalidate this test task.
    inputs.dir(rootProject.file("replay-adapter/paper-26_2/src/main"))
    inputs.dir(rootProject.file("replay-adapter/paper-26_3/src/main"))
    inputs.file(rootProject.file("replay-adapter/adapter-drift-allowlist.txt"))
}
