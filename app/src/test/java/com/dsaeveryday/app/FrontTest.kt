package com.dsaeveryday.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrontTest {
    private val f = Front()

    @Test fun `the app opened last is in front`() {
        f.opened("home", "Launcher"); f.left("home", "Launcher"); f.opened("insta", "Main")
        assertEquals("insta", f.pkg)
    }

    @Test fun `leaving the front app clears it`() {
        f.opened("insta", "Main"); f.left("insta", "Main")
        assertNull(f.pkg)
    }

    @Test fun `moving between two screens of one app keeps it in front`() {
        f.opened("insta", "Main"); f.opened("insta", "Reels"); f.left("insta", "Main")
        assertEquals("insta", f.pkg)
    }

    @Test fun `an older app leaving late changes nothing`() {
        f.opened("insta", "Main"); f.opened("pay", "Scan"); f.left("insta", "Main")
        assertEquals("pay", f.pkg)
    }

    @Test fun `reading the same events twice gives the same answer`() {
        repeat(2) { f.opened("insta", "Main"); f.left("insta", "Main"); f.opened("pay", "Scan") }
        assertEquals("pay", f.pkg)
    }
}
