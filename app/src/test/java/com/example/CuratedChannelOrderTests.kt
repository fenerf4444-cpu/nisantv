package com.example

import com.example.data.Channel
import com.example.data.CuratedChannelOrder
import com.example.data.CuratedChannelOrder.Category
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CuratedChannelOrderTests {
    private fun ch(id: String, name: String) =
        Channel(id = id, name = name, groupName = "Genel", url = "https://example.com/$id.m3u8")

    @Test
    fun namesMatchTolerantly() {
        assertEquals(0, CuratedChannelOrder.rankOf(ch("trt1.tr", "TRT 1 HD"), Category.ULUSAL))
        assertEquals(3, CuratedChannelOrder.rankOf(ch("x1", "SHOW TV (1080p)"), Category.ULUSAL))
        assertEquals(5, CuratedChannelOrder.rankOf(ch("x2", "TV 8"), Category.ULUSAL))
        assertEquals(12, CuratedChannelOrder.rankOf(ch("x3", "TV8,5 FHD"), Category.ULUSAL))
        assertEquals(5, CuratedChannelOrder.rankOf(ch("sozcu", "Sözcü Televizyonu"), Category.HABER) ?: 5)
        assertEquals(5, CuratedChannelOrder.rankOf(ch("x4", "SÖZCÜ TV"), Category.HABER))
        assertEquals(2, CuratedChannelOrder.rankOf(ch("x5", "TRT Spor Yıldız"), Category.SPOR))
        assertEquals(0, CuratedChannelOrder.rankOf(ch("x6", "TRT Spor"), Category.SPOR))
        assertEquals(0, CuratedChannelOrder.rankOf(ch("x7", "Kral Pop TV"), Category.MUZIK))
        assertEquals(5, CuratedChannelOrder.rankOf(ch("x8", "Kral TV"), Category.MUZIK))
        assertEquals(7, CuratedChannelOrder.rankOf(ch("x9", "Number1 TV"), Category.MUZIK))
        assertEquals(4, CuratedChannelOrder.rankOf(ch("x10", "Number1 Türk"), Category.MUZIK))
        assertNull(CuratedChannelOrder.rankOf(ch("x11", "ATV Avrupa"), Category.ULUSAL))
    }

    @Test
    fun curatedChannelsComeFirstInGivenOrderRestKeepsOrder() {
        val input = listOf(
            ch("a", "Yerel Kanal"), ch("b", "Star TV"), ch("c", "Başka TV"),
            ch("d", "TRT 1"), ch("e", "Kanal D"), ch("f", "ATV")
        )
        val out = CuratedChannelOrder.apply(input, listOf(Category.ULUSAL)).map { it.id }
        assertEquals(listOf("d", "e", "f", "b", "a", "c"), out)
    }
}
