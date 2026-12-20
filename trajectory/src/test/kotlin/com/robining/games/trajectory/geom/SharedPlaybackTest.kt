package com.robining.games.trajectory.geom

import org.junit.Assert.*
import org.junit.Test

class SharedPlaybackTest {
    @Test fun segmentGapsRewindsAndPreviewDuration() {
        val times = longArrayOf(0, 2000, 1000, 81000, 89000)
        val raw = RouteGeometry.playbackTimelineSeconds(times.size, { times[it] }, { it == 3 })
        assertArrayEquals(doubleArrayOf(0.0, 2.0, 2.0, 12.0, 20.0), raw, 0.0)
        val scaled = RouteGeometry.scalePlaybackTimeline(raw, 10.0)
        assertArrayEquals(doubleArrayOf(0.0, 1.0, 1.0, 6.0, 10.0), scaled, 0.0)
        assertEquals(2.5f, RouteGeometry.playbackIndexAt(scaled, 3.5), 0f)
        assertEquals(1f, RouteGeometry.playbackIndexAt(scaled, 1.0), 0f)
        assertEquals(20.0, raw.last(), 0.0)
    }

    @Test fun emptySingleAndAllEqualTimestamps() {
        assertTrue(RouteGeometry.scalePlaybackTimeline(doubleArrayOf(), 8.0).isEmpty())
        assertArrayEquals(doubleArrayOf(0.0), RouteGeometry.scalePlaybackTimeline(doubleArrayOf(0.0), 8.0), 0.0)
        assertArrayEquals(doubleArrayOf(0.0, 4.0, 8.0), RouteGeometry.scalePlaybackTimeline(DoubleArray(3), 8.0), 0.0)
    }

    @Test fun distanceUsesHostSegmentPolicy() {
        val distances = RouteGeometry.cumulativeDistances(listOf(2.0, 5.0, 99.0, 101.0)) { prev, next ->
            if (next == 99.0) 0.0 else next - prev
        }
        assertArrayEquals(doubleArrayOf(0.0, 3.0, 3.0, 5.0), distances, 0.0)
    }
}
