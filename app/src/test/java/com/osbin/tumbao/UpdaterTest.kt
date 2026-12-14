package com.osbin.tumbao

import com.osbin.tumbao.data.Updater
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test

class UpdaterTest {
    @Test fun versiones() {
        assertTrue(Updater.isNewer("0.9.1", "0.9.0"))
        assertTrue(Updater.isNewer("v0.10.0", "0.9.12"))
        assertTrue(Updater.isNewer("1.0", "0.9.9"))
        assertFalse(Updater.isNewer("0.9.0", "0.9.0"))
        assertFalse(Updater.isNewer("0.8.1", "0.9.0"))
    }

    @Test fun releaseRealDeGitHub() {
        val json = OkHttpClient().newCall(Request.Builder().url("https://api.github.com/repos/${Updater.REPO}/releases/latest")
            .header("Accept", "application/vnd.github+json").build()).execute().use { it.body!!.string() }
        val r = Updater.parse(json)
        println("RELEASE ${r?.version} ${r?.apkName} ${r?.apkSize} ${r?.apkUrl}")
        assertNotNull(r)
        assertTrue(r!!.apkName.endsWith(".apk") && r.apkUrl.startsWith("https://github.com/"))
    }
}
