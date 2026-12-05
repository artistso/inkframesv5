import org.gradle.api.tasks.testing.Test

// Pure-Kotlin domain model (brushes, layers, timeline, scenes, project codec).
// Exposes core-common types through its public API, so core-common is an `api`
// dependency rather than `implementation`.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Target JVM 17 bytecode to match the Android modules and the CI JDK.
// Pin the Java task as well so a newer local JDK does not leave compileJava on 21
// while compileKotlin stays on 17.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    kotlinOptions.jvmTarget = "17"
}

dependencies {
    api(project(":core-common"))
    implementation(libs.kotlin.stdlib)
    testImplementation(libs.junit)
}

// Historical browser archive and session fixtures are part of the model suite again.
// `legacyWebTest` remains a focused alias for the compatibility workflow.
tasks.register<Test>("legacyWebTest") {
    group = "verification"
    description = "Runs archived browser-era archive and session compatibility fixtures."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    include("com/inkframe/core/model/web/**")
    shouldRunAfter(tasks.named("test"))
}
