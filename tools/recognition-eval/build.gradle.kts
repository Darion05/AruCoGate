// Recognition evaluation for P8A (SRS P8A-FR-02 / FR-03). Desktop JVM tool, not part of the app.
// Compiles the app's own detection + graph sources unchanged (see the include list) against the
// desktop OpenCV build, runs them on labelled images and writes a measured report.
//
//   python3 generate_synthetic.py build/synthetic
//   gradle run --args="build/report.md build/synthetic dataset/real"
plugins {
    kotlin("jvm") version "1.9.25"
    application
}

repositories { mavenCentral() }

dependencies {
    implementation("org.openpnp:opencv:4.9.0-0")   // OpenCV Java + native libs for desktop (Linux/macOS/Windows)
}



sourceSets {
    main {
        kotlin {
            srcDir("../../app/src/main/java")
            // P8A's own IR v1 checker (assertIrV1) and its JSON reader, plain Kotlin with no Android or P8B code.
            srcDir("../../app/src/test/java")
            include(
                "eval/**",
                // Pure-Kotlin / OpenCV-only app files: the exact code the app runs on a still.
                "com/arucogate/CircuitScanner.kt",
                "com/arucogate/WireDetect.kt",
                "com/arucogate/WireTuning.kt",
                "com/arucogate/Netlist.kt",
                "com/arucogate/CircuitGraph.kt",
                "com/arucogate/GateLibrary.kt",
                "com/arucogate/Detection.kt",
                "com/arucogate/CaptureState.kt",
                "com/arucogate/TestBoard.kt"
            )
        }
    }
}

application { mainClass.set("eval.RecognitionEvalKt") }

// Checks IR files with P8A's own IR v1 checker: gradle checkIr --args="a.json b.json"
tasks.register<JavaExec>("checkIr") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("eval.CheckIrFilesKt")
}
