plugins {
    `java-library`
}

// Turns the images of a layout into a resource pack part. Plain Java, run by a build.
dependencies {
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}
