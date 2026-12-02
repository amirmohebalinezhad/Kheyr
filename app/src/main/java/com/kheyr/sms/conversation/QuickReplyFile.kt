package com.kheyr.sms.conversation

import org.json.JSONArray
import org.json.JSONObject
import android.util.JsonReader
import android.util.JsonToken
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer

internal object QuickReplyFile {
    private const val FORMAT = "kheyr-quick-replies"
    private const val MAX_ENTRIES = 500
    internal const val MAX_BYTES = 512 * 1024

    fun encode(replies: List<String>): ByteArray {
        require(replies.size <= MAX_ENTRIES && replies.sumOf { it.length.toLong() } <= MAX_BYTES)
        val json = JSONObject().put("format", FORMAT).put("version", 1)
            .put("replies", JSONArray(replies))
        return json.toString(2).toByteArray(Charsets.UTF_8).also { require(it.size <= MAX_BYTES) }
    }

    fun decode(input: InputStream): List<String> {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            require(bytes.size() + read <= MAX_BYTES)
            bytes.write(buffer, 0, read)
        }
        val content = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
        return JsonReader(content.removePrefix("\uFEFF").reader()).use { reader ->
            val fields = mutableSetOf<String>()
            val entries = linkedSetOf<String>()
            reader.beginObject()
            while (reader.hasNext()) {
                val field = reader.nextName()
                require(fields.add(field))
                when (field) {
                    "format" -> require(reader.peek() == JsonToken.STRING && reader.nextString() == FORMAT)
                    "version" -> require(reader.peek() == JsonToken.NUMBER && reader.nextString() == "1")
                    "replies" -> {
                        reader.beginArray()
                        var count = 0
                        while (reader.hasNext()) {
                            require(++count <= MAX_ENTRIES && reader.peek() == JsonToken.STRING)
                            entries += reader.nextString().also { require(it.isNotBlank()) }
                        }
                        reader.endArray()
                    }
                    else -> throw IllegalArgumentException()
                }
            }
            reader.endObject()
            require(fields.size == 3 && reader.peek() == JsonToken.END_DOCUMENT)
            entries.toList()
        }
    }
}
