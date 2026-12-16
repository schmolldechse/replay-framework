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
    // The adapter drift check reads the sibling version modules and the
    // allowlist, so changes there must invalidate this test task.
    inputs.dir(rootProject.file("replay-adapter/paper-26_2/src/main"))
    inputs.dir(rootProject.file("replay-adapter/paper-26_3/src/main"))
    inputs.file(rootProject.file("replay-adapter/adapter-drift-allowlist.txt"))
}
