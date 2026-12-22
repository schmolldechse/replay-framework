plugins {
    `java-library`
}

dependencies {
    implementation(project(":replay-api"))
    implementation(project(":replay-core"))
    implementation(project(":replay-storage:api"))
    implementation(libs.guice)
    implementation(libs.hikari)
    implementation(libs.hibernate.core)
    implementation(libs.flyway.core)
    compileOnly(libs.paper.api)
    runtimeOnly(libs.flyway.postgresql)
    runtimeOnly(libs.postgresql)
    testCompileOnly(libs.paper.api)
    testImplementation(project(":replay-format"))
    testImplementation(project(":replay-storage:local"))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.paper.api)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}
