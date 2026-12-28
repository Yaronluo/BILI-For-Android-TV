package com.bili.tv

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Release identification regression: versionCode 158 / versionName 1.30.6.
 */
class BuildConfigVersionTest {

    @Test
    fun releaseIsVersionCodeOneFiveEight() {
        val source = buildFileSource()
        assertTrue(
            "versionCode must be 158",
            source.contains("versionCode = 158"),
        )
    }

    @Test
    fun releaseIsVersionNameOneThirtySix() {
        val source = buildFileSource()
        assertTrue(
            "versionName must be 1.30.6",
            source.contains("versionName = \"1.30.6\""),
        )
    }

    private fun buildFileSource(): String {
        val candidates = listOf(
            File("app/build.gradle.kts"),
            File("../app/build.gradle.kts"),
            File("build.gradle.kts"),
            File("../build.gradle.kts"),
        )
        return candidates.firstOrNull { it.isFile && it.readText().contains("versionCode =") }?.readText()
            ?: error("Cannot locate app/build.gradle.kts from ${System.getProperty("user.dir")}")
    }
}
