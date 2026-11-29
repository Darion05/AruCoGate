package com.arucogate

/** A captured still. Abstract so the ViewModel can be unit-tested without android.graphics.Bitmap. */
interface Photo {
    val width: Int
    val height: Int
}

/**
 * Capture → review → export flow (SRS P8A-FR-01, FR-06..09).
 *
 *  Previewing --shutter--> Capturing --> Detecting --> Reviewing --Approve--> Exporting --Confirm--> Exported
 *                                             |             |
 *                                             v             +--Retake/Back--> Previewing (nothing written)
 *                                       DetectionFailed --Retake/Back--> Previewing
 */
sealed interface CaptureState {
    /** Live camera preview; shutter enabled. */
    object Previewing : CaptureState

    /** Still capture in progress; shutter disabled. */
    object Capturing : CaptureState

    data class Detecting(val photo: Photo) : CaptureState

    /** [warningsAcknowledged]: the user ticked "export with these warnings" (needed when the graph has warnings). */
    data class Reviewing(
        val photo: Photo,
        val detection: Detection,
        val warningsAcknowledged: Boolean = false
    ) : CaptureState

    data class DetectionFailed(
        val photo: Photo,
        val detection: Detection?,
        val problem: DetectionProblem
    ) : CaptureState

    data class Exporting(
        val photo: Photo,
        val detection: Detection,
        val entityName: String,
        val nameError: String?,
        val writing: Boolean = false,
        val writeError: String? = null
    ) : CaptureState

    data class Exported(
        val filePath: String,
        val entityName: String,
        val nodeCount: Int,
        val edgeCount: Int,
        val warningCount: Int = 0
    ) : CaptureState
}
