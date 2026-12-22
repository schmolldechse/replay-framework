plugins {
    `java-library`
}

dependencies {
    api(project(":replay-adapter:api"))
    compileOnly(libs.paper.api)
    // The server's own Netty; channel handlers are version-independent.
    compileOnly(libs.netty.transport)
    // The agent's jar provides these classes on the bootstrap class path, so
    // the plugin must not bring a copy.
    compileOnly(project(":replay-adapter:server-hook"))
    testImplementation(project(":replay-adapter:server-hook"))
    testImplementation(libs.paper.api)
    testImplementation(libs.netty.transport)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    systemProperty("replay.projectDir", rootProject.projectDir.absolutePath)
    // The packet drift check reads the packet classes of the version modules.
    inputs.files(rootProject.fileTree("replay-adapter") {
        include("paper-*_*/packet-differences.txt")
        include("paper-*_*/src/main/java/**/definition/**")
    }).withPathSensitivity(PathSensitivity.RELATIVE)
}
