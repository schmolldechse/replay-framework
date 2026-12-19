plugins {
    `java-library`
}

// The document kit: nodes, codecs, schemas, migrations and formats. It knows
// nothing of Minecraft, so the replay format and tools can use it without the
// plugin API. Gson parses and writes JSON but appears in no public signature.
dependencies {
    implementation(libs.gson)
    // only for Codecs.key(); the kit runs without Adventure on the class path
    compileOnly(libs.paper.api)
    testImplementation(libs.paper.api)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}
