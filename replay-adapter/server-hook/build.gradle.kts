// Runs inside the server's own class loaders, so it uses the JDK only.
plugins {
    `java-library`
}

dependencies {
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.jar {
    manifest {
        attributes(
            "Agent-Class" to "dev.voldechse.replayframework.hook.HookAgent",
            "Can-Retransform-Classes" to "true",
        )
    }
}

tasks.test {
    useJUnitPlatform()
}
