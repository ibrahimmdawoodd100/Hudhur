package com.hudhur.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Base64

class BackupCryptoTest {
    private val b64 = Base64.getDecoder()
    private val key = "BwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwc="

    // Produced by WebCrypto exactly as shell/backup.js does (company "c123").
    private val iv = b64.decode("AwMDAwMDAwMDAwMD")
    private val data = b64.decode("XtzKbTxHfHgBYi09hjK+fs8GwjcATSWprAYuk56Yl1dhFRkARiV8RaxV9Mnqnw==")

    @Test fun opensFileMadeByThePage() {
        assertEquals("{\"info\":{\"nameAr\":\"شركة\"}}", BackupCrypto.decrypt(key, "c123", iv, data).decodeToString())
    }

    @Test fun pageCanOpenFileMadeInBackground() {
        val (iv2, ct) = BackupCrypto.encrypt(key, "c123", "{\"info\":{\"nameAr\":\"شركة\"}}".toByteArray(), iv)
        assertEquals(iv.toList(), iv2.toList())
        assertEquals(data.toList(), ct.toList())
    }

    @Test fun otherCompanyRefused() {
        assertThrows(Exception::class.java) { BackupCrypto.decrypt(key, "c999", iv, data) }
    }

    @Test fun otherKeyRefused() {
        assertThrows(Exception::class.java) { BackupCrypto.decrypt("CAgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAg=", "c123", iv, data) }
    }
}
