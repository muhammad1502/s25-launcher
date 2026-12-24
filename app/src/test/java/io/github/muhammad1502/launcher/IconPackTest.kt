package io.github.muhammad1502.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IconPackTest {
    @Test fun `packs name activities in full or in short`() {
        assertEquals("a.b/a.b.Main", activityIn("ComponentInfo{a.b/a.b.Main}"))
        assertEquals("a.b/a.b.ui.Main", activityIn("ComponentInfo{a.b/.ui.Main}"))
    }

    @Test fun `what is no activity is left out`() {
        for (odd in listOf("", ":BROWSER", "ComponentInfo{a.b}", "ComponentInfo{a.b/}", "ComponentInfo{/}")) assertNull(odd, activityIn(odd))
    }
}
