// Runs inside the server's own class loaders, so it uses the JDK only.
plugins {
    `java-library`
    `java-test-fixtures`
}

dependencies {
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// The server is started with this jar as its Java agent. Boot-Class-Path is
// resolved against the jar's own location, so the file name is fixed.
tasks.jar {
    val jarName = "replay-server-hook.jar"
    archiveFileName = jarName
    manifest {
        attributes(
            "Premain-Class" to "dev.voldechse.replayframework.hook.HookAgent",
            "Boot-Class-Path" to jarName,
            // The plugin runs with the agent of its own version only.
            "Implementation-Version" to project.version,
        )
    }
}
