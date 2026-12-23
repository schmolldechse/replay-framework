plugins {
    `java-library`
    `java-test-fixtures`
}

dependencies {
    // A track type says how its descriptions are written, so the codecs are part of the API.
    api(project(":replay-document"))
    implementation(libs.zstd.jni)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// The internal package is shared between the artifact packages but is not API.
tasks.javadoc {
    exclude("**/internal/**")
}
