package com.jsos.phone.data

import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SidebarStoreTest {
    @Test fun existingPinsSurviveAndRoomsAndOrderStayGatewayLocal() {
        val ctx: Context = RuntimeEnvironment.getApplication()
        val legacy = SessionVisibilityStore(ctx)
        legacy.setPinned("a", setOf("work"))
        legacy.hidden = setOf("hidden")
        val store = SidebarStore(ctx)
        assertEquals(setOf("work"), store.read("a").pinnedSessionKeys)
        val a = store.update("a") { it.createGroupFrom("build", "work", "  Werkstatt  ") }
        val group = a.groups.single()
        assertEquals("Werkstatt", group.name)
        assertEquals(listOf("work", "build"), group.sessionKeys)
        assertEquals(emptySet<String>(), legacy.pinned("a"))
        val reread = SidebarStore(ctx)
        assertEquals(a, reread.read("a"))
        assertTrue(reread.read("b").groups.isEmpty())
        assertEquals(setOf("hidden"), legacy.hidden)
        val changed = reread.update("a") { it.renameGroup(group.id, "Werkbank").pinSection(SidebarSections.group(group.id)) }
        assertEquals("Werkbank", changed.groups.single().name)
        val removed = reread.update("a") { it.removeGroup(group.id) }
        assertTrue(removed.groups.isEmpty())
        assertEquals(listOf("work", "build"), removed.ungroupedOrder)
        assertTrue(removed.pinnedSections.isEmpty())
        assertEquals(removed, SidebarStore(ctx).read("a"))
    }

    @Test fun filteredMovesRetainHiddenSlotsAndGroupMembership() {
        val layout = SidebarLayout(ungroupedOrder = listOf("a", "hidden", "b", "c"))
        val reordered = layout.moveSession("c", null, "a", visible = listOf("a","b","c"))
        assertEquals(listOf("c","hidden","a","b"), reordered.ungroupedOrder)
        val pair = reordered.createGroupFrom("b","a","Alltag")
        val group = pair.groups.single()
        val inserted = pair.moveSession("c", group.id, "b", visible = listOf("a","b"))
        assertEquals(listOf("a","c","b"), inserted.groups.single().sessionKeys)
        assertEquals(listOf("hidden"), inserted.ungroupedOrder)
        val out = inserted.moveSession("c",null)
        assertEquals(listOf("hidden","c"), out.ungroupedOrder)
        assertEquals(listOf("a","b"), out.groups.single().sessionKeys)
        assertEquals(pair, pair.createGroupFrom("c","d","alltag"))
        assertEquals(pair, pair.moveSession("c","missing"))
    }

    @Test fun foreignAnchorsAndStaleVisibleMembersDoNotDuplicateChats() {
        val a = SidebarGroup("folder-a", "A", listOf("one", "two"))
        val b = SidebarGroup("folder-b", "B", listOf("moved"))
        val state = SidebarLayout(groups = listOf(a,b), ungroupedOrder = listOf("incoming"))
        val stale = listOf("one","moved","two")
        assertEquals(state, state.moveSession("incoming", a.id, "moved", visible = stale))
        assertEquals(state, state.moveSession("incoming", null, "moved", visible = stale))
        val ok = state.moveSession("incoming", a.id, "two", visible = stale)
        assertEquals(listOf("one","incoming","two"), ok.groups.first().sessionKeys)
        assertEquals(listOf("moved"), ok.groups.last().sessionKeys)
    }

    @Test fun sectionAndPageOrderRemainIndependentFromPinsAndSearch() {
        val axes = listOf("pages","pinned","recent","tools")
        val stored = SidebarLayout(sectionOrder = axes, pinnedSections = setOf("pinned"))
        val changed = stored.moveSection("tools", "pinned", true, axes)
        assertEquals(listOf("pages","pinned","tools","recent"),changed.sectionOrder)
        assertEquals(setOf("pinned","tools"),changed.pinnedSections)
        val sorted = changed.movePage("voice","home",false,listOf("home","chat","voice"))
        assertEquals(listOf("voice","home","chat"),sorted.pageOrder)
        assertEquals(changed.sectionOrder,sorted.sectionOrder)
        val ordered = sorted.pinSession("b").pinSession("a").movePinnedSession("a","b",false,listOf("b","a"))
        assertEquals(listOf("a","b"),ordered.pinnedOrder)
        assertEquals(listOf("a"),sidebarOrdered(listOf("a"),ordered.pinnedOrder))
    }
}

