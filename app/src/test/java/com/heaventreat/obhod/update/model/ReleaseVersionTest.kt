package com.heaventreat.obhod.update.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseVersionTest {
    @Test
    fun comparesNumericComponentsRatherThanStrings() {
        assertEquals(1, ReleaseVersion.parse("v2.10")!!.compareTo(ReleaseVersion.parse("2.9")!!))
        assertEquals(0, ReleaseVersion.parse("v2.0")!!.compareTo(ReleaseVersion.parse("2.0.0")!!))
        assertEquals(-1, ReleaseVersion.parse("v1.9")!!.compareTo(ReleaseVersion.parse("2.0")!!))
    }

    @Test
    fun rejectsNonVersionTags() {
        assertNull(ReleaseVersion.parse("release-v2.0"))
        assertNull(ReleaseVersion.parse("v2.0-beta"))
    }

    @Test
    fun parsesWildcardVersions() {
        assertEquals(0, ReleaseVersion.parse("2.3.x")!!.compareTo(ReleaseVersion.parse("2.3.0")!!))
        assertEquals(0, ReleaseVersion.parse("v2.3.X")!!.compareTo(ReleaseVersion.parse("2.3")!!))
        assertTrue(ReleaseVersion.parse("2.3.*")!!.hasWildcard())
        assertEquals(0, ReleaseVersion.parse("2.3.*")!!.compareTo(ReleaseVersion.parse("2.3.0")!!))
        assertNull(ReleaseVersion.parse("2.x.beta"))
    }

    @Test
    fun wildcardMatchesAnyNumberInThatPosition() {
        val wildcard = ReleaseVersion.parse("v2.3.x")!!
        assertTrue(wildcard.matches(ReleaseVersion.parse("2.3.1")!!))
        assertTrue(wildcard.matches(ReleaseVersion.parse("2.3")!!))
        assertFalse(wildcard.matches(ReleaseVersion.parse("2.4.1")!!))
        assertFalse(wildcard.matches(ReleaseVersion.parse("3.3.1")!!))
        assertTrue(ReleaseVersion.parse("2.3.1")!!.matches(wildcard))
    }
}
