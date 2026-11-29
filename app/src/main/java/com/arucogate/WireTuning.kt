package com.arucogate

// All distances are multiples of the marker's side length, so they
// work at any camera distance.
object WireTuning {
    const val LINK_GAP = 0.5f
    const val GATE_REACH = 1.5f
    const val MIN_SEGMENT = 0.5f
    const val HEAD_ON_COS = 0.8f   // wire must aim within about 37° of the marker's centre
    // Two pieces of one wire really meet (a corner or a branch) when an end of one is this close to the other.
    // Smaller than LINK_GAP, so two separate wires that are merely close are not taken as joined.
    const val JOIN_TOL = 0.3f
    // A wire end is open (a circuit port) when it is at least this far from every other piece of its wire.
    const val FREE_END_CLEAR = 1.0f
}
