package app.zhiwei.chatreview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import app.zhiwei.chatreview.core.ocr.BoxRect
import app.zhiwei.chatreview.core.ocr.OcrImagePreprocessor
import app.zhiwei.chatreview.feature.settings.UpdateLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class OcrImagePreprocessorTest {

    @Test
    fun detectsLightAndDarkWechatThemesAccurately() {
        val lightBmp = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888)
        lightBmp.eraseColor(Color.parseColor("#EDEDED"))
        val lightProfile = OcrImagePreprocessor.detectThemeProfile(lightBmp)
        assertFalse("Light mode must not be flagged dark", lightProfile.isDarkMode)
        assertTrue("Light canvas lum expected >220, got ${lightProfile.canvasLuminance}", lightProfile.canvasLuminance > 220)
        lightBmp.recycle()

        val darkBmp = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888)
        darkBmp.eraseColor(Color.parseColor("#111111"))
        val darkProfile = OcrImagePreprocessor.detectThemeProfile(darkBmp)
        assertTrue("Dark mode must be detected", darkProfile.isDarkMode)
        assertTrue("Dark canvas lum expected <35, got ${darkProfile.canvasLuminance}", darkProfile.canvasLuminance < 35)
        darkBmp.recycle()
    }

    @Test
    fun darkModePass1NormalizesBothDarkGrayAndGreenBubblesToDarkOnLight() {
        val bmp = Bitmap.createBitmap(900, 1600, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.parseColor("#111111"))

        val paint = Paint()
        // Left dark-gray bubble (#2C2C2C) with light-gray stroke (#D6D6D6)
        paint.color = Color.parseColor("#2C2C2C")
        canvas.drawRect(120f, 300f, 520f, 420f, paint)
        paint.color = Color.parseColor("#D6D6D6")
        canvas.drawRect(200f, 345f, 360f, 375f, paint)

        // Right dark-mode green bubble (#3EB575) with realistic thin near-black text strokes (#111111)
        paint.color = Color.parseColor("#3EB575")
        canvas.drawRect(480f, 560f, 820f, 680f, paint)
        paint.color = Color.parseColor("#111111")
        canvas.drawRect(610f, 605f, 622f, 635f, paint)

        val profile = OcrImagePreprocessor.detectThemeProfile(bmp)
        assertTrue(profile.isDarkMode)

        val prepared = OcrImagePreprocessor.preparePass1Bitmap(bmp, profile)
        try {
            assertEquals("900px dark screenshot keeps crisp 1.0x native scale", 1f, prepared.scaleX, 0.01f)
            // Canvas just outside the green bubble (x=470) must invert cleanly to light (no dark halo!)
            val outsideGreenCanvasLum = OcrImagePreprocessor.luminanceOf(
                prepared.bitmap.getPixel(470, 620),
            )
            // Left bubble background (#2C2C2C lum=44) -> pure inverted (~211)
            val leftBgLum = OcrImagePreprocessor.luminanceOf(
                prepared.bitmap.getPixel(140, 320),
            )
            // Left bubble light text (#D6D6D6 lum=214) -> pure inverted dark ink (~41)
            val leftInkLum = OcrImagePreprocessor.luminanceOf(
                prepared.bitmap.getPixel(260, 360),
            )
            // Right green bubble background (#3EB575 lum~138) -> brightened (~235)
            val rightBgLum = OcrImagePreprocessor.luminanceOf(
                prepared.bitmap.getPixel(500, 580),
            )
            // Right green bubble dark stroke (#111111 lum=17) -> stays dark ink (~28)
            val rightInkLum = OcrImagePreprocessor.luminanceOf(
                prepared.bitmap.getPixel(616, 620),
            )

            assertTrue("Canvas outside green bubble must stay bright (no black border halo), got $outsideGreenCanvasLum", outsideGreenCanvasLum >= 220)
            assertTrue("Left dark-gray bg should normalize bright, got $leftBgLum", leftBgLum >= 200)
            assertTrue("Left light text should invert to dark ink, got $leftInkLum", leftInkLum <= 55)
            assertTrue("Right green bg should brighten, got $rightBgLum", rightBgLum >= 210)
            assertTrue("Right dark text inside green bubble must stay dark, got $rightInkLum", rightInkLum <= 55)
        } finally {
            if (prepared.owned) prepared.bitmap.recycle()
            bmp.recycle()
        }
    }

    @Test
    fun lineRefinementCropUpscalesInvertsAndAddsQuietZone() {
        val bmp = Bitmap.createBitmap(800, 1200, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.parseColor("#111111"))

        val paint = Paint()
        paint.color = Color.parseColor("#2C2C2C")
        canvas.drawRect(100f, 380f, 520f, 460f, paint)
        paint.color = Color.parseColor("#E0E0E0")
        canvas.drawRect(140f, 405f, 440f, 435f, paint)

        val crop = OcrImagePreprocessor.buildLineRefinementCrop(bmp, BoxRect(130, 400, 450, 438))
        assertNotNull(crop)
        val c = crop!!
        try {
            assertTrue("Refined crop should be upscaled with quiet-zone padding", c.height >= 100)
            // Outer quiet zone corner must be smooth inverted bg (>= 200)
            val cornerLum = OcrImagePreprocessor.luminanceOf(c.getPixel(4, 4))
            assertTrue("Outer quiet zone should be light, got $cornerLum", cornerLum >= 200)
            // Center of white stroke should invert to dark ink
            val centerLum = OcrImagePreprocessor.luminanceOf(c.getPixel(c.width / 2, c.height / 2))
            assertTrue("Center stroke should invert to dark ink, got $centerLum", centerLum < 70)
        } finally {
            c.recycle()
            bmp.recycle()
        }
    }

    @Test
    fun updateLinksBuildMirrorUrlCorrectly() {
        val assetUrl = "https://github.com/autumn231/zhiwei/releases/download/v1.0.1/zhiwei-v1.0.1.apk"
        assertEquals(
            "https://github.tbit.xin/x/$assetUrl",
            UpdateLinks.buildAcceleratedUrl(assetUrl),
        )
        assertEquals("https://github.com/autumn231/zhiwei", UpdateLinks.REPO_URL)
    }
}
