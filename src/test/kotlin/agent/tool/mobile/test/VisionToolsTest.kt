package agent.tool.mobile.test

import agent.executor.ModelCatalog
import agent.tool.mobile.test.utils.ScreenPicture
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VisionToolsTest {
    @Test
    fun `gives the answer a status`() {
        assertEquals("OK: The line goes up.", VisionTools.toolResult(" The line goes up. "))
        assertEquals("NOT_FOUND: the picture is black", VisionTools.toolResult("Not shown: the picture is black"))
        assertTrue(VisionTools.toolResult("").startsWith("ERROR"))
    }

    @Test
    fun `shrinks a screenshot and keeps its shape`() {
        val png = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(1344, 2992, BufferedImage.TYPE_INT_ARGB), "png", it) }
        val small = ImageIO.read(ScreenPicture.shrink(png.toByteArray())!!.inputStream())
        assertEquals(704 to 1568, small.width to small.height)
        assertNull(ScreenPicture.shrink("error".toByteArray()))
    }

    @Test
    fun `is only for models that take pictures`() {
        assertTrue(ModelCatalog.find("anthropic:claude-opus-5-6").supportsVision)
        assertFalse(ModelCatalog.find("ollama:qwen3:0.6b").supportsVision)
    }
}
