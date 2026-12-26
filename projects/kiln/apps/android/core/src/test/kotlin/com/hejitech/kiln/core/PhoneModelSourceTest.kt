package com.hejitech.kiln.core

import com.hejitech.kiln.core.models.PhoneModelSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PhoneModelSourceTest {
    @Test fun matchesTheLock() {
        // core's tests run in apps/android/core; the lock is projects/kiln/runtime/phone-model.lock.
        val lock = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "runtime/phone-model.lock") }.first { it.exists() }
        val model = lock.readLines().map { it.trim().split(Regex("\\s+")) }.first { it.size >= 4 && it[0] == "blob" && it[1] == "model" }
        assertEquals(model[3], PhoneModelSource.SHA256)
        assertEquals(model[4].toLong(), PhoneModelSource.SIZE)
        assertTrue(PhoneModelSource.URLS.all { it.startsWith("https://") && it.endsWith(PhoneModelSource.SHA256) })
    }

    @Test fun resumes() {
        assertNull(PhoneModelSource.range(0))
        assertEquals("bytes=1000-", PhoneModelSource.range(1000))
        assertNull(PhoneModelSource.range(PhoneModelSource.SIZE))
        assertEquals("1.1 GB", PhoneModelSource.sizeLabel())
    }
}
