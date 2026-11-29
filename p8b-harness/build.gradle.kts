// P8B desktop verification harness (SRS P8B-FR-05, PR-07, P8B-PLT-04, P8B-IF-03, P8B-DAT-02) and the P8B command line.
// Desktop only: the Android app does not depend on this module, so GHDL code is never packaged in the app
// (SRS P8B-PLT-03, P8B-MTN-03). It uses the same P8B core as the app (P8B-PLT-02).
plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    kotlinOptions.jvmTarget = "1.8"
}

application {
    mainClass.set("com.example.p8b_vhdl_backend.harness.MainKt")
}

dependencies {
    implementation(project(":p8b-core"))

    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
}

tasks.test {
    useJUnitPlatform()
}
