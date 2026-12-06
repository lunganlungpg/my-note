package com.example.calligraphy

import android.content.Context
import android.graphics.PointF
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.example.model.CustomHandwritingFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private const val TAG = "CustomFontRepo"

/**
 * Local storage repository for user-created personal handwriting fonts:
 * 1) Drawn stroke-by-stroke vector fonts created inside the in-app Font Studio.
 * 2) Imported .ttf / .otf handwriting font files via zero-permission Android SAF.
 */
class CustomHandwritingFontRepository(context: Context) {

    private val appContext = context.applicationContext
    private val fontsDir = File(appContext.filesDir, "custom_fonts").apply { mkdirs() }
    private val ttfDir = File(appContext.filesDir, "imported_fonts").apply { mkdirs() }
    private val indexFile = File(fontsDir, "fonts_index.json")

    private val _customFonts = MutableStateFlow<List<CustomHandwritingFont>>(loadAllFromDisk())
    val customFonts: StateFlow<List<CustomHandwritingFont>> = _customFonts.asStateFlow()

    fun getFontByFontId(fontId: String): CustomHandwritingFont? {
        return _customFonts.value.firstOrNull { it.fontId == fontId }
    }

    suspend fun saveDrawnFont(
        existingId: String?,
        name: String,
        glyphs: Map<String, List<List<PointF>>>,
        strokeWeightScale: Float = 1.0f,
    ): CustomHandwritingFont = withContext(Dispatchers.IO) {
        val cleanName = name.trim().ifEmpty { "My Handwriting" }
        val id = existingId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val font = CustomHandwritingFont(
            id = id,
            name = cleanName,
            isImportedTtf = false,
            ttfFilePath = null,
            glyphs = glyphs,
            strokeWeightScale = strokeWeightScale.coerceIn(0.6f, 2.0f),
            createdAt = System.currentTimeMillis(),
        )
        val updated = _customFonts.value.filterNot { it.id == id } + font
        persistAllToDisk(updated)
        _customFonts.value = updated
        font
    }

    suspend fun importFontFile(uri: Uri): Result<CustomHandwritingFont> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = resolveDisplayName(uri)
            val baseName = displayName
                .substringBeforeLast('.')
                .replace('_', ' ')
                .replace('-', ' ')
                .trim()
                .ifEmpty { "My Custom Font" }

            val ext = displayName.substringAfterLast('.', "ttf").lowercase()
                .takeIf { it == "ttf" || it == "otf" } ?: "ttf"

            val id = UUID.randomUUID().toString()
            val outFile = File(ttfDir, "$id.$ext")
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: error("Could not read selected font file")

            // Validate that Android can load this font file
            val testTypeface = runCatching { Typeface.createFromFile(outFile) }.getOrNull()
            if (testTypeface == null) {
                outFile.delete()
                error("File is not a valid .ttf or .otf font")
            }

            val font = CustomHandwritingFont(
                id = id,
                name = baseName,
                isImportedTtf = true,
                ttfFilePath = outFile.absolutePath,
                glyphs = emptyMap(),
                createdAt = System.currentTimeMillis(),
            )
            val updated = _customFonts.value + font
            persistAllToDisk(updated)
            _customFonts.value = updated
            font
        }
    }

    suspend fun deleteFont(fontId: String) = withContext(Dispatchers.IO) {
        val target = _customFonts.value.firstOrNull { it.id == fontId || it.fontId == fontId } ?: return@withContext
        target.ttfFilePath?.let { path ->
            runCatching { File(path).delete() }
        }
        val updated = _customFonts.value.filterNot { it.id == target.id }
        persistAllToDisk(updated)
        _customFonts.value = updated
    }

    private fun resolveDisplayName(uri: Uri): String {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull().orEmpty().ifBlank { "CustomFont.ttf" }
    }

    private fun persistAllToDisk(fonts: List<CustomHandwritingFont>) {
        runCatching {
            val rootArr = JSONArray()
            for (font in fonts) {
                val obj = JSONObject()
                    .put("id", font.id)
                    .put("name", font.name)
                    .put("isImportedTtf", font.isImportedTtf)
                    .put("ttfFilePath", font.ttfFilePath ?: JSONObject.NULL)
                    .put("strokeWeightScale", font.strokeWeightScale.toDouble())
                    .put("createdAt", font.createdAt)

                val glyphsObj = JSONObject()
                for ((charKey, strokes) in font.glyphs) {
                    val strokesArr = JSONArray()
                    for (stroke in strokes) {
                        val ptsArr = JSONArray()
                        for (pt in stroke) {
                            ptsArr.put(JSONArray().put(pt.x.toDouble()).put(pt.y.toDouble()))
                        }
                        strokesArr.put(ptsArr)
                    }
                    glyphsObj.put(charKey, strokesArr)
                }
                obj.put("glyphs", glyphsObj)
                rootArr.put(obj)
            }
            indexFile.writeText(rootArr.toString())
        }.onFailure {
            Log.e(TAG, "Failed saving custom handwriting fonts", it)
        }
    }

    private fun loadAllFromDisk(): List<CustomHandwritingFont> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(indexFile.readText())
            val out = mutableListOf<CustomHandwritingFont>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").ifBlank { continue }
                val name = obj.optString("name", "My Handwriting")
                val isImported = obj.optBoolean("isImportedTtf", false)
                val ttfPath = obj.optString("ttfFilePath", "").takeIf { it.isNotBlank() && it != "null" }
                if (isImported && (ttfPath == null || !File(ttfPath).exists())) continue

                val glyphsMap = mutableMapOf<String, List<List<PointF>>>()
                val glyphsObj = obj.optJSONObject("glyphs")
                if (glyphsObj != null) {
                    val keys = glyphsObj.keys()
                    while (keys.hasNext()) {
                        val ch = keys.next()
                        val strokesArr = glyphsObj.optJSONArray(ch) ?: continue
                        val strokesList = mutableListOf<List<PointF>>()
                        for (s in 0 until strokesArr.length()) {
                            val ptsArr = strokesArr.optJSONArray(s) ?: continue
                            val pts = mutableListOf<PointF>()
                            for (p in 0 until ptsArr.length()) {
                                val pair = ptsArr.optJSONArray(p) ?: continue
                                if (pair.length() >= 2) {
                                    pts.add(PointF(pair.optDouble(0).toFloat(), pair.optDouble(1).toFloat()))
                                }
                            }
                            if (pts.isNotEmpty()) strokesList.add(pts)
                        }
                        if (strokesList.isNotEmpty()) glyphsMap[ch] = strokesList
                    }
                }
                out.add(
                    CustomHandwritingFont(
                        id = id,
                        name = name,
                        isImportedTtf = isImported,
                        ttfFilePath = ttfPath,
                        glyphs = glyphsMap,
                        strokeWeightScale = obj.optDouble("strokeWeightScale", 1.0).toFloat(),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                    ),
                )
            }
            out
        }.onFailure {
            Log.e(TAG, "Failed loading custom handwriting fonts", it)
        }.getOrDefault(emptyList())
    }
}
