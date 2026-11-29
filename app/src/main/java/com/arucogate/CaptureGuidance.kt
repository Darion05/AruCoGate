package com.arucogate

/**
 * The on-screen capture guidance (SRS P8A-UR-04): the capture conditions CC-01 to CC-06 and the supported connection-line
 * layout (SRS section 1.3.1.8: touching or crossing lines form one net, separate nets must not touch or cross; branches,
 * tied inputs and a gate output feeding both another gate and a circuit output are supported). Plain Kotlin, so the
 * wording is unit-tested; CaptureScreen only draws it.
 */
val CAPTURE_TIPS: List<String> = listOf(
    "Even indoor light, no flash",                      // CC-01
    "No glare or hard shadows on markers",              // CC-02
    "Plain, light, matte surface; dark wires",          // CC-03
    "All blocks (max 8) and wires in frame",            // CC-04
    "Phone parallel to the board; every marker at least 40 px wide (move closer if the app asks)", // CC-05
    "Hold steady so the photo is sharp"                 // CC-06
)

/** Connection-line layout guidance, shown under the capture conditions. */
val LAYOUT_TIPS: List<String> = listOf(
    "Lines that touch or cross are one wire; keep separate wires apart",
    "Branches, tied inputs, and one output feeding a gate and a circuit output are fine"
)
