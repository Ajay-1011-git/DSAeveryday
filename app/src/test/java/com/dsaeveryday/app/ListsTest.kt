package com.dsaeveryday.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ListsTest {
    private fun read(name: String) = File("src/main/res/raw/$name.tsv").readLines().filter { it.isNotBlank() }.map { it.split('\t') }

    @Test fun `each list is complete and has no repeats`() = mapOf("neetcode150" to 150, "neetcode250" to 250).forEach { (name, size) ->
        val rows = read(name)
        assertEquals(size, rows.size)
        assertEquals(size, rows.map { it[3] }.toSet().size)
        assertEquals(size, rows.map { it[1] }.toSet().size)
        rows.forEach {
            assertEquals(6, it.size)
            assertTrue(it[1], it[1].toInt() > 0)
            assertTrue(it[3], Regex("[a-z0-9-]+").matches(it[3]))
            assertTrue(it[4], it[4] in setOf("Easy", "Medium", "Hard"))
        }
    }

    @Test fun `the 250 contains the 150 with the same details`() {
        val big = read("neetcode250").associateBy { it[3] }
        read("neetcode150").forEach { assertEquals(it, big[it[3]]) }
    }
}
