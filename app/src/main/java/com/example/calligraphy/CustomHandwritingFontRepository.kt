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
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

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

    private fun toJson(fonts: List<CustomHandwritingFont>): JSONArray {
        val rootArr = JSONArray()
        for (font in fonts) {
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
            rootArr.put(
                JSONObject()
                    .put("id", font.id)
                    .put("name", font.name)
                    .put("isImportedTtf", font.isImportedTtf)
                    .put("ttfFilePath", font.ttfFilePath ?: JSONObject.NULL)
                    .put("strokeWeightScale", font.strokeWeightScale.toDouble())
                    .put("createdAt", font.createdAt)
                    .put("glyphs", glyphsObj),
            )
        }
        return rootArr
    }

    /** Writes to a temporary file first, so a crash mid-write can't destroy every saved font. */
    private fun persistAllToDisk(fonts: List<CustomHandwritingFont>) {
        runCatching {
            val temp = File(fontsDir, "fonts_index.json.tmp")
            temp.writeText(toJson(fonts).toString())
            if (!temp.renameTo(indexFile)) {
                indexFile.writeText(temp.readText())
                temp.delete()
            }
        }.onFailure {
            Log.e(TAG, "Failed saving custom handwriting fonts", it)
        }
    }

    fun writeTo(zip: ZipOutputStream) {
        val fonts = _customFonts.value
        if (fonts.isEmpty()) return
        for (font in fonts) {
            val file = font.ttfFilePath?.let(::File)?.takeIf { it.exists() } ?: continue
            zip.putNextEntry(ZipEntry("fonts/${font.id}.font"))
            file.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
        zip.putNextEntry(ZipEntry("fonts/index.json"))
        zip.write(toJson(fonts).toString().toByteArray())
        zip.closeEntry()
    }

    /** Adds fonts from a backup that are not on this device yet. Returns how many were added. */
    fun readFrom(files: Map<String, ByteArray>): Int {
        val index = files["fonts/index.json"] ?: return 0
        val known = _customFonts.value.map { it.id }.toSet()
        val restored = parseFonts(JSONArray(String(index))) { id, _ ->
            val bytes = files["fonts/$id.font"] ?: return@parseFonts null
            // The id becomes a file name, so only accept what this app generates.
            if (!id.matches(Regex("[0-9a-fA-F-]{8,64}"))) return@parseFonts null
            val target = File(ttfDir, "$id.ttf")
            target.writeBytes(bytes)
            target.absolutePath
        }.filterNot { it.id in known }
        if (restored.isNotEmpty()) {
            val updated = _customFonts.value + restored
            persistAllToDisk(updated)
            _customFonts.value = updated
        }
        return restored.size
    }

    private fun loadAllFromDisk(): List<CustomHandwritingFont> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            parseFonts(JSONArray(indexFile.readText())) { _, storedPath ->
                storedPath?.takeIf { File(it).exists() }
            }
        }.onFailure {
            Log.e(TAG, "Failed loading custom handwriting fonts", it)
        }.getOrDefault(emptyList())
    }

    /** @param locateFontFile maps (font id, stored path) to a usable file path, or null when the file is missing. */
    private fun parseFonts(
        arr: JSONArray,
        locateFontFile: (String, String?) -> String?,
    ): List<CustomHandwritingFont> {
        val out = mutableListOf<CustomHandwritingFont>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").ifBlank { continue }
            val isImported = obj.optBoolean("isImportedTtf", false)
            val storedPath = if (obj.isNull("ttfFilePath")) null else obj.optString("ttfFilePath").ifBlank { null }
            val ttfPath = if (isImported) locateFontFile(id, storedPath) ?: continue else null

            val glyphs = mutableMapOf<String, List<List<PointF>>>()
            val glyphsObj = obj.optJSONObject("glyphs")
            for (ch in glyphsObj?.keys() ?: emptyList<String>().iterator()) {
                val strokesArr = glyphsObj?.optJSONArray(ch) ?: continue
                val strokes = (0 until strokesArr.length()).mapNotNull { s ->
                    val ptsArr = strokesArr.optJSONArray(s) ?: return@mapNotNull null
                    (0 until ptsArr.length())
                        .mapNotNull { p -> ptsArr.optJSONArray(p)?.takeIf { it.length() >= 2 } }
                        .map { PointF(it.optDouble(0).toFloat(), it.optDouble(1).toFloat()) }
                        .ifEmpty { null }
                }
                if (strokes.isNotEmpty()) glyphs[ch] = strokes
            }
            out.add(
                CustomHandwritingFont(
                    id = id,
                    name = obj.optString("name", "My Handwriting"),
                    isImportedTtf = isImported,
                    ttfFilePath = ttfPath,
                    glyphs = glyphs,
                    strokeWeightScale = obj.optDouble("strokeWeightScale", 1.0).toFloat(),
                    createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                ),
            )
        }
        return out
    }
}
