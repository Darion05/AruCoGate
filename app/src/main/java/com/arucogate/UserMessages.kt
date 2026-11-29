package com.arucogate

/*
 * Plain-language messages for failures the user can meet outside the recognition and P8B screens (SRS P8A-UR-05: every
 * user-facing error message explains what failed in plain language and gives a practical next action). Plain Kotlin, so
 * the texts are unit-tested on the JVM.
 */

/** Why a still photograph did not come back. */
enum class CaptureFailure {
    /** The camera reported an error and no picture was produced. */
    NOT_TAKEN,
    /** A picture was produced but the app could not decode it. */
    NOT_READABLE
}

/** What failed and what to do, for a failed capture. Shown on the camera screen until it is dismissed or the shutter is pressed again. */
fun captureFailureProblem(failure: CaptureFailure): DetectionProblem = when (failure) {
    CaptureFailure.NOT_TAKEN -> DetectionProblem(
        "The photo could not be taken.",
        "Hold the phone steady and press the shutter again. If it keeps happening, close other apps that use the camera and make sure the phone has free storage space."
    )
    CaptureFailure.NOT_READABLE -> DetectionProblem(
        "The photo was taken but could not be read.",
        "Press the shutter again. If it keeps happening, close other apps to free memory, then try again."
    )
}

/** Shown on the name screen when the circuit file could not be written. [detail] is the system's own wording, kept for the person who has to report it. */
fun saveFailureMessage(detail: String?): String =
    "The circuit file could not be saved${detail?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()}. " +
        "The phone's storage may be full or unavailable. Free some space on the phone, then press Confirm again."
