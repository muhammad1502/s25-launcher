package io.github.muhammad1502.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTest {
    private fun keys(range: IntRange) = range.map { "app$it" }

    @Test fun `new apps fill pages and a full page overflows to the next`() {
        val layout = Layout().reconcile(keys(1..(COLUMNS * ROWS) + 2))
        assertEquals(listOf((COLUMNS * ROWS), 2), layout.pages.map { it.size })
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

    @Test fun `icons flow around a widget`() {
        val page = listOf(AppItem("a"), WidgetItem(1, 4, 2), AppItem("b"))
        assertEquals(listOf(Slot(0, 0), Slot(0, 1), Slot(1, 0)), page.slots())
    }

    @Test fun `a widget that grows pushes icons to the next page and none get lost`() {
        val keys = (1..20).map { "app$it" }
        val layout = Layout().reconcile(keys).addWidget(WidgetItem(1, 2, 2), 0)
        assertEquals(1, layout.pages.size)
        val grown = layout.resize(WidgetItem(1, 4, 4))
        assertTrue(grown.pages.all { it.fits() })
        assertEquals(keys, grown.pages.flatten().filterIsInstance<AppItem>().map { it.id })
    }

    @Test fun `a widget on a full page leaves that page alone`() {
        val layout = Layout().reconcile((1..24).map { "app$it" })
        val next = layout.addWidget(WidgetItem(1, 2, 2), 0)
        assertEquals(layout.pages[0], next.pages[0])
        assertEquals(listOf(WidgetItem(1, 2, 2)), next.pages[1])
    }

    @Test fun `widgets survive saving and new apps arriving`() {
        val layout = Layout().addWidget(WidgetItem(7, 2, 3), 0).reconcile(listOf("a"))
        assertEquals(layout, Layout.fromJson(layout.toJson()))
        assertTrue(WidgetItem(7, 2, 3) in layout.reconcile(listOf("a", "b")).pages[0])
    }

    @Test fun `dock holds four`() {
        val full = keys(1..5).fold(Layout()) { l, k -> l.insertDock(AppItem(k), 9) }
        assertEquals(DOCK_SIZE, full.dock.size)
    }

    @Test fun `json round trip`() {
        val layout = Layout().reconcile(keys(1..30)).merge("app1", "app2", "f", "A \"b\"").insertDock(AppItem("d"), 0)
        assertEquals(layout, Layout.fromJson(layout.toJson()))
    }

    @Test fun `a layout file places apps and asks for widgets, and leaves other apps off Home`() {
        val (file, wanted) = Layout.fromFile(
            """{"pages":[[{"provider":"w/W","w":4,"h":9},{"id":"a/old#0"},{"id":"gone/x#0"}],[{"id":"f","name":"F","apps":["b/x#0","gone/y#0"]}]],"dock":[{"id":"c/x#0"}]}""",
        )
        assertEquals(listOf(WantedWidget("w/W", 0, 0, 4, ROWS)), wanted)
        val installed = listOf("a/new#0", "b/x#0", "c/x#0", "d/x#0")
        val next = file.reconcile(installed, addNew = false)
        assertEquals(listOf(listOf(AppItem("a/new#0")), listOf(FolderItem("f", "F", listOf("b/x#0")))), next.pages)
        assertEquals(listOf(AppItem("c/x#0")), next.dock)
        assertEquals(next, next.reconcile(installed)) // d stays off Home afterwards too
    }

    @Test fun `a layout file that Home could not show is refused`() {
        val app = """{"id":"a"}"""
        val full = List(COLUMNS * ROWS + 1) { """{"id":"$it"}""" }.joinToString()
        val bad = listOf(
            "", "{}", """{"pages":[[$app],[$app]],"dock":[]}""", """{"pages":[[$full]],"dock":[]}""",
            """{"pages":[[$app,{"id":"f","name":"F","apps":["a"]}]],"dock":[]}""", """{"pages":[[{"id":"f","name":"F","apps":[]}]],"dock":[]}""",
            """{"pages":[],"dock":[{"id":"1"},{"id":"2"},{"id":"3"},{"id":"4"},{"id":"5"}]}""", """{"pages":[],"dock":[{"id":"w","widget":-1,"w":4,"h":2}]}""",
        )
        bad.forEach { assertTrue(it, runCatching { Layout.fromFile(it) }.isFailure) }
    }

    @Test fun `spring conversion matches Apple's documented example`() {
        // Spring(duration: 0.5, bounce: 0.3) is documented as mass 1, stiffness 157.9, damping 17.6
        val spring = Motion.apple<Float>(.5f, .3f)
        assertEquals(157.9f, spring.stiffness, .1f)
        assertEquals(17.6f, 2 * spring.dampingRatio * kotlin.math.sqrt(spring.stiffness), .1f)
    }
}
