package com.example

/** Temporary: switches parts of the drawing off, to find out which one ends the emulator. */
object Probe {
    @Volatile var off: String = ""
    fun without(what: String): Boolean = what in off
}
