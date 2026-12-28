package com.bili.tv

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Guards the repository license and attribution metadata for open-source distribution. */
class LicenseMetadataTest {

    @Test
    fun repositoryUsesApacheLicenseTwoZero() {
        val license = repoFile("LICENSE").readText()
        val notice = repoFile("NOTICE").readText()
        assertTrue("LICENSE must be Apache License 2.0", license.contains("Apache License"))
        assertTrue("LICENSE must be version 2.0", license.contains("Version 2.0, January 2004"))
        assertTrue("NOTICE must reference Apache License 2.0", notice.contains("Apache License, Version 2.0"))
        assertFalse("LICENSE must not remain proprietary", license.contains("Proprietary License"))
        assertFalse("NOTICE must not remain proprietary", notice.contains("proprietary"))
    }

    private fun repoFile(name: String): File {
        val candidates = listOf(
            File(name),
            File("../$name"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Cannot locate $name from ${System.getProperty("user.dir")}")
    }
}
