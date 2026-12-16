package com.inkframe.feature.canvas

import org.junit.Assert.*
import org.junit.Test

class OpenSequenceTest {
    @Test fun laterOpenSupersedesStillPreparingWebImport() {
        val sequence = OpenSequence()
        val web = sequence.begin()
        val gallery = sequence.begin()
        assertFalse(sequence.isCurrent(web))
        assertTrue(sequence.isCurrent(gallery))
    }
}
