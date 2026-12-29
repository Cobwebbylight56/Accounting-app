package com.rhys.financetracker.data.sync

import android.bluetooth.BluetoothManager
import android.content.Context
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import com.rhys.financetracker.data.local.AppDatabase
import com.rhys.financetracker.data.receipts.ReceiptRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Two phones talking, side by side, over Bluetooth and Wi-Fi — Google's
 * Nearby Connections, which comes with Play services. Nothing goes through
 * the internet.
 *
 * The way they connect is Tickit's, which is known to work on the two
 * phones. Pairing, the household phone waits to be found and the other
 * looks for it. Paired, both do both, and the one whose name sorts first
 * asks to connect; if it hasn't within a few seconds, the other does. A try
 * that fails is started afresh, until [LOOKING_MILLIS] is up. Short messages
 * go in one piece, long ones as streams.
 *
 * This only finds the other phone and carries the messages, one at a time in
 * order each way. What they say, what each has to prove first and how it's
 * sealed is SyncConversation's: nothing here is trusted to keep it private.
 */
@Singleton
class PhoneSync @Inject constructor(
    @ApplicationContext private val context: Context,
    private val pairing: SyncPairing,
    private val household: HouseholdSync,
    private val receipts: ReceiptRepository,
) {

    enum class Mode {
        /** Pairing: this phone has the household, and gives it to the other. */
        PAIR_HOST,

        /** Pairing: this phone takes the other's household, replacing its own. */
        PAIR_JOIN,

        /** Paired already: swap changes. */
        SYNC,
    }

    sealed interface State {
        data object Idle : State
        data class Looking(val mode: Mode) : State

        /** Pairing: the six digits both screens show, to be checked. */
        data class Confirm(val digits: String, val otherName: String) : State
        data class Working(val what: String) : State
        data class Done(val summary: String) : State
        data class Failed(val reason: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    private val client by lazy { Nearby.getConnectionsClient(context) }

    /** The try under way. What an earlier one's callbacks still say is ignored. */
    @Volatile
    private var session: Session? = null

    /** This phone's name as the other phone sees it. */
    private val displayName: String
        get() = listOfNotNull(Build.MANUFACTURER?.replaceFirstChar { it.uppercase() }, Build.MODEL).joinToString(" ").ifBlank { "Phone" }

    @Synchronized
    fun start(mode: Mode) {
        session?.end()
        notReady()?.let {
            session = null
            _state.value = State.Failed(it)
            return
        }
        _state.value = State.Looking(mode)
        val next = Session(mode)
        session = next
        next.look()
    }

    @Synchronized
    fun stop() {
        session?.end()
        session = null
        if (_state.value !is State.Done && _state.value !is State.Failed) _state.value = State.Idle
    }

    /** Both people said the four digits match: pairing goes ahead. */
    fun digitsMatch() {
        session?.answer(match = true)
    }

    fun digitsDiffer() {
        session?.answer(match = false)
    }

    /** What has to be switched on first, if anything is off. */
    private fun notReady(): String? {
        val bluetooth = runCatching { context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled }.getOrNull()
        if (bluetooth == false) return "Bluetooth is off. Turn it on, on both phones, then try again."
        // Up to Android 11, looking over Bluetooth finds nothing while location is off.
        if (Build.VERSION.SDK_INT <= 30) {
            val location = runCatching { context.getSystemService(LocationManager::class.java)?.isLocationEnabled }.getOrNull()
            if (location == false) return "This version of Android only finds nearby phones while Location is on. Turn it on, then try again. The app doesn't read where you are."
        }
        return null
    }

    private val keys = object : SyncConversation.Keys {
        override val pairedDevice: String? get() = pairing.paired?.device
        override fun pair(device: String, name: String, secret: String) = pairing.pair(device, name, secret)
        override fun proof(words: String) = pairing.proof(words)
    }

    private val pictures = object : SyncConversation.Pictures {
        override fun have(name: String) = placeFor(name)?.isFile == true
        override fun filesFor(name: String): List<File> = receipts.filesFor(name)

        /** Only a plain file name, into the receipts folder. */
        override fun placeFor(name: String): File? =
            name.takeIf { PLAIN_NAME.matches(it) && ".." !in it }?.let(receipts::fileFor)?.takeIf(receipts::isReceiptFile)
    }

    /** One go at finding the other phone and talking to it, however many tries at connecting that takes. */
    private inner class Session(private val mode: Mode) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** This phone as the other sees it while looking: kept short, as little fits. */
        private val myName = listOf(MARK, pairing.device.take(DEVICE_SHOWN), mode.name).joinToString("|")
        private val pairedWith = pairing.paired?.device

        private val began = SystemClock.elapsedRealtime()

        // Nearby calls back on the main thread, and tries again are started
        // there too, so these change on one thread.
        private var visible = false
        private var searching = false
        private var asking = false
        private var tries = 0

        /** When this phone last asked the other to connect. */
        @Volatile private var askedAt = 0L

        /** What Nearby last said was wrong, to tell the person if it never works. */
        @Volatile private var lastError: String? = null

        /** The other phone, from when it's being connected to. */
        @Volatile private var connection: Connection? = null
        @Volatile private var ended = false

        private val current: Boolean get() = session === this && !ended

        private fun say(state: State) {
            if (current) _state.value = state
        }

        fun end() {
            if (ended) return
            ended = true
            connection?.close()
            runCatching {
                client.stopAdvertising()
                client.stopDiscovery()
                client.stopAllEndpoints()
            }
            scope.cancel()
        }

        private fun fail(reason: String) {
            if (!current || _state.value is State.Done) return
            _state.value = State.Failed(reason)
            end()
        }

        // -------------------------------------------------------- finding

        fun look() {
            scope.launch { watch() }
            scope.launch(Dispatchers.Main) { search() }
        }

        private fun search() {
            if (!current || connection != null) return
            val strategy = Strategy.P2P_POINT_TO_POINT
            // Pairing, one waits and the other looks. Paired, both do both.
            if (mode != Mode.PAIR_JOIN && !visible) {
                visible = true
                client.startAdvertising(myName, SERVICE_ID, lifecycle, AdvertisingOptions.Builder().setStrategy(strategy).build())
                    .addOnFailureListener { if (!already(it)) searchAgain("making this phone visible", it) }
            }
            if (mode != Mode.PAIR_HOST && !searching) {
                searching = true
                client.startDiscovery(SERVICE_ID, discovery, DiscoveryOptions.Builder().setStrategy(strategy).build())
                    .addOnFailureListener { if (!already(it)) searchAgain("looking for the other phone", it) }
            }
        }

        private fun already(error: Exception): Boolean =
            (error as? ApiException)?.statusCode.let { it == ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING || it == ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING }

        /** Stops looking and starts afresh a little later: the first try often fails while both phones are still starting. */
        private fun searchAgain(doing: String, error: Exception?) {
            if (!current || connection != null) return
            val code = (error as? ApiException)?.statusCode?.let(ConnectionsStatusCodes::getStatusCodeString)
            lastError = if (error == null) doing else "$doing: ${code ?: error.message ?: error.javaClass.simpleName}"
            if (code != null && code.startsWith("MISSING_")) {
                // Trying again can't mend this.
                fail("Android won't let the app find nearby phones. In Android's settings, allow Nearby devices for Finance Tracker, and Location if it's listed, then try again. ($code)")
                return
            }
            stopSearching()
            asking = false
            val wait = RETRY_MILLIS[minOf(tries++, RETRY_MILLIS.lastIndex)] + (0..1_000).random()
            scope.launch(Dispatchers.Main) {
                delay(wait)
                search()
            }
        }

        private fun stopSearching() {
            client.stopAdvertising()
            client.stopDiscovery()
            visible = false
            searching = false
        }

        private val discovery = object : EndpointDiscoveryCallback() {
            override fun onEndpointFound(id: String, info: DiscoveredEndpointInfo) {
                if (!current || connection != null || asking) return
                if (olderApp(info.endpointName)) return fail(SyncConversation.DIFFERENT_VERSIONS)
                val device = fitting(info.endpointName) ?: return
                if (mode == Mode.PAIR_JOIN || pairing.device.take(DEVICE_SHOWN) < device) {
                    ask(id)
                } else {
                    // The other phone should ask. If it hasn't found this one, this one does.
                    scope.launch(Dispatchers.Main) {
                        delay(ASK_ANYWAY_MILLIS)
                        if (current && connection == null && !asking) ask(id)
                    }
                }
            }

            override fun onEndpointLost(id: String) = Unit
        }

        private fun ask(id: String) {
            asking = true
            askedAt = SystemClock.elapsedRealtime()
            client.requestConnection(myName, id, lifecycle).addOnFailureListener {
                if ((it as? ApiException)?.statusCode == ConnectionsStatusCodes.STATUS_ALREADY_CONNECTED_TO_ENDPOINT) return@addOnFailureListener
                if (connection == null) searchAgain("connecting", it)
            }
        }

        /** The other phone's shown name, when it's one to talk to. Only a first look: SyncConversation checks who it really is. */
        private fun fitting(name: String): String? {
            val parts = name.split("|")
            if (parts.size < 3 || parts[0] != MARK) return null
            val (device, theirMode) = parts[1] to parts[2]
            val fits = when (mode) {
                Mode.SYNC -> theirMode == Mode.SYNC.name && pairedWith?.take(DEVICE_SHOWN) == device
                Mode.PAIR_HOST -> theirMode == Mode.PAIR_JOIN.name
                Mode.PAIR_JOIN -> theirMode == Mode.PAIR_HOST.name
            }
            return device.takeIf { fits && it != pairing.device.take(DEVICE_SHOWN) }
        }

        /** 2.18 and before gave their names another way, and can't talk to this. */
        private fun olderApp(name: String): Boolean = name.split("|").let { it.size == 3 && it[0] != MARK && it[1] in OLD_MODES }

        private val lifecycle = object : ConnectionLifecycleCallback() {
            override fun onConnectionInitiated(id: String, info: ConnectionInfo) {
                val now = connection
                // One phone at a time, and only the one looked for.
                if (!current || fitting(info.endpointName) == null || now != null && now.id != id) {
                    client.rejectConnection(id)
                    return
                }
                now?.close()
                connection = Connection(id, info.rawAuthenticationToken.joinToString("") { "%02x".format(it) })
                // Accepting says nothing yet: SyncConversation finds out who it is.
                client.acceptConnection(id, payloads).addOnFailureListener { dropped(id, "accepting", it) }
            }

            override fun onConnectionResult(id: String, result: ConnectionResolution) {
                val status = result.status
                val now = connection
                if (now == null && !status.isSuccess) searchAgain("connecting", ApiException(status))
                if (!current || now == null || id != now.id) return
                if (status.statusCode != ConnectionsStatusCodes.STATUS_OK && status.statusCode != ConnectionsStatusCodes.STATUS_ALREADY_CONNECTED_TO_ENDPOINT) {
                    dropped(id, "connecting", ApiException(status))
                    return
                }
                stopSearching()
                asking = false
                say(State.Working("Connected. Checking it's the right phone…"))
                now.start()
            }

            override fun onDisconnected(id: String) = dropped(id, "connected, then lost it", null)
        }

        /** The connection went. Before the other phone has said anything, look again; after, say so. */
        private fun dropped(id: String, doing: String, error: Exception?) {
            val now = connection ?: return
            if (!current || now.id != id) return
            now.stopping?.let { return fail(it) }
            if (now.heard) {
                fail("The other phone went away before it finished. Try again: anything already in isn't added twice.")
                return
            }
            now.close()
            connection = null
            say(State.Looking(mode))
            searchAgain(doing, error)
        }

        /** Gives up on a phone that isn't there, or has stopped answering. */
        private suspend fun watch() {
            while (current) {
                delay(1_000)
                val now = connection
                val time = SystemClock.elapsedRealtime()
                when {
                    now?.heard != true && time - began > LOOKING_MILLIS -> fail(notFound())
                    // Asked, and no answer either way: start afresh.
                    now == null -> withContext(Dispatchers.Main) {
                        if (asking && connection == null && time - askedAt > FIRST_WORD_MILLIS) searchAgain("asked to connect, but no answer", null)
                    }
                    now.askingDigits || now.busy -> now.lastHeard = time
                    // Connected, but not a word: that link is no good.
                    !now.heard && time - now.lastHeard > FIRST_WORD_MILLIS -> withContext(Dispatchers.Main) {
                        runCatching { client.disconnectFromEndpoint(now.id) }
                        dropped(now.id, "connected, but heard nothing", null)
                    }
                    time - now.lastHeard > SILENT_MILLIS -> fail("The other phone stopped answering. Try again with the two close together.")
                }
            }
        }

        private fun notFound(): String {
            val what = when (mode) {
                Mode.SYNC -> "Open Two phones on it and tap Sync now while this one is looking."
                Mode.PAIR_HOST -> "On it, open Two phones and tap Take the other phone's while this one is waiting."
                Mode.PAIR_JOIN -> "On it, open Two phones and tap This phone has our money while this one is looking."
            }
            return "Couldn't reach the other phone. $what Keep the two close, with Bluetooth and Wi-Fi on for both." +
                lastError?.let { " (Last problem, $it)" }.orEmpty()
        }

        fun answer(match: Boolean) {
            connection?.answer(match)
        }

        // -------------------------------------------------------- talking

        private val payloads = object : PayloadCallback() {
            override fun onPayloadReceived(id: String, payload: Payload) {
                val now = connection
                if (!current || now == null || id != now.id) return
                val stream = payload.asBytes()?.let(::ByteArrayInputStream) ?: payload.asStream()?.asInputStream() ?: return
                now.came(stream)
            }

            override fun onPayloadTransferUpdate(id: String, update: PayloadTransferUpdate) {
                val now = connection
                if (!current || now == null || id != now.id) return
                now.lastHeard = SystemClock.elapsedRealtime()
                when (update.status) {
                    PayloadTransferUpdate.Status.SUCCESS -> now.gone(update.payloadId, true)
                    PayloadTransferUpdate.Status.FAILURE, PayloadTransferUpdate.Status.CANCELED -> now.gone(update.payloadId, false)
                }
            }
        }

        /** One link to the other phone, and the conversation over it. */
        private inner class Connection(val id: String, token: String) {
            private val scope = CoroutineScope(SupervisorJob(this@Session.scope.coroutineContext[Job]) + Dispatchers.IO)

            /** What came, and what the person here answered, taken in turn. */
            private val inbox = Channel<suspend () -> Unit>(Channel.UNLIMITED)

            /** Messages on their way, by Nearby's number for them, to know when each has gone. */
            private val going = ConcurrentHashMap<Long, CompletableDeferred<Boolean>>()

            @Volatile var started = false
                private set

            /** The other phone has said something. */
            @Volatile var heard = false
                private set
            @Volatile var askingDigits = false
                private set

            /** Why it's stopping, while the other phone is given a moment to hear it. */
            @Volatile var stopping: String? = null
                private set

            /** Busy here, so a silence isn't the other phone's doing. */
            @Volatile var busy = false
                private set

            /** When something last came or went. */
            @Volatile var lastHeard = SystemClock.elapsedRealtime()

            private val conversation = SyncConversation(
                mode = mode,
                me = SyncConversation.Me(pairing.device, displayName, AppDatabase.DATABASE_VERSION),
                keys = keys,
                household = household,
                pictures = pictures,
                link = token,
                now = System::currentTimeMillis,
                working = { say(State.Working(it)) },
                confirm = { digits, otherName ->
                    askingDigits = true
                    say(State.Confirm(digits, otherName))
                },
            )

            fun start() {
                if (started) return
                started = true
                lastHeard = SystemClock.elapsedRealtime()
                scope.launch { listen() }
                scope.launch { deliver() }
            }

            fun close() {
                going.values.forEach { it.complete(false) }
                scope.cancel()
            }

            fun came(stream: InputStream) {
                heard = true
                lastHeard = SystemClock.elapsedRealtime()
                inbox.trySend { stream.use { conversation.receive(it) } }
            }

            fun gone(message: Long, arrived: Boolean) {
                going.remove(message)?.complete(arrived)
            }

            fun answer(match: Boolean) {
                if (!askingDigits) return
                askingDigits = false
                lastHeard = SystemClock.elapsedRealtime()
                if (match) {
                    say(State.Working("Checking…"))
                    inbox.trySend { conversation.digitsMatch() }
                } else {
                    inbox.trySend {
                        conversation.digitsDiffer()
                        throw SyncConversation.Stopped("The codes didn't match, so nothing was sent. Try again with the other phone close by.")
                    }
                }
            }

            private suspend fun listen() = guarded {
                conversation.begin()
                for (next in inbox) {
                    busy = true
                    try {
                        next()
                    } finally {
                        busy = false
                        lastHeard = SystemClock.elapsedRealtime()
                    }
                }
            }

            /** Sends what the conversation has to say, each message gone before the next. */
            private suspend fun deliver() = guarded {
                for (message in conversation.outbox) {
                    val stream = try {
                        message.open()
                    } catch (gone: FileNotFoundException) {
                        // A receipt deleted since the other phone asked for it.
                        continue
                    }
                    val payload = if (message.short) Payload.fromBytes(stream.use { it.readBytes() }) else Payload.fromStream(stream)
                    val arrived = CompletableDeferred<Boolean>().also { going[payload.id] = it }
                    client.sendPayload(id, payload).addOnFailureListener { arrived.complete(false) }
                    if (!arrived.await()) {
                        scope.ensureActive()
                        withContext(Dispatchers.Main) {
                            if (heard) {
                                fail("The connection dropped part-way. Try again: anything already in isn't added twice.")
                            } else {
                                runCatching { client.disconnectFromEndpoint(id) }
                                dropped(id, "sending the first message", null)
                            }
                        }
                        return@guarded
                    }
                    if (message.last) {
                        finish()
                        return@guarded
                    }
                }
            }

            private suspend fun guarded(work: suspend () -> Unit) {
                try {
                    work()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (stopped: SyncConversation.Stopped) {
                    // Let the other phone hear it, or find out from its own checks, before the link goes.
                    stopping = stopped.message.orEmpty()
                    say(State.Working("Stopping…"))
                    delay(PARTING_MILLIS)
                    fail(stopped.message.orEmpty())
                } catch (error: Exception) {
                    fail("Something went wrong, so it stopped: ${error.message ?: error.javaClass.simpleName}")
                }
            }

            private suspend fun finish() {
                pairing.synced(System.currentTimeMillis())
                if (mode == Mode.PAIR_JOIN) household.adoptionFinished()
                val outcome = conversation.outcome
                say(
                    State.Done(
                        when {
                            mode == Mode.PAIR_HOST -> "Paired. The other phone now has this household."
                            mode == Mode.PAIR_JOIN -> "Paired. This phone now has the household."
                            outcome == null || outcome.added + outcome.updated + outcome.deleted == 0 -> "Synced. Nothing had changed on the other phone."
                            else -> "Synced: ${outcome.added} added, ${outcome.updated} changed and ${outcome.deleted} deleted here."
                        },
                    ),
                )
                // The other phone may still be putting things in: the link stays until it says it's done.
                withTimeoutOrNull(SILENT_MILLIS) { while (!conversation.otherFinished) delay(250) }
                delay(PARTING_MILLIS)
                end()
            }
        }
    }

    private companion object {
        const val SERVICE_ID = "com.rhys.financetracker.sync"

        /** Starts the name of a phone running this version's way of talking. */
        const val MARK = "FT3"

        /** How much of a phone's made-up name is shown to those around. */
        const val DEVICE_SHOWN = 8
        const val LOOKING_MILLIS = 2 * 60_000L
        const val FIRST_WORD_MILLIS = 20_000L
        const val SILENT_MILLIS = 3 * 60_000L
        const val PARTING_MILLIS = 3_000L
        const val ASK_ANYWAY_MILLIS = 6_000L
        val RETRY_MILLIS = longArrayOf(2_000, 4_000, 8_000, 15_000)
        val OLD_MODES = Mode.entries.map { it.name }
        val PLAIN_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._ -]{0,200}")
    }
}
