plugins {
    `java-library`
    `java-test-fixtures`
}

dependencies {
    api(project(":replay-api"))
    testFixturesImplementation(project(":replay-api"))
    testFixturesImplementation(libs.junit.jupiter)
    testFixturesRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}
