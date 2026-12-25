package com.inkframe.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExposureSheetTest {
    @Test fun ticksMatchFullAndRangeExport() {
        val project = InkFrameDefaults.newProject()
        val scene = Scene(name = "Test", frameCount = 4, holds = listOf(2, 8, 1, 4), playbackRange = 1..2)
        val sheet = ExposureSheet(scene.holds)
        val plan = ExportPlanner.plan(scene, project.canvas)
        assertEquals(plan.pngSequenceFrameCount.toLong(), sheet.durationTicks(scene.playbackRange))
        assertEquals(15L, sheet.totalTicks)
        assertEquals(10L, sheet.startTick(2))
        assertEquals(416L, sheet.startMillis(2, 24))
        assertEquals(0L, sheet.startMillis(0, 24))
    }

    @Test fun longScenesDoNotDriftOrOverflowAtMillisecondConversion() {
        val sheet = ExposureSheet(List(300001) { 8 })
        assertEquals(2400000000L, sheet.startMillis(300000, 1))
        assertEquals(100000000L, sheet.startMillis(300000, 24))
    }

    @Test fun sparseColumnsRespectFrameLocalArtworkAndExactKeys() {
        val layer = Layer(name = "Ink", cels = mapOf(9 to Cel(surfaceId = 2L), 2 to Cel(surfaceId = 1L)))
        for (carry in listOf(true, false)) {
            val track = layer.copy(holdPrevious = carry)
            val column = ExposureColumn(track)
            for (frame in 0..12) {
                val source = column.sourceFrame(frame)
                assertEquals(track.celAt(frame), source?.let { track.cels[it] })
            }
        }
        assertNull(ExposureColumn(Layer(name = "Empty")).sourceFrame(15))
    }
}
