plugins {
    `java-library`
}

dependencies {
    implementation(libs.gson)
    implementation(libs.zstd.jni)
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
