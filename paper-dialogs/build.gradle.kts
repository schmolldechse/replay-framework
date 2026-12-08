plugins {
    `java-library`
}

// A dialog toolkit for Paper plugins. It must not depend on any other project of this repository.
dependencies {
    compileOnly(libs.paper.api)
    testImplementation(libs.paper.api)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}
