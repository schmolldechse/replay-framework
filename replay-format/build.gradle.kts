plugins {
    `java-library`
}

dependencies {
    // A track type says how its descriptions are written, so the codecs are part of the API.
    api(project(":replay-document"))
    implementation(libs.zstd.jni)
    // Only to compare bytes with what the format wrote before the document kit.
    testImplementation(libs.gson)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}

// The internal package is shared between the artifact packages but is not API.
tasks.javadoc {
    exclude("**/internal/**")
}
