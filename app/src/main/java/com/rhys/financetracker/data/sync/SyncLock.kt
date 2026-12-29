package com.rhys.financetracker.data.sync

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.interfaces.ECPublicKey
import java.security.spec.ECFieldFp
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The app's own encryption between the two phones, whatever carries it.
 * Nearby encrypts its link too, but only the two phones can open this.
 *
 * Each conversation starts with a [Handshake]: both phones make a key pair
 * for this conversation alone, and work out the same secret from their own
 * private half and the other's public half (ECDH, P-256). Neither private
 * half is ever sent or stored, so what was sent can't be read afterwards,
 * even by somebody who gets hold of a phone.
 *
 * Each phone first promises its key, by sending its hash, and shows it only
 * once it holds the other's promise. Somebody in the middle therefore has to
 * choose their keys before seeing either phone's, and can't try keys until
 * both screens show the same digits: one guess in a million, once.
 *
 * Every message after that is sealed with AES-256-GCM, with a key for each
 * direction and a count that never repeats, so one that's been read, changed,
 * cut short, repeated, reordered or sent back doesn't open.
 */
class SyncLock private constructor(
    /** Pairing: what both screens show. The same only if nobody is in the middle. */
    val digits: String,
    /** Pairing: the secret both phones keep for later syncs. Worked out on each, never sent. */
    val pairSecret: String,
    sendKey: ByteArray,
    readKey: ByteArray,
) {
    /** Something that came didn't open: not from the other phone, or changed on the way. */
    class Broken : IOException("A message from the other phone didn't open.")

    private val sendKey = SecretKeySpec(sendKey, "AES")
    private val readKey = SecretKeySpec(readKey, "AES")
    private val sent = AtomicLong()
    private val opened = AtomicLong()

    /** [plain] sealed as it's read. Each message has to be read to its end before the next. */
    fun seal(plain: InputStream): InputStream = Sealing(plain)

    /** What was sealed, checked piece by piece: nothing is handed over before its piece has proved right. */
    fun unseal(sealed: InputStream): InputStream = Opening(sealed)

    private fun cipher(mode: Int, key: SecretKeySpec, count: Long, flag: Int): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG_BITS, ByteBuffer.allocate(12).putInt(0).putLong(count).array()))
            updateAAD(byteArrayOf(flag.toByte()))
        }

    /** A stream made of pieces, each got when the last is used up. */
    private abstract class Pieces : InputStream() {
        private var piece = ByteArray(0)
        private var at = 0

        /** The next piece, or null at the end. */
        protected abstract fun next(): ByteArray?

        private fun ready(): Boolean {
            while (at >= piece.size) {
                piece = next() ?: return false
                at = 0
            }
            return true
        }

        override fun read(): Int = if (ready()) piece[at++].toInt() and 0xff else -1

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (!ready()) return -1
            val count = minOf(length, piece.size - at)
            piece.copyInto(buffer, offset, at, at + count)
            at += count
            return count
        }
    }

    private inner class Sealing(private val plain: InputStream) : Pieces() {
        private var finished = false

        override fun next(): ByteArray? {
            if (finished) return null
            val chunk = ByteArray(CHUNK)
            var size = 0
            while (size < CHUNK) {
                val read = plain.read(chunk, size, CHUNK - size)
                if (read < 0) break
                size += read
            }
            // A full piece may have more after it; the last is always short, and may be empty.
            finished = size < CHUNK
            val flag = if (finished) LAST else MORE
            val sealed = cipher(Cipher.ENCRYPT_MODE, sendKey, sent.getAndIncrement(), flag).doFinal(chunk, 0, size)
            return ByteBuffer.allocate(5 + sealed.size).put(flag.toByte()).putInt(sealed.size).put(sealed).array()
        }

        override fun close() = plain.close()
    }

    private inner class Opening(sealed: InputStream) : Pieces() {
        private val input = DataInputStream(sealed)
        private var finished = false

        override fun next(): ByteArray? {
            if (finished) return null
            val flag = input.read()
            if (flag < 0) throw EOFException("The connection dropped part-way.")
            val size = input.readInt()
            if (flag != MORE && flag != LAST || size < TAG_BITS / 8 || size > CHUNK + TAG_BITS / 8) throw Broken()
            val piece = ByteArray(size).also(input::readFully)
            finished = flag == LAST
            return try {
                cipher(Cipher.DECRYPT_MODE, readKey, opened.getAndIncrement(), flag).doFinal(piece)
            } catch (wrong: GeneralSecurityException) {
                throw Broken()
            }
        }

        override fun close() = input.close()
    }

    /** This phone's half of agreeing the keys, for one conversation. */
    class Handshake {
        private val pair: KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

        /** The public half, shown once the other phone's [promise] is held. */
        val key: String = Base64.getEncoder().encodeToString(pair.public.encoded)

        /** Holds this phone to [key] without showing it. */
        val promise: String = promiseOf(key)

        /**
         * The lock both phones now share, or null when [theirKey] isn't what
         * they promised or isn't a key. It fits only this link, these two
         * hellos and these two keys: if either phone was told anything the
         * other didn't say, the two locks differ.
         *
         * [remembered], for phones already paired, turns the words given into
         * proof of the secret from pairing. Without the same secret on both,
         * the locks differ, so what one seals the other can't open.
         */
        fun agree(
            link: String,
            myHello: String,
            theirHello: String,
            theirPromise: String,
            theirKey: String,
            remembered: ((String) -> String)?,
        ): SyncLock? {
            if (theirKey == key || !same(promiseOf(theirKey), theirPromise)) return null
            val shared = try {
                KeyAgreement.getInstance("ECDH").apply {
                    init(pair.private)
                    doPhase(publicKey(theirKey) ?: return null, true)
                }.generateSecret()
            } catch (wrong: GeneralSecurityException) {
                return null
            }
            // Both phones list the two in the same order.
            val both = listOf(key to myHello, theirKey to theirHello).sortedBy { it.first }.flatMap { listOf(it.first, it.second) }
            val said = hash(listOf("finance-tracker-link-3", link) + both)
            val salt = remembered?.invoke("lock|$said") ?: "pairing"
            val root = hmac(salt.toByteArray(), shared)
            fun derived(purpose: String) = hmac(root, "$purpose|$said".toByteArray() + 1)
            val number = BigInteger(1, derived("digits").copyOf(8)).mod(BigInteger.valueOf(1_000_000)).toInt()
            return SyncLock(
                digits = "%03d %03d".format(java.util.Locale.ROOT, number / 1000, number % 1000),
                pairSecret = hex(derived("pair")),
                sendKey = derived("from|$key"),
                readKey = derived("from|$theirKey"),
            )
        }

        /** The other phone's key, only when it's on the curve this one uses. */
        private fun publicKey(encoded: String): ECPublicKey? {
            val bytes = try {
                Base64.getDecoder().decode(encoded)
            } catch (wrong: IllegalArgumentException) {
                return null
            }
            val theirs = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes)) as? ECPublicKey ?: return null
            val curve = (pair.public as ECPublicKey).params.curve
            if (theirs.params.curve != curve) return null
            val prime = (curve.field as? ECFieldFp)?.p ?: return null
            val x = theirs.w.affineX ?: return null
            val y = theirs.w.affineY ?: return null
            val onCurve = y.pow(2).mod(prime) == (x.pow(3) + curve.a * x + curve.b).mod(prime)
            return theirs.takeIf { onCurve && x.signum() >= 0 && x < prime && y.signum() >= 0 && y < prime }
        }
    }

    companion object {
        private const val CHUNK = 64 * 1024
        private const val TAG_BITS = 128
        private const val MORE = 0
        private const val LAST = 1

        private fun promiseOf(key: String) = hash(listOf("finance-tracker-promise", key))

        private fun same(one: String, two: String) = MessageDigest.isEqual(one.toByteArray(), two.toByteArray())

        /** Each part with its length first, so no two lists come out the same. */
        private fun hash(parts: List<String>): String {
            val all = ByteArrayOutputStream()
            for (part in parts) {
                val bytes = part.toByteArray()
                all.write(ByteBuffer.allocate(4).putInt(bytes.size).array())
                all.write(bytes)
            }
            return hex(MessageDigest.getInstance("SHA-256").digest(all.toByteArray()))
        }

        private fun hmac(key: ByteArray, words: ByteArray): ByteArray =
            Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(words)

        private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
    }
}
