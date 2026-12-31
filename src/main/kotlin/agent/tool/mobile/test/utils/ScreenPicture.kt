package agent.tool.mobile.test.utils

import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

object ScreenPicture {
    /** Models scale larger pictures down themselves, after they were paid for and uploaded. */
    private const val MAX_SIDE = 1568

    /** A PNG screenshot as a smaller JPEG, or null when [png] is not a picture. */
    fun shrink(png: ByteArray): ByteArray? {
        val screen = ImageIO.read(png.inputStream()) ?: return null
        val scale = minOf(1.0, MAX_SIDE.toDouble() / maxOf(screen.width, screen.height))
        val width = (screen.width * scale).toInt().coerceAtLeast(1)
        val height = (screen.height * scale).toInt().coerceAtLeast(1)
        // JPEG has no transparency.
        val small = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        small.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            drawImage(screen, 0, 0, width, height, null)
            dispose()
        }
        return ByteArrayOutputStream().also { ImageIO.write(small, "jpeg", it) }.toByteArray()
    }
}
