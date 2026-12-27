package io.github.adityaaravind.needledrop

import io.github.adityaaravind.needledrop.ui.ARM_REST
import io.github.adityaaravind.needledrop.ui.Arm
import io.github.adityaaravind.needledrop.ui.GROOVE_END
import io.github.adityaaravind.needledrop.ui.GROOVE_START
import io.github.adityaaravind.needledrop.ui.Grooves
import io.github.adityaaravind.needledrop.ui.PLATTER
import io.github.adityaaravind.needledrop.ui.RECORD
import io.github.adityaaravind.needledrop.ui.SPINDLE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeometryTest {
    private val grooves = Grooves(listOf(100_000L, 200_000L, 100_000L))

    @Test fun `album runs from the outer groove to the inner groove`() {
        assertEquals(GROOVE_START, grooves.radiusAt(0, 0), 1e-4f)
        assertEquals(GROOVE_END, grooves.radiusAt(2, 100_000), 1e-4f)
    }

    @Test fun `dropping the needle finds the moment it was drawn at`() {
        val (track, ms) = grooves.spotAt(grooves.radiusAt(1, 90_000))
        assertEquals(1, track)
        assertEquals(90_000f, ms.toFloat(), 200f)
    }

    @Test fun `dropping near a gap starts that track from the top`() {
        assertEquals(1 to 0L, grooves.spotAt(grooves.radiusAt(1, 8_000)))
        assertEquals(0 to 0L, grooves.spotAt(1.2f))
    }

    @Test fun `needle lands exactly on the requested radius`() {
        for (r in listOf(GROOVE_END * RECORD, 250f, GROOVE_START * RECORD, ARM_REST)) {
            assertEquals(r, (Arm.point(r) - SPINDLE).getDistance(), 0.1f)
            assertEquals(r, Arm.radiusFor(Arm.angleFor(r)), 0.1f)
        }
        assertTrue("the resting needle must clear the platter", ARM_REST > PLATTER + 30)
    }
}
