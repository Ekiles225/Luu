package com.aura.music

import com.aura.music.data.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URL

class UpdaterTest {
    @Test fun versionsCompareNumerically() {
        assertTrue(Updater.isNewer("0.3.0", "0.2.0"))
        assertTrue(Updater.isNewer("0.10.0", "0.9.5"))
        assertTrue(Updater.isNewer("1.0", "0.9.9"))
        assertFalse(Updater.isNewer("0.2.0", "0.2.0"))
        assertFalse(Updater.isNewer("0.2.0", "0.3.0"))
        assertTrue(Updater.isNewer("0.2.0", "0.1.0-test"))
    }

    @Test fun ignoresApksFromOtherPlaces() {
        val json = """{"tag_name":"v9.9.9","body":"x","assets":[{"name":"Luu.apk","browser_download_url":"https://evil.example/Luu.apk","size":1}]}"""
        assertNull(Updater.parseRelease(json))
    }

    /** Contra GitHub de verdad: la última release publicada se entiende y trae Luu.apk. */
    @Test fun parsesRealLatestRelease() {
        val json = URL("https://api.github.com/repos/Ekiles225/Luu/releases/latest").readText()
        val update = Updater.parseRelease(json)!!
        assertTrue(update.apkUrl.endsWith("/Luu.apk"))
        assertTrue(update.sizeBytes > 1_000_000)
        assertEquals(update.version, update.version.trim())
    }
}
