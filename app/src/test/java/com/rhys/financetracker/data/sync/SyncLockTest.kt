package com.rhys.financetracker.data.sync

import java.io.EOFException
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The encryption between the two phones, without the phones. */
class SyncLockTest {

    private fun locks(
        links: Pair<String, String> = "link" to "link",
        hellos: Pair<String, String> = "from a" to "from a",
        secrets: Pair<String, String>? = null,
    ): Pair<SyncLock, SyncLock> {
        val (a, b) = SyncLock.Handshake() to SyncLock.Handshake()
        fun remembered(secret: String?) = secret?.let { known -> { words: String -> "$known/$words" } }
        // Second of each pair is what b was told.
        val one = a.agree(links.first, hellos.first, "from b", b.promise, b.key, remembered(secrets?.first))
        val two = b.agree(links.second, "from b", hellos.second, a.promise, a.key, remembered(secrets?.second))
        return one!! to two!!
    }

    private fun SyncLock.sealed(bytes: ByteArray) = seal(bytes.inputStream()).readBytes()
    private fun SyncLock.opened(bytes: ByteArray) = unseal(bytes.inputStream()).readBytes()

    private fun refused(block: () -> Unit) {
        try {
            block()
        } catch (expected: IOException) {
            assertTrue(expected is SyncLock.Broken || expected is EOFException)
            return
        }
        fail("should have been refused")
    }

    @Test
    fun `what one seals the other opens, whatever its length`() {
        val (a, b) = locks()
        assertEquals(a.digits, b.digits)
        assertEquals(a.pairSecret, b.pairSecret)
        for (size in listOf(0, 1, 65_535, 65_536, 65_537, 131_072, 300_000)) {
            val bytes = ByteArray(size) { (it * 7).toByte() }
            assertArrayEquals("a to b, $size", bytes, b.opened(a.sealed(bytes)))
            assertArrayEquals("b to a, $size", bytes, a.opened(b.sealed(bytes)))
        }
    }

    @Test
    fun `the same words never look the same twice`() {
        val (a, _) = locks()
        assertFalse(a.sealed("hello".toByteArray()).contentEquals(a.sealed("hello".toByteArray())))
    }

    @Test
    fun `changed anywhere, it doesn't open`() {
        for (at in 0 until 30) {
            val (a, b) = locks()
            val sealed = a.sealed("nine bytes".toByteArray())
            sealed[at] = (sealed[at].toInt() xor 1).toByte()
            refused { b.opened(sealed) }
        }
    }

    @Test
    fun `cut short, even between pieces, it doesn't open`() {
        val piece = 5 + 65_536 + 16
        for (kept in listOf(0, 3, piece - 1, piece, piece + 4)) {
            val (a, b) = locks()
            val sealed = a.sealed(ByteArray(100_000))
            refused { b.opened(sealed.copyOf(kept)) }
        }
    }

    @Test
    fun `repeated, out of turn or sent back, it doesn't open`() {
        locks().let { (a, b) ->
            val once = a.sealed("one".toByteArray())
            b.opened(once)
            refused { b.opened(once) }
        }
        locks().let { (a, b) ->
            a.sealed("one".toByteArray())
            val second = a.sealed("two".toByteArray())
            refused { b.opened(second) }
        }
        locks().let { (a, _) -> refused { a.opened(a.sealed("one".toByteArray())) } }
    }

    @Test
    fun `another link, other words said or another secret make another lock`() {
        val same = "s" to "s"
        for ((a, b) in listOf(
            locks(links = "one" to "two", secrets = same),
            locks(hellos = "from a" to "from someone", secrets = same),
            locks(secrets = "s" to "t"),
        )) {
            refused { b.opened(a.sealed("one".toByteArray())) }
            assertFalse(a.pairSecret == b.pairSecret)
        }
        val (a, b) = locks(secrets = same)
        assertEquals("one", String(b.opened(a.sealed("one".toByteArray()))))
    }

    @Test
    fun `a key not promised, not a key or sent back is refused`() {
        val (a, b) = SyncLock.Handshake() to SyncLock.Handshake()
        fun agree(promise: String, key: String) = a.agree("link", "a", "b", promise, key, null)
        assertNotNull(agree(b.promise, b.key))
        assertNull(agree(b.promise, SyncLock.Handshake().key))
        assertNull(agree(a.promise, a.key))
        // The promise of rubbish, kept.
        val rubbish = b.key.dropLast(8) + "AAAAAAA="
        val promise = java.security.MessageDigest.getInstance("SHA-256").run {
            for (part in listOf("finance-tracker-promise", rubbish)) {
                update(java.nio.ByteBuffer.allocate(4).putInt(part.length).array())
                update(part.toByteArray())
            }
            digest().joinToString("") { "%02x".format(it) }
        }
        assertNull(agree(promise, rubbish))
    }
}
