package app.blickwinkel.composer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HueTest {
    private fun of(vararg colors: Int) = Hue.of(RgbImage(40, 40, IntArray(1600) { colors[it % colors.size] }))

    @Test
    fun `gewöhnliche Farben landen in ihrer Familie`() {
        assertEquals(Shade.BLUE, of(0x5B8FD0, 0x3F6FB4, 0x9DB8DC).shade, "Himmel")
        assertEquals(Shade.GREEN, of(0x5F8A3A, 0x3C6428, 0x86A65A).shade, "Wiese")
        assertEquals(Shade.GOLD, of(0xE8962E, 0xF0B050, 0x9A5A20).shade, "Abendlicht")
        assertEquals(Shade.RED, of(0xC02A20, 0x8E1C18).shade, "Ziegel")
        assertEquals(Shade.TEAL, of(0x2FA7A0, 0x1F8088).shade, "Bergsee")
        assertEquals(Shade.ROSE, of(0xC76BB0, 0xE79ACB).shade, "Blüten")
    }

    @Test
    fun `Graues und bunt Gemischtes gehört zu keiner Farbe`() {
        assertNull(of(0x808080, 0xB0B0B0, 0x303030).shade)
        assertNull(of(0xD03020, 0x30A040, 0x3060D0).shade)
    }

    @Test
    fun `geordnet geht es einmal um den Farbkreis, Graues steht am Ende`() {
        val red = of(0xC02A20)
        val gold = of(0xE8962E)
        val green = of(0x5F8A3A)
        val blue = of(0x3F6FB4)
        val rose = of(0xC76BB0)
        val white = of(0xEEEEEE)
        val black = of(0x111111)
        val all = listOf(black, blue, rose, white, red, green, gold).sortedBy { it.order }
        assertEquals(listOf(red, gold, green, blue, rose, white, black), all)
        assertTrue(red.light in 0.3f..0.7f)
    }
}
