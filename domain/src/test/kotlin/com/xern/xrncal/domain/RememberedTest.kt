package com.xern.xrncal.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class RememberedTest {
    @Test
    fun aTextIsWorkedOutOnceUntilThereAreTooMany() {
        val made = mutableListOf<String>()
        val folded = Remembered(max = 2) { made += it; it.lowercase() }
        assertEquals(listOf("tea", "tea", "gym"), listOf("Tea", "Tea", "Gym").map { folded[it] })
        assertEquals(listOf("Tea", "Gym"), made)
        // The third starts over, and is kept itself.
        assertEquals(listOf("run", "run", "tea"), listOf("Run", "Run", "Tea").map { folded[it] })
        assertEquals(listOf("Tea", "Gym", "Run", "Tea"), made)
    }
}
