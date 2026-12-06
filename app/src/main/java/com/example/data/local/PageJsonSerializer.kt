package com.example.data.local

import android.graphics.PointF
import android.graphics.RectF
import com.example.model.CalligraphyItem
import com.example.model.MathRegion
import com.example.model.Point
import com.example.model.SolveState
import com.example.model.Stroke
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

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
)

class PageJsonSerializer {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val strokeListAdapter = moshi.adapter<List<StrokeDto>>(
        Types.newParameterizedType(List::class.java, StrokeDto::class.java),
    )

    private val regionListAdapter = moshi.adapter<List<MathRegionDto>>(
        Types.newParameterizedType(List::class.java, MathRegionDto::class.java),
    )

    private val calligraphyListAdapter = moshi.adapter<List<CalligraphyItemDto>>(
        Types.newParameterizedType(List::class.java, CalligraphyItemDto::class.java),
    )

    fun encodeStrokes(strokes: List<Stroke>): String {
        val dtos = strokes.map { s ->
            StrokeDto(
                id = s.id,
                points = s.points.map { PointDto(it.x, it.y, it.timestamp) },
                color = s.color,
                width = s.width,
                minX = s.bounds.left,
                minY = s.bounds.top,
                maxX = s.bounds.right,
                maxY = s.bounds.bottom,
                isSolvedInk = s.isSolvedInk,
                isHighlighter = s.isHighlighter,
                isCalligraphy = s.isCalligraphy,
            )
        }
        return strokeListAdapter.toJson(dtos)
    }

    fun decodeStrokes(json: String): List<Stroke> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            strokeListAdapter.fromJson(json).orEmpty().map { dto ->
                Stroke(
                    id = dto.id,
                    points = dto.points.map { Point(it.x, it.y, it.t) },
                    color = dto.color,
                    width = dto.width,
                    bounds = RectF(dto.minX, dto.minY, dto.maxX, dto.maxY),
                    isSolvedInk = dto.isSolvedInk,
                    isHighlighter = dto.isHighlighter,
                    isCalligraphy = dto.isCalligraphy,
                )
            }
        }.getOrDefault(emptyList())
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
                val restoredState = if (parsedState == SolveState.SOLVING || parsedState == SolveState.DEBOUNCING) {
                    SolveState.IDLE
                } else {
                    parsedState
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
                )
            }
        }.getOrDefault(emptyList())
    }
}
