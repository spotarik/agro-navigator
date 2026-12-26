package ua.agronavigator.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VersionsTest {
    @Test fun comparesNumbersNotText() {
        assertTrue(Versions.isNewer("v0.10", "0.9"))
        assertTrue(Versions.isNewer("1.0", "0.99"))
        assertTrue(Versions.isNewer("0.9.1", "0.9"))
    }

    @Test fun sameOrOlderIsNotNewer() {
        assertFalse(Versions.isNewer("v0.9", "0.9"))
        assertFalse(Versions.isNewer("0.9.0", "0.9"))
        assertFalse(Versions.isNewer("0.8", "0.9"))
    }

    @Test fun ignoresTagsThatAreNotVersions() {
        assertFalse(Versions.isNewer("test", "0.9"))
        assertFalse(Versions.isNewer("v1.0-beta", "0.9"))
    }
}
