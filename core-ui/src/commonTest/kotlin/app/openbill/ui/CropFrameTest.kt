package app.openbill.ui

import androidx.compose.ui.unit.IntRect
import app.openbill.ui.setup.CropFrame
import app.openbill.ui.setup.CropGrip
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CropFrameTest {
    private val move = CropGrip(left = false, top = false, right = false, bottom = false)

    @Test
    fun theFrameStopsAtTheEdgesOfThePicture() {
        val frame = CropFrame(0.25f, 0.25f, 0.75f, 0.75f)
        // Moved far past two edges it keeps its size; pulled past them it ends there.
        assertEquals(IntRect(200, 0, 400, 100), frame.drag(move, 5f, -5f).pixels(400, 200))
        assertEquals(IntRect(0, 50, 300, 200), frame.drag(CropGrip(left = true, top = false, right = false, bottom = true), -5f, 5f).pixels(400, 200))
        assertEquals(IntRect(0, 0, 400, 200), CropFrame.WHOLE.pixels(400, 200))
        assertEquals(CropFrame.WHOLE, CropFrame.WHOLE.drag(move, 0.3f, -0.3f))
    }

    @Test
    fun aSidePushedPastTheOtherLeavesAFrame() {
        val frame = CropFrame().drag(CropGrip(left = true, top = true, right = false, bottom = false), 5f, 5f)
        assertTrue(frame.left < frame.right && frame.top < frame.bottom, "$frame")
        // Even in a picture of one pixel something is left to store.
        assertEquals(IntRect(0, 0, 1, 1), frame.pixels(1, 1))
    }

    @Test
    fun aTouchTakesTheNearCornerTheMiddleOrNothing() {
        val frame = CropFrame(0.2f, 0.2f, 0.8f, 0.8f)
        assertEquals(CropGrip(left = true, top = true, right = false, bottom = false), frame.grab(0.18f, 0.22f, 0.1f, 0.1f))
        assertEquals(move, frame.grab(0.5f, 0.5f, 0.1f, 0.1f))
        assertNull(frame.grab(0.05f, 0.5f, 0.1f, 0.1f))
        // The reach is larger than this frame: its middle still moves it.
        assertEquals(move, assertNotNull(CropFrame(0.4f, 0.4f, 0.5f, 0.5f).grab(0.45f, 0.45f, 0.3f, 0.3f)))
    }
}
