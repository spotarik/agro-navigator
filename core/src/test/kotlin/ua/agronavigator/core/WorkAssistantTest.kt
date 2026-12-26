package ua.agronavigator.core

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkAssistantTest {
    private val perLat = 111_195.08
    private val perLon = perLat * cos(Math.toRadians(49.0))

    private inner class Rig(val drift: Double = 0.0, seed: Int = 1) {
        var s = WorkSession(6.0)
        val a = WorkAssistant()
        val r = java.util.Random(seed.toLong())
        var t = 0L; var ex = 0.0; var ey = 0.0; var x = 0.0; var y = 0.0
        val seen = ArrayList<Prompt>()
        fun at(px: Double, py: Double) = apply { x = px; y = py }
        fun go(vararg pts: Pair<Double, Double>) {
            for ((px, py) in pts) {
                val x0 = x; val y0 = y
                val n = ceil(hypot(px - x0, py - y0) / 1.5).toInt()
                for (i in 1..n) { x = x0 + (px - x0) * i / n; y = y0 + (py - y0) * i / n; tick(1.5) }
            }
        }
        fun stand(sec: Int) = repeat(sec) { tick(0.0) }
        private fun tick(speed: Double) {
            ex = ex * (1 - 1.0 / 300) + r.nextGaussian() * drift * sqrt(2.0 / 300)
            ey = ey * (1 - 1.0 / 300) + r.nextGaussian() * drift * sqrt(2.0 / 300)
            t += 1000
            val lat = 49.0 + (y + ey) / perLat; val lon = 32.0 + (x + ex) / perLon
            if (speed > 0) s.add(lat, lon, t)
            val before = a.prompt
            a.update(s, lat, lon, speed, t)
            if (a.prompt != null && a.prompt != before) seen += a.prompt!!
        }
        fun unload() { s = s.copyUntil(a.mark); s.pause() }
        fun lap() { at(3.0, 3.0); go(399.0 to 3.0, 399.0 to 249.0, 3.0 to 249.0, 3.0 to 3.0) }
        fun rows(from: Double, until: Double) {
            var row = from; var right = true
            while (row < until) {
                if (right) go(6.0 to row, 396.0 to row) else go(396.0 to row, 6.0 to row)
                right = !right; row += 6
            }
        }
    }

    @Test fun asksAfterStopping() {
        val g = Rig(); g.go(200.0 to 0.0); g.stand(5)
        assertNull(g.a.prompt)
        g.stand(5)
        assertEquals(Prompt.UNLOAD, g.a.prompt)
    }

    @Test fun doesNotAskBeforeAnythingIsCut() {
        val g = Rig(); g.stand(60)
        assertNull(g.a.prompt)
    }

    @Test fun noMeansNoUntilTheNextStop() {
        val g = Rig(); g.go(200.0 to 0.0); g.stand(10); g.a.dismiss(g.s); g.stand(300)
        assertNull(g.a.prompt)
        g.go(300.0 to 0.0); g.stand(10)
        assertEquals(Prompt.UNLOAD, g.a.prompt)
    }

    @Test fun lateAnswerRemovesTheTrip() {
        val g = Rig(); g.go(200.0 to 0.0)
        val before = g.s.workedM2
        g.stand(10); g.go(200.0 to 100.0)
        assertTrue(g.s.workedM2 > before + 400)
        assertEquals(Prompt.UNLOAD, g.a.prompt)
        g.unload()
        assertEquals(before, g.s.workedM2)
        assertTrue(g.s.paused)
    }

    @Test fun questionDisappearsWhenWorkGoesOn() {
        val g = Rig(); g.go(200.0 to 0.0); g.stand(10); g.go(500.0 to 0.0)
        assertNull(g.a.prompt)
    }

    @Test fun offersToResumeBackAtTheSamePlace() {
        val g = Rig(); g.go(200.0 to 0.0); g.stand(10); g.unload()
        g.go(200.0 to -300.0); g.stand(120)
        assertNull(g.a.prompt)
        g.go(206.0 to 0.0, 215.0 to 0.0)
        assertEquals(Prompt.RESUME, g.a.prompt)
    }

    @Test fun offersToResumeOnUncutGroundInsideTheField() {
        val g = Rig(); g.lap(); g.rows(9.0, 60.0); g.stand(10); g.unload()
        g.go(396.0 to -100.0); g.stand(60); g.go(200.0 to 3.0, 200.0 to 40.0)
        assertNull(g.a.prompt)
        g.go(200.0 to 90.0)
        assertEquals(Prompt.RESUME, g.a.prompt)
    }

    @Test fun offersToFinishOnlyWhenTheFieldIsCut() {
        for (drift in listOf(0.0, 1.0, 1.5)) for (seed in 1..8) {
            val g = Rig(drift, seed); g.lap(); g.rows(9.0, 240.0)
            g.stand(10)
            assertEquals(Prompt.UNLOAD, g.a.prompt, "one pass left, drift $drift, left ${g.s.leftM2()}")
            g.a.dismiss(g.s)
            g.go(6.0 to 243.0, 396.0 to 243.0, 6.0 to 243.0)
            g.stand(10)
            println("drift $drift seed $seed: left %.0f m2".format(assertNotNull(g.s.leftM2())))
            assertTrue(Prompt.FINISH in g.seen || drift > 1.0, "drift $drift seed $seed")
        }
    }

    @Test fun smallFieldIsOfferedToo() {
        val g = Rig()
        g.at(3.0, 3.0); g.go(117.0 to 3.0, 117.0 to 57.0, 3.0 to 57.0, 3.0 to 3.0)
        var row = 9.0
        while (row < 46) { g.go(6.0 to row, 114.0 to row, 114.0 to row + 6, 6.0 to row + 6); row += 12 }
        println("drift small field left ${g.s.leftM2()}")
        g.stand(10)
        assertEquals(Prompt.FINISH, g.a.prompt)
    }

    @Test fun copyKeepsEverythingUpToTheMark() {
        val g = Rig(); g.lap(); g.s.pause(); g.s.resume(); g.rows(9.0, 30.0)
        val copy = g.s.copyUntil(g.s.eventCount)
        assertEquals(g.s.workedM2, copy.workedM2)
        assertEquals(g.s.fieldM2, copy.fieldM2)
        assertEquals(g.s.eventCount, copy.eventCount)
    }
}
