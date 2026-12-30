package com.bili.tv

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Release identification regression: versionCode 159 / versionName 1.30.7.
 */
class BuildConfigVersionTest {

    @Test
    fun releaseIsVersionCodeOneFiveNine() {
        val source = buildFileSource()
        assertTrue(
            "versionCode must be 159",
            source.contains("versionCode = 159"),
        )
    }

    @Test
    fun releaseIsVersionNameOneThirtySeven() {
        val source = buildFileSource()
        assertTrue(
            "versionName must be 1.30.7",
            source.contains("versionName = \"1.30.7\""),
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
