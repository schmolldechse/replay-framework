plugins {
    `java-library`
}

dependencies {
    implementation(project(":replay-storage:api"))
    implementation(libs.aws.s3) {
        // Its Netty is the one of Paper, which lacks the HTTP/2 codec this client needs.
        exclude(group = "software.amazon.awssdk", module = "netty-nio-client")
    }
    implementation(libs.aws.apache5.client)
    testImplementation(testFixtures(project(":replay-storage:api")))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.s3mock) {
        // The tests run without Netty, as the plugin does.
        exclude(group = "software.amazon.awssdk", module = "netty-nio-client")
    }
    testRuntimeOnly(libs.junit.platform.launcher)
}
