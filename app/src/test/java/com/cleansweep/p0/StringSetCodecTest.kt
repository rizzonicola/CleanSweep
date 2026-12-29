package com.cleansweep.p0

import com.cleansweep.domain.session.StringSetCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StringSetCodecTest {
    private val commaVideo =
        "/storage/emulated/0/Download/Signori, oggi vi mostro come si fa.mp4"
    private val commaImage =
        "/storage/emulated/0/Download/960px-Arthur_Schopenhauer_by_J_Schäfer,_1859b.jpg_utm_source=en.wikipedia.jpg"

    @Test
    fun `string set codec round trips commas unicode and newlines`() {
        val values = setOf(
            commaVideo,
            commaImage,
            "/storage/emulated/0/Download/riga\nnuova, ünicode.jpg",
            "/storage/emulated/0/Download/a:b;c|d.jpg"
        )
        assertEquals(values, StringSetCodec.decode(StringSetCodec.encode(values)))
    }

    @Test
    fun `string set codec decodes legacy comma format`() {
        assertEquals(
            setOf("/a/one.jpg", "/b/two.jpg"),
            StringSetCodec.decode("/a/one.jpg,/b/two.jpg")
        )
        assertEquals(emptySet<String>(), StringSetCodec.decode(""))
    }

    @Test
    fun `string set codec fails closed on corrupt new format`() {
        val encoded = StringSetCodec.encode(setOf(commaImage))
        assertEquals(emptySet<String>(), StringSetCodec.decode(encoded + "junk"))
        assertEquals(emptySet<String>(), StringSetCodec.decode("\u0001CS1;2;3:abc"))
        assertTrue(StringSetCodec.isCorrupt(encoded + "junk"))
        assertTrue(
            runCatching { StringSetCodec.decodeForWrite(encoded + "junk") }
                .isFailure
        )
    }

}
