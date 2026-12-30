package com.bitwarden.network.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString.Companion.decodeHex
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException

class MessagePackReaderTest {
    @Test
    fun `readMessagePack should read each kind of value`() {
        val expectedByHex = mapOf(
            "05" to "5",
            "ff" to "-1",
            "c0" to "null",
            "c2" to "false",
            "c3" to "true",
            "ccff" to "255",
            "cdffff" to "65535",
            "ceffffffff" to "4294967295",
            "cf0000000100000000" to "4294967296",
            "d080" to "-128",
            "d18000" to "-32768",
            "d280000000" to "-2147483648",
            "d3ffffffff00000000" to "-4294967296",
            "ca3fc00000" to "1.5",
            "cb3ff8000000000000" to "1.5",
            "a26869" to "\"hi\"",
            "d9026869" to "\"hi\"",
            "da00026869" to "\"hi\"",
            "db000000026869" to "\"hi\"",
            "920102" to "[1,2]",
            "dc00020102" to "[1,2]",
            "dd000000020102" to "[1,2]",
            "81a16101" to "{\"a\":1}",
            "de0001a16101" to "{\"a\":1}",
            "df00000001a16101" to "{\"a\":1}",
            // Binary data and unknown extensions are skipped.
            "92c402ffff01" to "[null,1]",
            "92d405ff01" to "[null,1]",
            "92c70205ffff01" to "[null,1]",
        )

        expectedByHex.forEach { (hex, expected) ->
            assertEquals(
                Json.parseToJsonElement(expected),
                Json.parseToJsonElement(hex.decodeHex().readMessagePack().toString()),
                hex,
            )
        }
    }

    @Test
    fun `readMessagePack should read each size of timestamp as text`() {
        assertEquals(
            JsonPrimitive("2023-10-27T12:00:00.0000000Z"),
            "d6ff653ba640".decodeHex().readMessagePack(),
        )
        assertEquals(
            JsonPrimitive("2023-10-27T12:00:00.5000000Z"),
            "d7ff77359400653ba640".decodeHex().readMessagePack(),
        )
        assertEquals(
            JsonPrimitive("2023-10-27T12:00:00.5000000Z"),
            "c70cff1dcd650000000000653ba640".decodeHex().readMessagePack(),
        )
    }

    @Test
    fun `readMessagePack should fail on data that isn't one whole value`() {
        listOf(
            "",
            // Cut short.
            "a5686f",
            "ddffffffff01",
            // Not a type.
            "c1",
            // More than one value.
            "0101",
            // Not a timestamp.
            "d5ff0000",
            // Nested without end.
            "91".repeat(1000),
        )
            .forEach { hex ->
                assertThrows<IOException>(hex) { hex.decodeHex().readMessagePack() }
            }
    }
}
