// Pure Kotlin/JVM module — no Android dependency, so it's testable on any JVM (as demonstrated
// by the smoke-test run in README.md) and reusable if Instant ever ships a non-Android client.
plugins {
    id("org.jetbrains.kotlin.jvm")
}

dependencies {

    implementation(project(":core:model"))
    implementation(project(":core:crypto"))
    implementation(project(":core:protocol"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
}

tasks.test {
    useJUnitPlatform()
}

kotlin {
    jvmToolchain(17)
}
