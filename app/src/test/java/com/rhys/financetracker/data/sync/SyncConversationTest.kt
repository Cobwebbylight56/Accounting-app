package com.rhys.financetracker.data.sync

import android.app.Application
import com.rhys.financetracker.core.result.AppResult
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What two phones say to each other, with the two talking directly instead of over Bluetooth. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SyncConversationTest {

    private val folders = mutableListOf<File>()

    @After
    fun tearDown() = folders.forEach { it.deleteRecursively() }

    private inner class Phone(val device: String, var secret: String? = null, var paired: String? = null) :
        SyncConversation.Keys, SyncConversation.Household, SyncConversation.Pictures {
        val folder: File = Files.createTempDirectory("sync").toFile().also { folders += it }
        var clock = 1_000_000_000L
        var dataVersion = 19
        var wants = setOf<String>()
        var adoptFails = false
        val got = mutableListOf<String>()
        var gaveHousehold = 0

        override val pairedDevice get() = paired
        override fun pair(device: String, name: String, secret: String) {
            paired = device
            this.secret = secret
        }

        override fun proof(words: String) = secret?.let { "$it/$words".hashCode().toString() }

        override suspend fun snapshot(device: String): JSONObject {
            gaveHousehold++
            return JSONObject().put("from", device)
        }

        override suspend fun merge(theirs: JSONObject, device: String): HouseholdSync.Outcome {
            got += "merged ${theirs.optString("from")}"
            return HouseholdSync.Outcome(added = 1, receiptFilesNamed = wants)
        }

        override suspend fun adopt(theirs: JSONObject, device: String): AppResult<HouseholdSync.Outcome> {
            if (adoptFails) return AppResult.Failure("Could not take the other phone's household")
            got += "adopted ${theirs.optString("from")}"
            return AppResult.Success(HouseholdSync.Outcome(added = 1, receiptFilesNamed = wants))
        }

        override fun have(name: String) = File(folder, name).isFile
        override fun filesFor(name: String) = listOf(File(folder, name), File(folder, "$name.txt"))
        override fun placeFor(name: String) = File(folder, name).takeIf { '/' !in name && ".." !in name }

        /** The digits this phone last showed, and what its person says to them: null says nothing yet. */
        var digits: String? = null
        var says: Boolean? = true

        fun talk(mode: PhoneSync.Mode, link: String = "link"): SyncConversation = SyncConversation(
            mode, SyncConversation.Me(device, "Phone $device", dataVersion), this, this, this, link, { clock }, {}, { shown, _ -> digits = shown },
        )

        suspend fun answer(talk: SyncConversation) {
            if (digits == null) return
            when (says) {
                true -> talk.digitsMatch()
                false -> talk.digitsDiffer()
                null -> Unit
            }
        }
    }

    /** Carries messages both ways until neither has anything left to say. [seen] is what somebody listening in would get. */
    private suspend fun carry(
        a: SyncConversation,
        b: SyncConversation,
        phones: Pair<Phone, Phone>? = null,
        seen: MutableList<ByteArray> = mutableListOf(),
    ) {
        a.begin()
        b.begin()
        while (true) {
            val fromA = a.outbox.tryReceive().getOrNull()?.open()?.readBytes()?.also { seen += it; b.receive(it.inputStream()) }
            val fromB = b.outbox.tryReceive().getOrNull()?.open()?.readBytes()?.also { seen += it; a.receive(it.inputStream()) }
            phones?.first?.answer(a)
            phones?.second?.answer(b)
            if (fromA == null && fromB == null) return
        }
    }

    /** One message carried by hand. */
    private suspend fun pass(from: SyncConversation, to: SyncConversation): ByteArray =
        from.outbox.receive().open().readBytes().also { to.receive(it.inputStream()) }

    private fun stops(saying: String, block: suspend () -> Unit) = runBlocking {
        try {
            block()
            fail("should have stopped: $saying")
        } catch (stopped: SyncConversation.Stopped) {
            assertTrue("said: ${stopped.message}", saying in stopped.message.orEmpty())
        }
    }

    private fun pair() = Phone("a", "s", paired = "b") to Phone("b", "s", paired = "a")

    @Test
    fun `paired phones swap households and fetch the pictures they haven't got`() = runBlocking {
        val (a, b) = pair()
        File(a.folder, "shop.jpg").writeBytes(ByteArray(200_000) { it.toByte() })
        File(a.folder, "shop.jpg.txt").writeText("MILK 1.20")
        b.wants = setOf("shop.jpg")
        val (one, two) = a.talk(PhoneSync.Mode.SYNC) to b.talk(PhoneSync.Mode.SYNC)
        carry(one, two)
        assertEquals(listOf("merged b"), a.got)
        assertEquals(listOf("merged a"), b.got)
        assertTrue(File(a.folder, "shop.jpg").readBytes().contentEquals(File(b.folder, "shop.jpg").readBytes()))
        assertEquals("MILK 1.20", File(b.folder, "shop.jpg.txt").readText())
        assertTrue("each heard the other finish", one.otherFinished && two.otherFinished)
    }

    @Test
    fun `pairing gives the household one way, and both keep the pair`() = runBlocking {
        val host = Phone("a")
        val joiner = Phone("b")
        File(host.folder, "shop.jpg").writeText("picture")
        joiner.wants = setOf("shop.jpg")
        val (one, two) = host.talk(PhoneSync.Mode.PAIR_HOST) to joiner.talk(PhoneSync.Mode.PAIR_JOIN)
        carry(one, two, host to joiner)
        assertEquals("both screens show the same six digits", host.digits, joiner.digits)
        assertTrue(Regex("\\d{3} \\d{3}").matches(host.digits.orEmpty()))
        assertEquals(listOf("adopted a"), joiner.got)
        assertTrue(host.got.isEmpty())
        assertEquals("b" to "a", host.paired to joiner.paired)
        assertEquals("both worked out the same secret", host.secret, joiner.secret)
        assertEquals(64, host.secret?.length)
        assertEquals("the joiner's own household isn't sent", 0, joiner.gaveHousehold)
        assertTrue(File(joiner.folder, "shop.jpg").isFile)
        assertTrue(one.otherFinished && two.otherFinished)
    }

    @Test
    fun `a household that didn't go in leaves neither phone paired`() {
        val host = Phone("a")
        val joiner = Phone("b").apply { adoptFails = true }
        stops("Could not take") { carry(host.talk(PhoneSync.Mode.PAIR_HOST), joiner.talk(PhoneSync.Mode.PAIR_JOIN), host to joiner) }
        assertNull(host.paired)
        assertNull(joiner.paired)
    }

    @Test
    fun `a phone that can't prove it's the paired one gets nothing`() {
        val (a, _) = pair()
        val stranger = Phone("b", "guess", paired = "a")
        stops("couldn't prove") { carry(a.talk(PhoneSync.Mode.SYNC), stranger.talk(PhoneSync.Mode.SYNC)) }
        assertEquals(0, a.gaveHousehold)
    }

    @Test
    fun `this phone's own words sent back to it prove nothing`() {
        val (a, _) = pair()
        val talk = a.talk(PhoneSync.Mode.SYNC)
        stops("answering itself") {
            talk.begin()
            talk.receive(talk.outbox.receive().open())
        }
        assertEquals(0, a.gaveHousehold)
    }

    @Test
    fun `an answer passed on from another link doesn't fit this one`() {
        // Somebody in the middle, connected to each phone, passing messages on.
        val (a, b) = pair()
        stops("couldn't prove") { carry(a.talk(PhoneSync.Mode.SYNC, link = "to the middle"), b.talk(PhoneSync.Mode.SYNC, link = "from the middle")) }
        assertEquals(0, a.gaveHousehold + b.gaveHousehold)
    }

    private fun raw(type: String, header: JSONObject = JSONObject().put("length", 0)) = java.io.ByteArrayOutputStream().also {
        java.io.DataOutputStream(it).apply { writeUTF(type); writeUTF(header.toString()) }
    }.toByteArray()

    @Test
    fun `asking for pictures or giving a household before proving it is refused`() {
        val (a, b) = pair()
        val other = b.talk(PhoneSync.Mode.SYNC)
        val talk = a.talk(PhoneSync.Mode.SYNC)
        stops("hasn't shown") {
            other.begin()
            pass(other, talk)
            // "want" with no names, straight after hello.
            talk.receive(ByteArrayInputStream(raw("want")))
        }
    }

    @Test
    fun `once there's a lock, a message that isn't sealed is refused`() {
        val (a, b) = pair()
        val (one, two) = a.talk(PhoneSync.Mode.SYNC) to b.talk(PhoneSync.Mode.SYNC)
        stops("couldn't prove") {
            one.begin()
            two.begin()
            repeat(2) {
                pass(one, two)
                pass(two, one)
            }
            one.receive(ByteArrayInputStream(raw("ready")))
        }
        assertEquals(0, a.gaveHousehold)
    }

    @Test
    fun `nothing about the household can be read on the way`() = runBlocking {
        val (a, b) = pair()
        File(a.folder, "shop.jpg").writeText("MILK 1.20 ".repeat(20_000))
        b.wants = setOf("shop.jpg")
        val seen = mutableListOf<ByteArray>()
        carry(a.talk(PhoneSync.Mode.SYNC), b.talk(PhoneSync.Mode.SYNC), seen = seen)
        assertTrue(b.have("shop.jpg"))
        val open = seen.map { String(it, Charsets.ISO_8859_1) }
        // Each phone's hello and key, and then nothing that can be read.
        assertEquals(4, open.count { "promise" in it || it.drop(2).startsWith("key") })
        for (word in listOf("snapshot", "shop.jpg", "MILK", "ready")) assertTrue(word, open.none { word in it })
        assertTrue("the secret isn't sent", open.none { a.secret!! == it })
    }

    @Test
    fun `pairing waits for both people to say the digits match`() = runBlocking {
        for ((here, there) in listOf(true to null, null to true, null to null)) {
            val host = Phone("a").apply { says = here }
            val joiner = Phone("b").apply { says = there }
            carry(host.talk(PhoneSync.Mode.PAIR_HOST), joiner.talk(PhoneSync.Mode.PAIR_JOIN), host to joiner)
            assertEquals(0, host.gaveHousehold)
            assertTrue(joiner.got.isEmpty())
            assertNull(host.paired)
            assertNull(joiner.paired)
        }
    }

    @Test
    fun `saying the digits differ stops the other phone too`() {
        val host = Phone("a")
        val joiner = Phone("b").apply { says = false }
        stops("codes don't match") { carry(host.talk(PhoneSync.Mode.PAIR_HOST), joiner.talk(PhoneSync.Mode.PAIR_JOIN), host to joiner) }
        assertEquals(0, host.gaveHousehold)
        assertNull(host.paired)
    }

    @Test
    fun `somebody in the middle of pairing makes the two screens differ`() = runBlocking {
        // They play the other phone to each, with keys of their own.
        val host = Phone("a").apply { says = null }
        val joiner = Phone("b").apply { says = null }
        val fakeJoiner = Phone("b").apply { says = null }
        val fakeHost = Phone("a").apply { says = null }
        carry(host.talk(PhoneSync.Mode.PAIR_HOST), fakeJoiner.talk(PhoneSync.Mode.PAIR_JOIN))
        carry(fakeHost.talk(PhoneSync.Mode.PAIR_HOST), joiner.talk(PhoneSync.Mode.PAIR_JOIN))
        assertFalse(host.digits == joiner.digits)
    }

    @Test
    fun `a key that isn't the one promised is refused`() {
        val host = Phone("a").talk(PhoneSync.Mode.PAIR_HOST)
        val joiner = Phone("b").talk(PhoneSync.Mode.PAIR_JOIN)
        stops("private link") {
            joiner.begin()
            pass(joiner, host)
            host.receive(ByteArrayInputStream(raw("key", JSONObject().put("key", SyncLock.Handshake().key))))
        }
    }

    @Test
    fun `a message changed on the way stops it, and doesn't go in`() {
        val (a, b) = pair()
        val (one, two) = a.talk(PhoneSync.Mode.SYNC) to b.talk(PhoneSync.Mode.SYNC)
        stops("changed or damaged") {
            one.begin()
            two.begin()
            // Hello, key, ready.
            repeat(3) {
                pass(one, two)
                pass(two, one)
            }
            val household = one.outbox.receive().open().readBytes()
            household[household.size / 2] = (household[household.size / 2] + 1).toByte()
            two.receive(household.inputStream())
        }
        assertTrue(b.got.isEmpty())
    }

    @Test
    fun `different versions or clocks far apart are said, not synced`() {
        val (a, b) = pair()
        b.dataVersion = 20
        stops("different versions") { carry(a.talk(PhoneSync.Mode.SYNC), b.talk(PhoneSync.Mode.SYNC)) }
        val (c, d) = pair()
        d.clock += 12 * 60_000
        stops("12 minutes apart") { carry(c.talk(PhoneSync.Mode.SYNC), d.talk(PhoneSync.Mode.SYNC)) }
        assertEquals(0, a.gaveHousehold + b.gaveHousehold + c.gaveHousehold + d.gaveHousehold)
    }

    @Test
    fun `the same button on both phones is pointed out`() =
        stops("different button") { carry(Phone("a").talk(PhoneSync.Mode.PAIR_JOIN), Phone("b").talk(PhoneSync.Mode.PAIR_JOIN)) }

    @Test
    fun `a picture cut off part-way isn't kept`() = runBlocking {
        val (a, b) = pair()
        File(a.folder, "shop.jpg").writeBytes(ByteArray(5_000))
        b.wants = setOf("shop.jpg")
        val (one, two) = a.talk(PhoneSync.Mode.SYNC) to b.talk(PhoneSync.Mode.SYNC)
        one.begin()
        two.begin()
        var cut = false
        try {
            while (!cut) {
                one.outbox.tryReceive().getOrNull()?.let {
                    val bytes = it.open().use(InputStream::readBytes)
                    // The picture is the only message this long.
                    cut = bytes.size > 5_000
                    assertFalse("a picture is streamed", cut && it.short)
                    two.receive(ByteArrayInputStream(if (cut) bytes.copyOf(bytes.size - 1_000) else bytes))
                }
                two.outbox.tryReceive().getOrNull()?.let { one.receive(it.open()) }
            }
            fail("should have stopped")
        } catch (expected: java.io.EOFException) {
            assertTrue(cut)
        }
        assertFalse(b.have("shop.jpg"))
        assertTrue("nothing half-done left behind", b.folder.list().orEmpty().isEmpty())
    }
}
