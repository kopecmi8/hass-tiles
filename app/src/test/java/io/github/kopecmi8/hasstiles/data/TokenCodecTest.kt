package io.github.kopecmi8.hasstiles.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

class TokenCodecTest {

    private fun newKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private val key = newKey()
    private val codec = TokenCodec { key }

    /** Shaped like a Home Assistant long-lived token (a JWT); not a real one. */
    private val token = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJ0ZXN0In0.c2lnbmF0dXJlLW5vdC1yZWFs"

    @Test
    fun `a token comes back as it was`() {
        listOf(token, "", "žluťoučký kůň 🐎", " spaces around ").forEach {
            assertEquals(it, codec.decrypt(codec.encrypt(it)))
        }
    }

    @Test
    fun `the stored value doesn't contain the token`() {
        val stored = codec.encrypt(token)
        assertFalse(stored.contains(token))
        assertFalse(String(Base64.getDecoder().decode(stored)).contains(token))
    }

    @Test
    fun `the stored value is one line of padded standard Base64, as android Base64 NO_WRAP wrote it`() {
        val stored = codec.encrypt(token)
        assertTrue(stored, stored.matches(Regex("[A-Za-z0-9+/]+=*")))
        // 12 bytes of IV, the ciphertext as long as the token, 16 bytes of tag.
        assertEquals(12 + token.length + 16, Base64.getDecoder().decode(stored).size)
    }

    @Test
    fun `a fixed test vector in the stored format reads back`() {
        // AES-GCM with a fixed key and IV, laid out as above. Saved tokens read because
        // java.util.Base64 writes exactly what android.util.Base64 NO_WRAP did.
        val fixedKey = SecretKeySpec(ByteArray(16) { it.toByte() }, "AES")
        val stored = "AAECAwQFBgcICQoL5wPMqwhf2FoMCAcmUJqoaBV5T/8s"
        assertEquals("token", TokenCodec { fixedKey }.decrypt(stored))
    }

    @Test
    fun `the same token encrypts differently every time`() {
        assertNotEquals(codec.encrypt(token), codec.encrypt(token))
    }

    @Test
    fun `another key can't read it`() {
        val stored = codec.encrypt(token)
        assertNull(TokenCodec { newKey() }.decrypt(stored))
    }

    @Test
    fun `a changed byte is noticed`() {
        val bytes = Base64.getDecoder().decode(codec.encrypt(token))
        for (index in listOf(0, 11, 12, bytes.size - 1)) {
            val damaged = bytes.copyOf().also { it[index] = (it[index].toInt() xor 1).toByte() }
            assertNull("byte $index", codec.decrypt(Base64.getEncoder().encodeToString(damaged)))
        }
    }

    @Test
    fun `damaged or foreign values give null instead of failing`() {
        val stored = codec.encrypt(token)
        listOf("", "not base64!", "AAAA", stored.dropLast(4), token).forEach {
            assertNull(it, codec.decrypt(it))
        }
    }
}
