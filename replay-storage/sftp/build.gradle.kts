plugins {
    `java-library`
}

dependencies {
    implementation(project(":replay-storage:api"))
    implementation(libs.sshj)
    testImplementation(testFixtures(project(":replay-storage:api")))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.sshd.sftp)
    testRuntimeOnly(libs.junit.platform.launcher)
}
