package com.hudhur.manager

import com.hudhur.core.backup.Backup
import com.hudhur.core.backup.BackupHeader
import com.hudhur.core.data.AppError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackupSecurityTest {
    private val keyA = Backup.newKey()
    private val keyB = Backup.newKey()
    private val data = mapOf(
        "employees" to mapOf("e1" to mapOf("name" to "أحمد", "salary" to 500L)),
        "settings" to mapOf("geoZone" to mapOf("enabled" to true, "zones" to listOf(mapOf("lat" to 33.3, "lng" to 44.4, "radius" to 300.0, "name" to "الرئيسي")))),
    )
    private fun file(cid: String = "c1", key: String = keyA) = Backup.encrypt(BackupHeader(cid, "شركة", 1L, "manager"), key, data)

    @Test fun ownCompanyOpens() {
        val (h, d) = Backup.decrypt(file(), keyA, "c1")
        assertEquals("c1", h.cid)
        @Suppress("UNCHECKED_CAST")
        val zones = ((d["settings"] as Map<String, Any?>)["geoZone"] as Map<String, Any?>)["zones"]
        assertEquals(true, zones is List<*>) // lists survive the round trip (restorable to Firebase)
        assertEquals("أحمد", ((d["employees"] as Map<*, *>)["e1"] as Map<*, *>)["name"])
    }

    @Test fun otherCompanyRefused() { assertThrows(AppError::class.java) { Backup.decrypt(file(), keyA, "c2") } }

    @Test fun otherKeyRefused() { assertThrows(AppError::class.java) { Backup.decrypt(file(), keyB, "c1") } }

    @Test fun relabelledHeaderRefused() {
        // someone edits the company id inside the file so it "looks" like company c2's
        val f = file()
        val s = String(f, Charsets.ISO_8859_1).replaceFirst("\"cid\":\"c1\"", "\"cid\":\"c2\"").toByteArray(Charsets.ISO_8859_1)
        assertThrows(AppError::class.java) { Backup.decrypt(s, keyA, "c2") }
    }

    @Test fun garbageRefused() { assertThrows(AppError::class.java) { Backup.decrypt(ByteArray(100), keyA, "c1") } }
}
