/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import android.app.Application
import android.content.Context
import com.music.spotui.data.local.LibraryOrder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FluidLocalUndoTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val history get() = app.getSharedPreferences("RecentItems", Context.MODE_PRIVATE)

    @Before fun setUp() {
        LibraryOrder.init(app)
        clear()
    }

    @After fun clear() {
        LibraryOrder.reset()
        history.edit().remove("queries").commit()
    }

    @Test fun moveThenUndoRestoresTheExactOrderAndPreviousSortWithoutTouchingOtherLevels() {
        val original = listOf("pinned", "one", "not-loaded", "two")
        LibraryOrder.saveCustom("other", listOf("x", "y"))
        LibraryOrder.saveCustom("root", original)
        LibraryOrder.choose(LibraryOrder.Sort.CREATOR)
        val undo = saveOrderWithUndo("root", listOf("pinned", "two", "one"))
        assertEquals(LibraryOrder.Sort.CUSTOM, LibraryOrder.sort)
        assertTrue(undo.tryRestore())
        assertEquals(original, LibraryOrder.custom("root"))
        assertEquals(LibraryOrder.Sort.CREATOR, LibraryOrder.sort)
        assertEquals(listOf("x", "y"), LibraryOrder.custom("other"))
        assertFalse(undo.tryRestore())
    }

    @Test fun staleReorderCannotOverrideAnotherDropOrSort() {
        val first = saveOrderWithUndo("folder", listOf("b", "a"))
        val next = saveOrderWithUndo("folder", listOf("a", "b"))
        assertFalse(first.tryRestore())
        LibraryOrder.choose(LibraryOrder.Sort.ALPHABETICAL)
        assertFalse(next.tryRestore())
        assertEquals(LibraryOrder.Sort.ALPHABETICAL, LibraryOrder.sort)
        assertEquals(listOf("a", "b"), LibraryOrder.custom("folder"))
    }

    @Test fun undoRestoresTheRemovedQueryInPlaceNotAtTheFront() {
        val original = """["After Hours","தமிழ்","Faded"]"""
        history.edit().putString("queries", original).commit()
        val (remaining, undo) = removeQueryWithUndo(app, "தமிழ்")
        assertEquals(listOf("After Hours", "Faded"), remaining)
        assertTrue(undo!!.tryRestore())
        assertEquals(original, history.getString("queries", null))
        assertNull(removeQueryWithUndo(app, "not there").second)
    }

    @Test fun neverRestoreOverAClearOrNewQueryEvenAfterRemovingTheLastItem() {
        for (replacement in listOf(null, """["New"]""")) {
            history.edit().putString("queries", """["Old"]""").commit()
            val undo = removeQueryWithUndo(app, "Old").second!!
            history.edit().putString("queries", replacement).commit()
            assertFalse(undo.tryRestore())
            assertEquals(replacement, history.getString("queries", null))
        }
    }

    @Test fun staleUndoCannotCrossAnAccountSwitchOrBeReplayed() {
        var profile: Long? = 42L
        val undo = LocalUndo(unchanged = { true }, restore = { error("must not restore") }, session = { profile })
        profile = null
        assertFalse(undo.tryRestore())
        profile = 42L
        assertFalse(undo.tryRestore())
    }
}
