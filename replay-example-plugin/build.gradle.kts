plugins {
    `java-library`
}

dependencies {
    compileOnly(project(":replay-api"))
    compileOnly(libs.paper.api)
}

tasks.processResources {
    filesMatching("paper-plugin.yml") {
        expand("frameworkVersion" to project.version)
    }
}
