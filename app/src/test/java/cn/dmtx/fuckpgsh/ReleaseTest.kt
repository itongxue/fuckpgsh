package cn.dmtx.fuckpgsh

import org.junit.Assert.*
import org.junit.Test

class ReleaseTest {
    private val asset = ReleaseAsset("fuckpgsh-0.1.10.apk",
        "https://github.com/maobenda/fuckpgsh/releases/download/v0.1.10/fuckpgsh-0.1.10.apk", "uploaded")

    @Test fun comparesNumericComponents() {
        val release = Release("v0.1.10", listOf(asset))
        assertTrue(release.newerThan("0.1.9"))
        assertFalse(release.newerThan("0.1.10"))
        assertFalse(release.newerThan("0.2.0"))
        assertFalse(release.newerThan("1.0.0"))
        assertTrue(Release("1.0.0", emptyList()).newerThan("0.99.99"))
    }

    @Test fun rejectsInvalidOrUnstableTags() {
        for (tag in listOf("", "v1.2", "0.1.6-beta", "v1.0.0/../../", "99999999999.1.1")) {
            assertThrows(IllegalArgumentException::class.java) { Release(tag, emptyList()) }
        }
    }

    @Test fun acceptsOnlyExpectedUploadedApk() {
        val wrong = listOf(asset.copy(state = "new"), asset.copy(name = "debug.apk"),
            asset.copy(url = "https://example.org/fuckpgsh-0.1.10.apk"))
        assertNull(Release("v0.1.10", wrong).download)
        assertNull(Release("v0.1.11", listOf(asset)).download)
        assertEquals(asset.url, Release("v0.1.10", wrong + asset).download)
        assertEquals("$PROJECT_URL/releases/tag/v0.1.10", Release("v0.1.10", emptyList()).page)
    }
}
