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
        override fun newSecret() = "new-secret"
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

        fun talk(mode: PhoneSync.Mode, link: String = "link") = SyncConversation(
            mode, SyncConversation.Me(device, "Phone $device", dataVersion), this, this, this, link, { clock }, {},
        )
    }

    /** Carries messages both ways until neither has anything left to say. */
    private suspend fun carry(a: SyncConversation, b: SyncConversation) {
        a.begin()
        b.begin()
        while (true) {
            val fromA = a.outbox.tryReceive().getOrNull()?.also { b.receive(it.open()) }
            val fromB = b.outbox.tryReceive().getOrNull()?.also { a.receive(it.open()) }
            if (fromA == null && fromB == null) return
        }
    }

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
        carry(one, two)
        assertEquals(listOf("adopted a"), joiner.got)
        assertTrue(host.got.isEmpty())
        assertEquals("b" to "new-secret", host.paired to host.secret)
        assertEquals("a" to "new-secret", joiner.paired to joiner.secret)
        assertEquals("the joiner's own household isn't sent", 0, joiner.gaveHousehold)
        assertTrue(File(joiner.folder, "shop.jpg").isFile)
        assertTrue(one.otherFinished && two.otherFinished)
    }

    @Test
    fun `a household that didn't go in leaves neither phone paired`() {
        val host = Phone("a")
        val joiner = Phone("b").apply { adoptFails = true }
        stops("Could not take") { carry(host.talk(PhoneSync.Mode.PAIR_HOST), joiner.talk(PhoneSync.Mode.PAIR_JOIN)) }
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

    @Test
    fun `asking for pictures or giving a household before proving it is refused`() {
        val (a, b) = pair()
        val other = b.talk(PhoneSync.Mode.SYNC)
        val talk = a.talk(PhoneSync.Mode.SYNC)
        stops("hasn't shown") {
            other.begin()
            talk.receive(other.outbox.receive().open())
            // "want" with no names, straight after hello.
            val bytes = java.io.ByteArrayOutputStream().also {
                java.io.DataOutputStream(it).apply { writeUTF("want"); writeUTF(JSONObject().put("length", 0).toString()) }
            }.toByteArray()
            talk.receive(ByteArrayInputStream(bytes))
        }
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
