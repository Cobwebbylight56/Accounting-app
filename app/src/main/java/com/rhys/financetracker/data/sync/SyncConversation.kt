package com.rhys.financetracker.data.sync

import com.rhys.financetracker.core.result.AppResult
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.SequenceInputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.abs
import kotlinx.coroutines.channels.Channel
import org.json.JSONArray
import org.json.JSONObject

/**
 * What two phones say to each other, once they're connected. Knows nothing
 * of how they are — PhoneSync carries the messages — so it can be tested
 * with two of them talking directly.
 *
 * Each message is a type, a JSON header, and a body of the length the
 * header gives. Both say HELLO: who they are, which version of the app, what
 * their clock says, and a number made up for this conversation. Syncing,
 * each then proves it holds the secret from pairing, in an answer that only
 * fits this link, this direction and these two numbers. Until that's
 * checked nothing about the household is sent, and nothing else is listened
 * to. Then each sends its household, merges the other's, asks for the
 * receipt pictures it hasn't got, and says when it's done.
 *
 * Pairing, the four digits both people checked stand in for the proof, and
 * the household goes one way. The pair is only kept once the other phone
 * says the household is in.
 */
class SyncConversation(
    private val mode: PhoneSync.Mode,
    private val me: Me,
    private val keys: Keys,
    private val household: Household,
    private val pictures: Pictures,
    /** The same on both ends of this link, and on no other: Nearby's own token for it. */
    private val link: String,
    private val now: () -> Long,
    private val working: (String) -> Unit,
) {

    /** This phone, as it introduces itself. [dataVersion] is the database's: both must hold the same shape of record. */
    data class Me(val device: String, val name: String, val dataVersion: Int)

    /** Who this phone is paired with, and the secret they share. */
    interface Keys {
        val pairedDevice: String?
        fun newSecret(): String
        fun pair(device: String, name: String, secret: String)

        /** Holding the secret, shown for [words]; null when not paired. */
        fun proof(words: String): String?
    }

    interface Household {
        suspend fun snapshot(device: String): JSONObject
        suspend fun merge(theirs: JSONObject, device: String): HouseholdSync.Outcome
        suspend fun adopt(theirs: JSONObject, device: String): AppResult<HouseholdSync.Outcome>
    }

    /** The receipts' pictures and the words read from them, as files. */
    interface Pictures {
        fun have(name: String): Boolean

        /** The files kept for a receipt named [name]. */
        fun filesFor(name: String): List<File>

        /** Where a file called [name] goes, or null when it isn't a receipt's. */
        fun placeFor(name: String): File?
    }

    /** Said to the person holding the phone. */
    class Stopped(message: String) : Exception(message)

    /** A message on its way out: [open] gives its bytes, read once it's its turn. After the [last] there are no more. */
    class Outgoing(val last: Boolean = false, val open: () -> InputStream)

    /** What to send, in order. Taken one at a time, each sent before the next. */
    val outbox = Channel<Outgoing>(Channel.UNLIMITED)

    private val myNumber = SyncIds.newUid()
    private var theirs: Hello? = null
    private var verified = false
    private var secret: String? = null
    private var asked: Set<String> = emptySet()
    private var gotAll = false
    private var sentAll = false
    private var saidDone = false

    @Volatile
    var outcome: HouseholdSync.Outcome? = null
        private set

    /** The other phone has said it's finished too. */
    @Volatile
    var otherFinished = false
        private set

    private data class Hello(val device: String, val name: String, val number: String)

    fun begin() = send(
        HELLO,
        JSONObject().put("protocol", PROTOCOL).put("data", me.dataVersion).put("mode", mode.name)
            .put("device", me.device).put("name", me.name).put("number", myNumber).put("clock", now()),
    )

    /** One message from the other phone; they have to be given in the order they came. */
    suspend fun receive(stream: InputStream) {
        val input = DataInputStream(stream)
        val type = input.readUTF()
        val header = JSONObject(input.readUTF())
        when (type) {
            HELLO -> return hello(header)
            PROOF -> return proved(header)
        }
        // 2.16 opened pairing without saying hello.
        if (theirs == null) throw Stopped(DIFFERENT_VERSIONS)
        // From here on it's the household: only with the phone it's meant for.
        if (!verified) throw Stopped("The other phone hasn't shown it's the right one, so nothing was sent.")
        when (type) {
            PAIR -> if (mode == PhoneSync.Mode.PAIR_JOIN) secret = header.optString("secret").ifBlank { null }
            SNAPSHOT -> bring(unpacked(body(input, header, MAX_HOUSEHOLD)))
            ADOPTED -> {
                // The household is in over there: now they're a pair.
                val other = theirs ?: return
                val shared = secret ?: return
                if (mode == PhoneSync.Mode.PAIR_HOST) keys.pair(other.device, other.name, shared)
            }
            WANT -> give(JSONArray(String(body(input, header, MAX_NAMES))))
            FILE -> keep(header, input)
            SENT_ALL -> {
                gotAll = true
                doneIfDone()
            }
            DONE -> otherFinished = true
        }
    }

    // ------------------------------------------------------------- who it is

    private suspend fun hello(header: JSONObject) {
        if (theirs != null) return
        if (header.optInt("protocol") != PROTOCOL || header.optInt("data") != me.dataVersion) {
            throw Stopped(DIFFERENT_VERSIONS)
        }
        val other = Hello(header.optString("device"), header.optString("name").ifBlank { "The other phone" }, header.optString("number"))
        if (other.device == me.device || other.number == myNumber || other.number.isBlank()) {
            throw Stopped("That's this phone answering itself, so nothing was sent.")
        }
        // Later changes win, by each phone's own clock.
        val apart = abs(now() - header.optLong("clock")) / 60_000
        if (apart >= MAX_CLOCK_MINUTES) {
            throw Stopped("The two phones' clocks are $apart minutes apart, so it can't tell which change came last. Set both to automatic time in Android's settings, then try again.")
        }
        theirs = other
        when (mode) {
            PhoneSync.Mode.SYNC -> {
                if (other.device != keys.pairedDevice || header.optString("mode") != mode.name) throw Stopped("That isn't the phone this one is paired with.")
                val answer = keys.proof(words(me.device, other.device, myNumber, other.number)) ?: throw Stopped("This phone isn't paired any more. Pair the two again.")
                send(PROOF, JSONObject().put("answer", answer))
            }
            PhoneSync.Mode.PAIR_HOST -> {
                if (header.optString("mode") != PhoneSync.Mode.PAIR_JOIN.name) throw Stopped(BOTH_THE_SAME)
                // Both people have said the digits match, or there'd be no link.
                verified = true
                val shared = keys.newSecret()
                secret = shared
                send(PAIR, JSONObject().put("secret", shared))
                working("Sending the household…")
                sendHousehold()
            }
            PhoneSync.Mode.PAIR_JOIN -> {
                if (header.optString("mode") != PhoneSync.Mode.PAIR_HOST.name) throw Stopped(BOTH_THE_SAME)
                verified = true
                working("Waiting for the household…")
            }
        }
    }

    private suspend fun proved(header: JSONObject) {
        if (mode != PhoneSync.Mode.SYNC || verified) return
        val other = theirs ?: throw Stopped("The other phone didn't say who it is.")
        val expected = keys.proof(words(other.device, me.device, other.number, myNumber))
        val answer = header.optString("answer")
        if (expected == null || !java.security.MessageDigest.isEqual(expected.toByteArray(), answer.toByteArray())) {
            throw Stopped("The other phone couldn't prove it's the paired one, so nothing was sent. If you've paired either phone again since, pair these two again.")
        }
        verified = true
        working("Sending this phone's changes…")
        // Before anything of theirs goes in, so both start from what each had.
        sendHousehold()
    }

    /** What an answer is given for: this link, this direction, these two numbers. An answer can't be sent back or passed on. */
    private fun words(from: String, to: String, fromNumber: String, toNumber: String) =
        listOf("sync", link, from, to, fromNumber, toNumber).joinToString("|")

    // --------------------------------------------------------- the household

    private suspend fun sendHousehold() {
        val json = household.snapshot(me.device).toString()
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(json.toByteArray()) } }.toByteArray()
        send(SNAPSHOT, JSONObject(), packed)
    }

    private suspend fun bring(json: JSONObject) {
        val other = theirs ?: return
        if (outcome != null) return
        working("Putting in the other phone's changes…")
        val result = when (mode) {
            // The household phone gives; it takes nothing.
            PhoneSync.Mode.PAIR_HOST -> return
            PhoneSync.Mode.SYNC -> household.merge(json, me.device)
            PhoneSync.Mode.PAIR_JOIN -> {
                val shared = secret ?: throw Stopped("The other phone didn't finish pairing. Try again.")
                when (val adopted = household.adopt(json, me.device)) {
                    is AppResult.Failure -> throw Stopped(adopted.message)
                    is AppResult.Success -> {
                        keys.pair(other.device, other.name, shared)
                        send(ADOPTED, JSONObject())
                        adopted.data
                    }
                }
            }
        }
        outcome = result
        val missing = result.receiptFilesNamed.filterNot(pictures::have)
        asked = missing.toSet()
        send(WANT, JSONObject(), JSONArray(missing).toString().toByteArray())
        // The one taking the household has no pictures the other needs.
        if (mode == PhoneSync.Mode.PAIR_JOIN) sentAll = true
        working(if (missing.isEmpty()) "Finishing…" else "Fetching ${missing.size} receipt ${if (missing.size == 1) "picture" else "pictures"}…")
    }

    private fun give(names: JSONArray) {
        for (i in 0 until names.length()) {
            val name = names.optString(i)
            if (pictures.placeFor(name) == null) continue
            for (file in pictures.filesFor(name)) {
                if (file.isFile) sendFile(name, file)
            }
        }
        send(SENT_ALL, JSONObject())
        sentAll = true
        if (mode == PhoneSync.Mode.PAIR_HOST) gotAll = true
        doneIfDone()
    }

    /** A picture asked for, kept only once all of it has come. */
    private fun keep(header: JSONObject, input: DataInputStream) {
        val length = header.optLong("length", -1)
        if (header.optString("for") !in asked || length < 0 || length > MAX_PICTURE) return
        val place = pictures.placeFor(header.optString("name")) ?: return
        val partial = File(place.parentFile, place.name + ".part")
        try {
            place.parentFile?.mkdirs()
            partial.outputStream().use { copyExactly(input, it, length) }
            if (!partial.renameTo(place)) throw Stopped("Couldn't save a receipt picture on this phone.")
        } finally {
            partial.delete()
        }
    }

    private fun doneIfDone() {
        if (!gotAll || !sentAll || saidDone) return
        saidDone = true
        send(DONE, JSONObject())
    }

    // ------------------------------------------------------------- messages

    private fun send(type: String, header: JSONObject, body: ByteArray = ByteArray(0)) {
        val start = start(type, header.put("length", body.size.toLong()))
        outbox.trySend(Outgoing(last = type == DONE) { SequenceInputStream(ByteArrayInputStream(start), ByteArrayInputStream(body)) })
    }

    private fun sendFile(wanted: String, file: File) {
        // Opened when its turn comes: a year of receipts isn't held in memory.
        outbox.trySend(
            Outgoing {
                val start = start(FILE, JSONObject().put("for", wanted).put("name", file.name).put("length", file.length()))
                SequenceInputStream(ByteArrayInputStream(start), file.inputStream())
            },
        )
    }

    private fun start(type: String, header: JSONObject): ByteArray = ByteArrayOutputStream().also { out ->
        DataOutputStream(out).apply {
            writeUTF(type)
            writeUTF(header.toString())
            flush()
        }
    }.toByteArray()

    private fun body(input: DataInputStream, header: JSONObject, limit: Long): ByteArray {
        val length = header.optLong("length", -1)
        if (length < 0 || length > limit) throw Stopped("The other phone sent something this one can't read.")
        return ByteArrayOutputStream().also { copyExactly(input, it, length) }.toByteArray()
    }

    private fun copyExactly(input: InputStream, out: java.io.OutputStream, length: Long) {
        val buffer = ByteArray(64 * 1024)
        var left = length
        while (left > 0) {
            val read = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (read < 0) throw EOFException("The connection dropped part-way.")
            out.write(buffer, 0, read)
            left -= read
        }
    }

    private fun unpacked(packed: ByteArray): JSONObject {
        val out = ByteArrayOutputStream()
        GZIPInputStream(ByteArrayInputStream(packed)).use { zip ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = zip.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                if (out.size() > MAX_UNPACKED) throw Stopped("The other phone sent more than this one can take in.")
            }
        }
        return JSONObject(String(out.toByteArray()))
    }

    companion object {
        /** Raised whenever the two phones would no longer understand each other. 2.16 was 1. */
        const val PROTOCOL = 2

        private const val MAX_CLOCK_MINUTES = 5L
        private const val MAX_HOUSEHOLD = 100L * 1024 * 1024
        private const val MAX_UNPACKED = 300L * 1024 * 1024
        private const val MAX_NAMES = 10L * 1024 * 1024
        private const val MAX_PICTURE = 60L * 1024 * 1024

        private const val DIFFERENT_VERSIONS = "The two phones have different versions of the app. Put the same version on both, then try again."
        private const val BOTH_THE_SAME = "Tap a different button on each phone: This phone has our money on one, Take the other phone's on the other."

        private const val HELLO = "hello"
        private const val PROOF = "proof"
        private const val PAIR = "pair"
        private const val SNAPSHOT = "snapshot"
        private const val ADOPTED = "adopted"
        private const val WANT = "want"
        private const val FILE = "file"
        private const val SENT_ALL = "sent-all"
        private const val DONE = "done"
    }
}
