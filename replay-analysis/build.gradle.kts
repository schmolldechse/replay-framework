plugins {
    `java-library`
}

// Analysis of stored replays: depends on replay-format only, so the server
// (report command) and tests can run it without a recording or playback.

dependencies {
    api(project(":replay-format"))
    implementation(project(":replay-document"))
    // Only to compare bytes with what the reports were before the document kit.
    testImplementation(libs.gson)
    testImplementation(testFixtures(project(":replay-format")))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.json.schema.validator)
    testRuntimeOnly(libs.junit.platform.launcher)
}
