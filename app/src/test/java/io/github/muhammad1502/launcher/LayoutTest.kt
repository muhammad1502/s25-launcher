package io.github.muhammad1502.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTest {
    private fun keys(range: IntRange) = range.map { "app$it" }

    @Test fun `new apps fill pages and a full page overflows to the next`() {
        val layout = Layout().reconcile(keys(1..PAGE_SIZE + 2))
        assertEquals(listOf(PAGE_SIZE, 2), layout.pages.map { it.size })
        val moved = layout.remove("app26").insert(AppItem("app26"), 0, 0)
        assertEquals("app26", moved.pages[0][0].id)
        assertEquals(listOf("app24", "app25"), moved.pages[1].map { it.id })
    }

    @Test fun `uninstalled apps go, removed apps stay removed, an empty result changes nothing`() {
        val layout = Layout().reconcile(keys(1..4)).removeApp("app2")
        assertFalse(layout.reconcile(keys(1..4)).hasApp("app2"))
        assertFalse(layout.reconcile(keys(1..3)).hasApp("app4"))
        assertTrue(layout.reconcile(keys(1..5)).hasApp("app5"))
        assertEquals(layout, layout.reconcile(emptyList()))
    }

    @Test fun `folders form, grow, shrink and disappear when empty`() {
        var layout = Layout().reconcile(keys(1..4)).merge("app1", "app3", "f", "Games").merge("app2", "f", "x", "x")
        assertEquals(FolderItem("f", "Games", listOf("app3", "app1", "app2")), layout.pages[0][0])
        listOf("app1", "app2", "app3").forEach { layout = layout.removeApp(it) }
        assertEquals(listOf("app4"), layout.items.map { it.id })
    }

    @Test fun `an app that swaps its icon component keeps its place, or stays off Home`() {
        val old = listOf("a/x#0", "b/x#0", "c/x#0", "d/x#0")
        val layout = Layout().reconcile(old).merge("b/x#0", "a/x#0", "f", "F").removeApp("d/x#0")
        val next = layout.reconcile(listOf("a/y#0", "b/y#0", "c/y#0", "d/y#0"))
        assertEquals(listOf(FolderItem("f", "F", listOf("a/y#0", "b/y#0")), AppItem("c/y#0")), next.pages[0])
        assertFalse(next.hasApp("d/y#0"))
    }

    @Test fun `a saved layout without pages still works`() {
        assertEquals(1, Layout.fromJson("""{"pages":[],"dock":[],"known":[]}""").reconcile(listOf("a")).items.size)
    }

    @Test fun `dock holds four`() {
        val full = keys(1..5).fold(Layout()) { l, k -> l.insertDock(AppItem(k), 9) }
        assertEquals(DOCK_SIZE, full.dock.size)
    }

    @Test fun `json round trip`() {
        val layout = Layout().reconcile(keys(1..30)).merge("app1", "app2", "f", "A \"b\"").insertDock(AppItem("d"), 0)
        assertEquals(layout, Layout.fromJson(layout.toJson()))
    }

    @Test fun `spring conversion matches Apple's documented example`() {
        // Spring(duration: 0.5, bounce: 0.3) is documented as mass 1, stiffness 157.9, damping 17.6
        val spring = Motion.apple<Float>(.5f, .3f)
        assertEquals(157.9f, spring.stiffness, .1f)
        assertEquals(17.6f, 2 * spring.dampingRatio * kotlin.math.sqrt(spring.stiffness), .1f)
    }
}
