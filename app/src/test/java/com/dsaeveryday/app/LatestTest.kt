package com.dsaeveryday.app

import org.junit.Assert.*
import org.junit.Test

class LatestTest {
    private val sha = "0123456789abcdef".repeat(4)

    @Test fun `reads what the build writes`() {
        val l = Latest(20, "2.4", sha, "Nudge a friend.")
        assertEquals(l, Latest.read(l.write()))
    }

    @Test fun `anything else is ignored`() {
        for (bad in listOf(null, "", "404: Not Found", "<html>\n<body>\nblocked\n</body>\n</html>", "20\n2.4\nnot-a-hash\nNews", "x\n2.4\n$sha\nNews", "20\n2.4\n$sha"))
            assertNull(bad, Latest.read(bad))
    }
}
