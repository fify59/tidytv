package dev.tidytv.core.ops

import org.junit.Assert.assertEquals
import org.junit.Test

class RemotePointerTest {
    @Test fun relativeMovesAndWheelAreClampedAndIntegerOnly() {
        assertEquals("M 12 -7 0", PointerProtocol.move(12, -7))
        assertEquals("M 0 0 8", PointerProtocol.scroll(8))
        assertEquals("M -127 0 0", PointerProtocol.move(-1000, 0))
        assertEquals("M 0 0 -127", PointerProtocol.scroll(-500))
    }

    @Test fun clickAndStopAreDistinctHelperCommands() {
        assertEquals("C", PointerProtocol.CLICK)
        assertEquals("Q", PointerProtocol.STOP)
    }
}
