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
    testImplementation(libs.embedded.postgres)
    testImplementation(platform(libs.embedded.postgres.binaries))
    testRuntimeOnly(libs.paper.api)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    // Where the tests unpack PostgreSQL and keep its data; a clean build removes it.
    systemProperty("ot.epg.working-dir", layout.buildDirectory.dir("embedded-postgres").get().asFile.path)
}
