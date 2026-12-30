package com.bitwarden.network.util

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okio.Buffer
import okio.ByteString
import java.io.IOException
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private const val MAX_DEPTH: Int = 32
private const val BYTE_MASK: Int = 0xff
private const val SHORT_MASK: Int = 0xffff
private const val INT_MASK: Long = 0xffffffffL
private const val EXTENSION_TYPE_TIMESTAMP: Int = -1
private const val TIMESTAMP_32_SIZE: Long = 4L
private const val TIMESTAMP_64_SIZE: Long = 8L
private const val TIMESTAMP_96_SIZE: Long = 12L
private const val TIMESTAMP_64_SECONDS_BITS: Int = 34

/**
 * Seven decimal places, as the server uses in its JSON.
 */
private val TIMESTAMP_FORMATTER: DateTimeFormatter = DateTimeFormatter
    .ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSSSXXX")
    .withZone(ZoneOffset.UTC)

/**
 * Reads this [MessagePack](https://github.com/msgpack/msgpack/blob/master/spec.md) value as JSON.
 *
 * Timestamps become text. Binary data and unknown extensions have no JSON form, and become `null`.
 *
 * @throws IOException if this isn't one valid value.
 */
@Throws(IOException::class)
internal fun ByteString.readMessagePack(): JsonElement {
    val buffer = Buffer().write(this)
    val element = buffer.readValue(depth = 0)
    if (!buffer.exhausted()) throw IOException("Unexpected data after a MessagePack value")
    return element
}

@Suppress("CyclomaticComplexMethod", "MagicNumber")
private fun Buffer.readValue(depth: Int): JsonElement {
    if (depth > MAX_DEPTH) throw IOException("MessagePack value is nested too deeply")
    return when (val type = readUnsignedByte()) {
        in 0x00..0x7f -> JsonPrimitive(type)
        in 0x80..0x8f -> readMap(size = (type and 0x0f).toLong(), depth = depth)
        in 0x90..0x9f -> readArray(size = (type and 0x0f).toLong(), depth = depth)
        in 0xa0..0xbf -> readText(size = (type and 0x1f).toLong())
        0xc0 -> JsonNull
        0xc2 -> JsonPrimitive(false)
        0xc3 -> JsonPrimitive(true)
        0xc4 -> skipBinary(size = readUnsignedByte().toLong())
        0xc5 -> skipBinary(size = readUnsignedShort().toLong())
        0xc6 -> skipBinary(size = readUnsignedInt())
        0xc7 -> readExtension(size = readUnsignedByte().toLong())
        0xc8 -> readExtension(size = readUnsignedShort().toLong())
        0xc9 -> readExtension(size = readUnsignedInt())
        0xca -> JsonPrimitive(Float.fromBits(readInt()))
        0xcb -> JsonPrimitive(Double.fromBits(readLong()))
        0xcc -> JsonPrimitive(readUnsignedByte())
        0xcd -> JsonPrimitive(readUnsignedShort())
        0xce -> JsonPrimitive(readUnsignedInt())
        // Nothing the server sends is too large for a signed number.
        0xcf -> JsonPrimitive(readLong())
        0xd0 -> JsonPrimitive(readByte())
        0xd1 -> JsonPrimitive(readShort())
        0xd2 -> JsonPrimitive(readInt())
        0xd3 -> JsonPrimitive(readLong())
        in 0xd4..0xd8 -> readExtension(size = 1L shl (type - 0xd4))
        0xd9 -> readText(size = readUnsignedByte().toLong())
        0xda -> readText(size = readUnsignedShort().toLong())
        0xdb -> readText(size = readUnsignedInt())
        0xdc -> readArray(size = readUnsignedShort().toLong(), depth = depth)
        0xdd -> readArray(size = readUnsignedInt(), depth = depth)
        0xde -> readMap(size = readUnsignedShort().toLong(), depth = depth)
        0xdf -> readMap(size = readUnsignedInt(), depth = depth)
        in 0xe0..0xff -> JsonPrimitive(type - 0x100)
        else -> throw IOException("Unknown MessagePack type")
    }
}

private fun Buffer.readUnsignedByte(): Int = readByte().toInt() and BYTE_MASK

private fun Buffer.readUnsignedShort(): Int = readShort().toInt() and SHORT_MASK

private fun Buffer.readUnsignedInt(): Long = readInt().toLong() and INT_MASK

private fun Buffer.readText(size: Long): JsonElement = JsonPrimitive(readUtf8(byteCount = size))

private fun Buffer.skipBinary(size: Long): JsonElement {
    skip(byteCount = size)
    return JsonNull
}

// The sizes below come from the server, so nothing is set aside for them ahead of time. A size
// that is too large fails when the data runs out.
private fun Buffer.readArray(size: Long, depth: Int): JsonElement {
    val elements = mutableListOf<JsonElement>()
    for (index in 0 until size) {
        elements += readValue(depth = depth + 1)
    }
    return JsonArray(elements)
}

private fun Buffer.readMap(size: Long, depth: Int): JsonElement {
    val entries = mutableMapOf<String, JsonElement>()
    for (index in 0 until size) {
        val key = readValue(depth = depth + 1) as? JsonPrimitive
            ?: throw IOException("Unsupported MessagePack key")
        entries[key.content] = readValue(depth = depth + 1)
    }
    return JsonObject(entries)
}

private fun Buffer.readExtension(size: Long): JsonElement {
    val type = readByte().toInt()
    val data = Buffer().also { it.write(source = this, byteCount = size) }
    if (type != EXTENSION_TYPE_TIMESTAMP) return JsonNull
    val instant = try {
        when (size) {
            TIMESTAMP_32_SIZE -> Instant.ofEpochSecond(data.readUnsignedInt())
            TIMESTAMP_64_SIZE -> {
                val value = data.readLong()
                Instant.ofEpochSecond(
                    value and ((1L shl TIMESTAMP_64_SECONDS_BITS) - 1),
                    value ushr TIMESTAMP_64_SECONDS_BITS,
                )
            }

            TIMESTAMP_96_SIZE -> {
                val nanoseconds = data.readUnsignedInt()
                Instant.ofEpochSecond(data.readLong(), nanoseconds)
            }

            else -> throw IOException("Unknown MessagePack timestamp")
        }
    } catch (e: DateTimeException) {
        throw IOException("MessagePack timestamp is out of range", e)
    }
    return JsonPrimitive(TIMESTAMP_FORMATTER.format(instant))
}
