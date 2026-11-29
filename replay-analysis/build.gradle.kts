plugins {
    `java-library`
}

// Analysis of stored replays: depends on replay-format only, so the server
// (report command) and tests can run it without a recording or playback.

dependencies {
    api(project(":replay-format"))
    implementation(libs.gson)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}
