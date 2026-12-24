package com.example.data.local

import android.graphics.PointF
import android.graphics.RectF
import com.example.model.AiNote
import com.example.model.CalligraphyItem
import com.example.model.MathRegion
import com.example.model.Point
import com.example.model.SolveState
import com.example.model.Stroke
import com.example.model.computeBounds
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types

@JsonClass(generateAdapter = true)
data class PointDto(
    val x: Float,
    val y: Float,
    val t: Long,
)

@JsonClass(generateAdapter = true)
data class StrokeDto(
    val id: String,
    val points: List<PointDto>,
    val color: Int,
    val width: Float,
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float,
    val isSolvedInk: Boolean = false,
    val isHighlighter: Boolean = false,
    val isCalligraphy: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class MathRegionDto(
    val id: String,
    val eqFirstId: String,
    val eqSecondId: String,
    val anchorX: Float,
    val anchorY: Float,
    val lineHeight: Float,
    val state: String,
    val answerText: String? = null,
    val isMatrix: Boolean = false,
    val matrixRows: List<List<String>> = emptyList(),
    val strokeHash: String = "",
    val clusteredStrokeIds: List<String> = emptyList(),
    val errorMessage: String? = null,
    val hasRightHandSide: Boolean = false,
    val solveLatencyMs: Long? = null,
    val solvedByProvider: String? = null,
    val frameLeft: Float? = null,
    val frameRight: Float? = null,
    val expression: String? = null,
    val checkedOnDevice: Boolean = false,
    val noteText: String? = null,
    val noteLeft: Float = 0f,
    val noteTop: Float = 0f,
    val noteWidth: Float = 0f,
    val noteHeight: Float = 0f,
    val noteStep: Float = 0f,
)

@JsonClass(generateAdapter = true)
data class CalligraphyItemDto(
    val id: String,
    val text: String,
    val anchorX: Float,
    val anchorY: Float,
    val fontSizePx: Float,
    val colorArgb: Int,
    val fontId: String,
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float,
    val wrapWidth: Float? = null,
)

class PageJsonSerializer {
    private val moshi: Moshi = Moshi.Builder().build()

    private val strokeListAdapter = moshi.adapter<List<StrokeDto>>(
        Types.newParameterizedType(List::class.java, StrokeDto::class.java),
    )

    private val regionListAdapter = moshi.adapter<List<MathRegionDto>>(
        Types.newParameterizedType(List::class.java, MathRegionDto::class.java),
    )

    private val calligraphyListAdapter = moshi.adapter<List<CalligraphyItemDto>>(
        Types.newParameterizedType(List::class.java, CalligraphyItemDto::class.java),
    )

    /** Reads ink written by versions before 8. Throws on damaged data so the caller can keep a copy. */
    fun decodeStrokes(json: String): List<Stroke> {
        if (json.isBlank()) return emptyList()
        return strokeListAdapter.fromJson(json).orEmpty().map { dto ->
            val points = dto.points.map { Point(it.x, it.y, it.t) }
            Stroke(
                id = dto.id,
                points = points,
                color = dto.color,
                width = dto.width,
                bounds = computeBounds(points),
                isSolvedInk = dto.isSolvedInk,
                isHighlighter = dto.isHighlighter,
                isCalligraphy = dto.isCalligraphy,
            )
        }
    }

    fun encodeRegions(regions: List<MathRegion>): String {
        val dtos = regions.map { r ->
            MathRegionDto(
                id = r.id,
                eqFirstId = r.equalsStrokeIds.first,
                eqSecondId = r.equalsStrokeIds.second,
                anchorX = r.anchorPoint.x,
                anchorY = r.anchorPoint.y,
                lineHeight = r.lineHeight,
                state = r.state.name,
                answerText = r.answerText,
                isMatrix = r.isMatrix,
                matrixRows = r.matrixRows,
                strokeHash = r.strokeHash,
                clusteredStrokeIds = r.clusteredStrokeIds.toList(),
                errorMessage = r.errorMessage,
                hasRightHandSide = r.hasRightHandSide,
                solveLatencyMs = r.solveLatencyMs,
                solvedByProvider = r.solvedByProvider,
                frameLeft = r.frameLeft,
                frameRight = r.frameRight,
                expression = r.expression,
                checkedOnDevice = r.checkedOnDevice,
                noteText = r.note?.text,
                noteLeft = r.note?.left ?: 0f,
                noteTop = r.note?.top ?: 0f,
                noteWidth = r.note?.width ?: 0f,
                noteHeight = r.note?.height ?: 0f,
                noteStep = r.note?.lineStep ?: 0f,
            )
        }
        return regionListAdapter.toJson(dtos)
    }

    fun decodeRegions(json: String): List<MathRegion> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            regionListAdapter.fromJson(json).orEmpty().map { dto ->
                val parsedState = runCatching { SolveState.valueOf(dto.state) }
                    .getOrDefault(SolveState.PREVIEW)
                val restoredState = when {
                    parsedState != SolveState.SOLVING && parsedState != SolveState.DEBOUNCING -> parsedState
                    // A longer version was on its way; the one that was there is still good
                    !dto.noteText.isNullOrBlank() -> SolveState.ACCEPTED
                    else -> SolveState.IDLE
                }
                MathRegion(
                    id = dto.id,
                    equalsStrokeIds = dto.eqFirstId to dto.eqSecondId,
                    anchorPoint = PointF(dto.anchorX, dto.anchorY),
                    lineHeight = dto.lineHeight,
                    state = restoredState,
                    answerText = dto.answerText,
                    isMatrix = dto.isMatrix,
                    matrixRows = dto.matrixRows,
                    strokeHash = dto.strokeHash,
                    clusteredStrokeIds = dto.clusteredStrokeIds.toSet(),
                    errorMessage = dto.errorMessage,
                    hasRightHandSide = dto.hasRightHandSide,
                    solveLatencyMs = dto.solveLatencyMs,
                    solvedByProvider = dto.solvedByProvider,
                    frameLeft = dto.frameLeft,
                    frameRight = dto.frameRight,
                    expression = dto.expression,
                    checkedOnDevice = dto.checkedOnDevice,
                    note = dto.noteText?.takeIf { it.isNotBlank() && dto.noteWidth > 0f && dto.noteStep > 0f }
                        ?.let { AiNote(it, dto.noteLeft, dto.noteTop, dto.noteWidth, dto.noteHeight, dto.noteStep) },
                )
            }
        }.getOrDefault(emptyList())
    }

    fun encodeCalligraphy(items: List<CalligraphyItem>): String {
        val dtos = items.map { c ->
            CalligraphyItemDto(
                id = c.id,
                text = c.text,
                anchorX = c.anchorPoint.x,
                anchorY = c.anchorPoint.y,
                fontSizePx = c.fontSizePx,
                colorArgb = c.colorArgb,
                fontId = c.fontId,
                minX = c.bounds.left,
                minY = c.bounds.top,
                maxX = c.bounds.right,
                maxY = c.bounds.bottom,
                wrapWidth = c.wrapWidth,
            )
        }
        return calligraphyListAdapter.toJson(dtos)
    }

    fun decodeCalligraphy(json: String): List<CalligraphyItem> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            calligraphyListAdapter.fromJson(json).orEmpty().map { dto ->
                CalligraphyItem(
                    id = dto.id,
                    text = dto.text,
                    anchorPoint = PointF(dto.anchorX, dto.anchorY),
                    fontSizePx = dto.fontSizePx,
                    colorArgb = dto.colorArgb,
                    fontId = dto.fontId,
                    bounds = RectF(dto.minX, dto.minY, dto.maxX, dto.maxY),
                    wrapWidth = dto.wrapWidth,
                )
            }
        }.getOrDefault(emptyList())
    }
}
