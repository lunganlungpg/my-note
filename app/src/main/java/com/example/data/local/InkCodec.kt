package com.example.data.local

import com.example.model.Point
import com.example.model.Stroke
import com.example.model.computeBounds
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import kotlin.math.roundToInt
import kotlin.math.roundToLong

class InkDecodeException(message: String) : Exception(message)

/**
 * Compact binary format for handwriting.
 *
 * Pages used to be stored as JSON at roughly 60 bytes per point. Android cannot read a database row
 * larger than 2 MB, so a densely written page stopped opening and took the library down with it.
 * Here each point is a small delta from the previous one (about 4 bytes), and a checksum detects
 * damaged data instead of silently returning an empty page.
 *
 * Layout: magic "LMI", version, stroke count, strokes, CRC-32 of everything before it.
 */
object InkCodec {
    private val MAGIC = byteArrayOf('L'.code.toByte(), 'M'.code.toByte(), 'I'.code.toByte())
    private const val VERSION = 1

    /** Coordinates are kept to 1/16 page unit (0.02 dp), far below what a screen can show. */
    private const val QUANTUM = 16f

    private const val FLAG_HIGHLIGHTER = 1
    private const val FLAG_CALLIGRAPHY = 2
    private const val FLAG_SOLVED_INK = 4
    private const val FLAG_PRESSURE = 8

    fun encode(strokes: List<Stroke>): ByteArray {
        val out = Writer(64 + strokes.sumOf { it.points.size * 5 + 64 })
        out.bytes(MAGIC)
        out.byte(VERSION)
        out.unsigned(strokes.size.toLong())
        for (stroke in strokes) {
            writeStroke(out, stroke)
        }
        val body = out.toByteArray()
        val crc = CRC32().apply { update(body) }.value
        return body + byteArrayOf(
            (crc shr 24).toByte(),
            (crc shr 16).toByte(),
            (crc shr 8).toByte(),
            crc.toByte(),
        )
    }

    fun decode(data: ByteArray): List<Stroke> {
        if (data.size < MAGIC.size + 6) throw InkDecodeException("Ink data is truncated")
        val bodySize = data.size - 4
        val stored = (0 until 4).fold(0L) { acc, i -> (acc shl 8) or (data[bodySize + i].toLong() and 0xFF) }
        if (CRC32().apply { update(data, 0, bodySize) }.value != stored) {
            throw InkDecodeException("Ink data failed its checksum")
        }
        val reader = Reader(data, bodySize)
        for (expected in MAGIC) {
            if (reader.byte() != expected.toInt()) throw InkDecodeException("Not ink data")
        }
        val version = reader.byte()
        if (version != VERSION) throw InkDecodeException("Ink was written by a newer app (format $version)")
        val count = reader.unsigned().toInt()
        val strokes = ArrayList<Stroke>(count.coerceIn(0, 100_000))
        repeat(count) { strokes.add(readStroke(reader)) }
        return strokes
    }

    private fun writeStroke(out: Writer, stroke: Stroke) {
        val hasPressure = stroke.points.any { it.pressure != 1f }
        var flags = 0
        if (stroke.isHighlighter) flags = flags or FLAG_HIGHLIGHTER
        if (stroke.isCalligraphy) flags = flags or FLAG_CALLIGRAPHY
        if (stroke.isSolvedInk) flags = flags or FLAG_SOLVED_INK
        if (hasPressure) flags = flags or FLAG_PRESSURE

        val id = stroke.id.toByteArray(Charsets.UTF_8)
        out.unsigned(id.size.toLong())
        out.bytes(id)
        out.byte(flags)
        out.int32(stroke.color)
        out.int32(stroke.width.toRawBits())
        out.unsigned(stroke.points.size.toLong())

        var lastX = 0L
        var lastY = 0L
        var lastT = 0L
        for (point in stroke.points) {
            val x = quantize(point.x)
            val y = quantize(point.y)
            out.signed(x - lastX)
            out.signed(y - lastY)
            out.signed(point.timestamp - lastT)
            lastX = x
            lastY = y
            lastT = point.timestamp
        }
        if (hasPressure) {
            for (point in stroke.points) {
                out.byte((point.pressure.coerceIn(0f, 1f) * 255f).roundToInt())
            }
        }
    }

    private fun readStroke(reader: Reader): Stroke {
        val id = String(reader.bytes(reader.unsigned().toInt()), Charsets.UTF_8)
        val flags = reader.byte()
        val color = reader.int32()
        val width = Float.fromBits(reader.int32())
        val size = reader.unsigned().toInt()
        if (size < 0 || size > reader.remaining) throw InkDecodeException("Impossible point count")

        val points = ArrayList<Point>(size)
        var x = 0L
        var y = 0L
        var t = 0L
        repeat(size) {
            x += reader.signed()
            y += reader.signed()
            t += reader.signed()
            points.add(Point(x / QUANTUM, y / QUANTUM, t))
        }
        if (flags and FLAG_PRESSURE != 0) {
            for (i in points.indices) {
                points[i] = points[i].copy(pressure = reader.byte() / 255f)
            }
        }
        return Stroke(
            id = id,
            points = points,
            color = color,
            width = width,
            bounds = computeBounds(points),
            isSolvedInk = flags and FLAG_SOLVED_INK != 0,
            isHighlighter = flags and FLAG_HIGHLIGHTER != 0,
            isCalligraphy = flags and FLAG_CALLIGRAPHY != 0,
        )
    }

    private fun quantize(value: Float): Long = if (value.isFinite()) (value * QUANTUM).roundToLong() else 0L

    private class Writer(capacity: Int) {
        private val out = ByteArrayOutputStream(capacity)

        fun byte(value: Int) = out.write(value)

        fun bytes(value: ByteArray) = out.write(value, 0, value.size)

        fun int32(value: Int) {
            out.write(value ushr 24)
            out.write(value ushr 16)
            out.write(value ushr 8)
            out.write(value)
        }

        fun unsigned(value: Long) {
            var rest = value
            while (rest and 0x7FL.inv() != 0L) {
                out.write(((rest and 0x7F) or 0x80).toInt())
                rest = rest ushr 7
            }
            out.write(rest.toInt())
        }

        fun signed(value: Long) = unsigned((value shl 1) xor (value shr 63))

        fun toByteArray(): ByteArray = out.toByteArray()
    }

    private class Reader(private val data: ByteArray, private val end: Int) {
        private var pos = 0
        val remaining: Int get() = end - pos

        fun byte(): Int {
            if (pos >= end) throw InkDecodeException("Ink data ended early")
            return data[pos++].toInt() and 0xFF
        }

        fun bytes(count: Int): ByteArray {
            if (count < 0 || count > remaining) throw InkDecodeException("Ink data ended early")
            return data.copyOfRange(pos, pos + count).also { pos += count }
        }

        fun int32(): Int = (byte() shl 24) or (byte() shl 16) or (byte() shl 8) or byte()

        fun unsigned(): Long {
            var result = 0L
            var shift = 0
            while (shift < 64) {
                val next = byte()
                result = result or ((next and 0x7F).toLong() shl shift)
                if (next and 0x80 == 0) return result
                shift += 7
            }
            throw InkDecodeException("Malformed number in ink data")
        }

        fun signed(): Long {
            val raw = unsigned()
            return (raw ushr 1) xor -(raw and 1)
        }
    }
}
