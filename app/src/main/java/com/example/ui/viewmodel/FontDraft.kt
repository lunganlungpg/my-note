package com.example.ui.viewmodel

import android.graphics.PointF
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.model.CustomHandwritingFont

/** A handwriting font while it is being drawn. */
class FontDraft {
    var isOpen by mutableStateOf(false)
        private set
    var fontId: String? = null
        private set
    var name by mutableStateOf(DEFAULT_NAME)
    var weight by mutableFloatStateOf(1f)
    var letter by mutableStateOf(LETTERS.first())
    val glyphs = mutableStateMapOf<String, List<List<PointF>>>()
    private var before: Map<String, List<List<PointF>>> = emptyMap()

    val hasChanges: Boolean get() = glyphs.toMap() != before

    fun start(font: CustomHandwritingFont? = null) {
        fontId = font?.id
        name = font?.name ?: DEFAULT_NAME
        weight = font?.strokeWeightScale ?: 1f
        glyphs.clear()
        font?.let { glyphs.putAll(it.glyphs) }
        before = glyphs.toMap()
        letter = LETTERS.firstOrNull { it !in glyphs } ?: LETTERS.first()
        isOpen = true
    }

    fun close() {
        isOpen = false
        glyphs.clear()
        before = emptyMap()
    }

    fun nextLetter() {
        val i = LETTERS.indexOf(letter)
        letter = LETTERS[(i + 1) % LETTERS.size]
    }

    companion object {
        const val DEFAULT_NAME = "My handwriting"

        /** Digits and signs first: they are what answers are made of. */
        val LETTERS: List<String> = ("0123456789+−×÷=.,()/√π²x" + "abcdefghijklmnopqrstuvwyz" + "ABCDEFGHIJKLMNOPQRSTUVWXYZ" + "?!:'%°").map { it.toString() }
    }
}
