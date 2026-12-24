plugins {
    `java-library`
}

// Writes the package postgresql.schema from the migrations. It is no part of the plugin.
val schemaGenerator = sourceSets.create("schemaGenerator")

dependencies {
    implementation(project(":replay-api"))
    implementation(project(":replay-core"))
    implementation(project(":replay-storage:api"))
    implementation(libs.guice)
    implementation(libs.hikari)
    implementation(libs.flyway.core)
    implementation(libs.jooq.core)
    compileOnly(libs.paper.api)
    runtimeOnly(libs.flyway.postgresql)
    runtimeOnly(libs.postgresql)

    "schemaGeneratorImplementation"(project(":replay-api"))
    "schemaGeneratorImplementation"(libs.jooq.codegen)
    "schemaGeneratorImplementation"(libs.flyway.core)
    "schemaGeneratorImplementation"(libs.embedded.postgres)
    "schemaGeneratorImplementation"(platform(libs.embedded.postgres.binaries))
    "schemaGeneratorRuntimeOnly"(libs.flyway.postgresql)
    "schemaGeneratorRuntimeOnly"(libs.postgresql)

    testCompileOnly(libs.paper.api)
    testImplementation(project(":replay-format"))
    testImplementation(project(":replay-storage:local"))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.embedded.postgres)
    testImplementation(platform(libs.embedded.postgres.binaries))
    testRuntimeOnly(libs.paper.api)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// Where the build and the tests unpack PostgreSQL and keep its data. A clean build removes it.
val postgresDirectory = layout.buildDirectory.dir("embedded-postgres").get().asFile.path

// The migrations are the only description of the schema. What Java knows about it is generated
// from them, whenever they change, and never checked in.
val generateSchema = tasks.register<JavaExec>("generateSchema") {
    description = "Applies the migrations to an empty PostgreSQL and writes the classes of its tables."
    val migrations = layout.projectDirectory.dir("src/main/resources/db/migration")
    val classes = layout.buildDirectory.dir("generated/sources/schema")
    inputs.dir(migrations).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(classes)
    classpath = schemaGenerator.runtimeClasspath
    mainClass = "dev.voldechse.replayframework.database.postgresql.generator.SchemaGenerator"
    systemProperty("ot.epg.working-dir", postgresDirectory)
    args(migrations.asFile.path, classes.get().asFile.path)
}

sourceSets.main {
    java.srcDir(generateSchema)
}

tasks.javadoc {
    exclude("**/postgresql/schema/**")
}

tasks.test {
    systemProperty("ot.epg.working-dir", postgresDirectory)
}
