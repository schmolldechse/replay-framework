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
}
