package com.rhys.financetracker.data.sync

import android.content.Context
import android.os.Build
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
import com.rhys.financetracker.core.result.AppResult
import com.rhys.financetracker.data.receipts.ReceiptRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * Two phones talking, side by side, over Bluetooth and Wi-Fi — Google's
 * Nearby Connections, which comes with Play services. Nothing goes through
 * the internet, and Nearby encrypts the link.
 *
 * Both phones look for each other at once ([start]); the one whose name
 * sorts first asks to connect. Pairing the first time, both people check the
 * same four digits; after that a phone has to prove it holds the secret
 * agreed then before anything is sent. Each message is one stream: a type,
 * a JSON header, and a body — a household (gzipped) or a receipt picture.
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
        data object Looking : State

        /** Pairing: the four digits both screens show, to be checked. */
        data class Confirm(val digits: String, val otherName: String) : State
        data class Working(val what: String) : State
        data class Done(val summary: String) : State
        data class Failed(val reason: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client by lazy { Nearby.getConnectionsClient(context) }
    private val inbox = Mutex()

    private var mode = Mode.SYNC
    private var endpoint: String? = null
    private var pendingDigitsFor: String? = null
    private var myChallenge: String? = null
    private var verified = false
    private var secretForPairing: String? = null
    private var theirSnapshot: JSONObject? = null
    private var sentAll = false
    private var gotAll = false
    private var outcome: HouseholdSync.Outcome? = null

    /** This phone's name as the other phone sees it. */
    private val displayName: String get() = listOfNotNull(Build.MANUFACTURER?.replaceFirstChar { it.uppercase() }, Build.MODEL).joinToString(" ").ifBlank { "Phone" }

    fun start(mode: Mode) {
        stop()
        this.mode = mode
        verified = false
        theirSnapshot = null
        sentAll = false
        gotAll = false
        outcome = null
        secretForPairing = if (mode == Mode.PAIR_HOST) pairing.newSecret() else null
        _state.value = State.Looking
        val name = listOf(pairing.device, mode.name, displayName.replace("|", " ")).joinToString("|")
        val strategy = Strategy.P2P_POINT_TO_POINT
        client.startAdvertising(name, SERVICE_ID, lifecycle, AdvertisingOptions.Builder().setStrategy(strategy).build())
            .addOnFailureListener { fail("Couldn't make this phone visible: ${it.message}") }
        client.startDiscovery(SERVICE_ID, discovery, DiscoveryOptions.Builder().setStrategy(strategy).build())
            .addOnFailureListener { fail("Couldn't look for the other phone: ${it.message}") }
    }

    fun stop() {
        runCatching {
            client.stopAdvertising()
            client.stopDiscovery()
            client.stopAllEndpoints()
        }
        endpoint = null
        pendingDigitsFor = null
        if (_state.value !is State.Done && _state.value !is State.Failed) _state.value = State.Idle
    }

    /** Both people said the four digits match: pairing goes ahead. */
    fun digitsMatch() {
        val id = pendingDigitsFor ?: return
        pendingDigitsFor = null
        _state.value = State.Working("Connecting…")
        client.acceptConnection(id, payloads).addOnFailureListener { fail("The other phone went away") }
    }

    fun digitsDiffer() {
        pendingDigitsFor?.let { client.rejectConnection(it) }
        fail("The codes didn't match, so nothing was sent. Try again with the other phone close by.")
    }

    // ------------------------------------------------------------ finding

    private val discovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(id: String, info: DiscoveredEndpointInfo) {
            val (device, theirMode) = info.endpointName.split("|").let { it.getOrNull(0) to it.getOrNull(1) }
            if (device == null || !fits(device, theirMode)) return
            // One asks, the other answers: the lower name asks.
            if (pairing.device < device) {
                client.requestConnection(listOf(pairing.device, mode.name, displayName).joinToString("|"), id, lifecycle)
                    .addOnFailureListener { error ->
                        val code = (error as? com.google.android.gms.common.api.ApiException)?.statusCode
                        if (code != ConnectionsStatusCodes.STATUS_ALREADY_CONNECTED_TO_ENDPOINT) fail("Couldn't connect: ${error.message}")
                    }
            }
        }

        override fun onEndpointLost(id: String) = Unit
    }

    /** Whether the phone found is the one to talk to. */
    private fun fits(device: String, theirMode: String?): Boolean = when (mode) {
        Mode.SYNC -> theirMode == Mode.SYNC.name && pairing.paired?.device == device
        Mode.PAIR_HOST -> theirMode == Mode.PAIR_JOIN.name
        Mode.PAIR_JOIN -> theirMode == Mode.PAIR_HOST.name
    }

    private val lifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(id: String, info: ConnectionInfo) {
            val parts = info.endpointName.split("|")
            if (!fits(parts.getOrNull(0).orEmpty(), parts.getOrNull(1))) {
                client.rejectConnection(id)
                return
            }
            if (mode == Mode.SYNC) {
                // The secret proves it: see HELLO.
                client.acceptConnection(id, payloads)
            } else {
                pendingDigitsFor = id
                _state.value = State.Confirm(info.authenticationDigits, parts.getOrNull(2) ?: "the other phone")
            }
        }

        override fun onConnectionResult(id: String, result: ConnectionResolution) {
            if (result.status.statusCode != ConnectionsStatusCodes.STATUS_OK) {
                if (_state.value !is State.Failed) fail("The other phone didn't connect.")
                return
            }
            endpoint = id
            client.stopAdvertising()
            client.stopDiscovery()
            _state.value = State.Working("Connected")
            scope.launch { begin() }
        }

        override fun onDisconnected(id: String) {
            if (_state.value !is State.Done && _state.value !is State.Failed) fail("The other phone went away before it finished.")
        }
    }

    // ------------------------------------------------------------ talking

    private suspend fun begin() = when (mode) {
        Mode.SYNC -> {
            myChallenge = pairing.challenge()
            send(HELLO, JSONObject().put("device", pairing.device).put("challenge", myChallenge))
        }
        Mode.PAIR_JOIN -> send(JOIN, JSONObject().put("device", pairing.device).put("name", displayName))
        Mode.PAIR_HOST -> Unit // waits for JOIN
    }

    private val payloads = object : PayloadCallback() {
        override fun onPayloadReceived(id: String, payload: Payload) {
            val stream = payload.asStream()?.asInputStream() ?: payload.asBytes()?.let(::ByteArrayInputStream) ?: return
            scope.launch {
                // One message at a time, in the order they came.
                inbox.withLock {
                    runCatching { receive(stream) }.onFailure { fail("Something went wrong: ${it.message}") }
                }
            }
        }

        override fun onPayloadTransferUpdate(id: String, update: PayloadTransferUpdate) {
            if (update.status == PayloadTransferUpdate.Status.FAILURE) fail("The connection dropped part-way.")
        }
    }

    private suspend fun receive(stream: InputStream) {
        val input = DataInputStream(stream)
        val type = input.readUTF()
        val header = JSONObject(input.readUTF())
        when (type) {
            HELLO -> {
                if (header.optString("device") != pairing.paired?.device) return fail("That isn't the paired phone.")
                val answer = pairing.proof(header.optString("challenge")) ?: return fail("This phone isn't paired.")
                send(PROOF, JSONObject().put("answer", answer))
            }
            PROOF -> {
                val challenge = myChallenge ?: return
                if (!pairing.proves(challenge, header.optString("answer"))) return fail("The other phone couldn't prove it's the paired one, so nothing was sent.")
                verified = true
                _state.value = State.Working("Sending this phone's changes…")
                sendSnapshot()
                theirSnapshot?.let { mergeTheirs(it) }
            }
            JOIN -> {
                if (mode != Mode.PAIR_HOST) return
                val secret = secretForPairing ?: return
                pairing.pair(header.optString("device"), header.optString("name"), secret)
                verified = true
                send(PAIR, JSONObject().put("device", pairing.device).put("name", displayName).put("secret", secret))
                _state.value = State.Working("Sending the household…")
                sendSnapshot()
            }
            PAIR -> {
                if (mode != Mode.PAIR_JOIN) return
                pairing.pair(header.optString("device"), header.optString("name"), header.optString("secret"))
                verified = true
                // The household may have come in first.
                theirSnapshot?.let { mergeTheirs(it) }
            }
            SNAPSHOT -> {
                val theirs = JSONObject(GZIPInputStream(input).bufferedReader().readText())
                if (!verified) {
                    theirSnapshot = theirs
                    return
                }
                mergeTheirs(theirs)
            }
            WANT -> {
                val names = header.optJSONArray("names") ?: JSONArray()
                _state.value = State.Working("Sending receipt pictures…")
                for (i in 0 until names.length()) {
                    val name = names.optString(i)
                    for (file in receipts.filesFor(name)) {
                        if (file.isFile && receipts.isReceiptFile(file)) {
                            send(FILE, JSONObject().put("name", file.name), file.readBytes())
                        }
                    }
                }
                send(SENT_ALL, JSONObject())
                sentAll = true
                // Giving the household away, there's nothing to fetch back.
                if (mode == Mode.PAIR_HOST) gotAll = true
                finishIfDone()
            }
            FILE -> {
                val name = header.optString("name")
                // Only a plain file name, into the receipts folder.
                if (name.isBlank() || name.contains('/') || name.contains("..")) return
                val file = receipts.fileFor(name)
                if (!receipts.isReceiptFile(file)) return
                file.outputStream().use { input.copyTo(it) }
            }
            SENT_ALL -> {
                gotAll = true
                finishIfDone()
            }
        }
    }

    private suspend fun sendSnapshot() {
        val json = household.snapshot(pairing.device).toString()
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(json.toByteArray()) } }.toByteArray()
        send(SNAPSHOT, JSONObject(), packed)
    }

    private suspend fun mergeTheirs(theirs: JSONObject) {
        theirSnapshot = null
        _state.value = State.Working("Putting in the other phone's changes…")
        outcome = when (mode) {
            Mode.PAIR_JOIN -> when (val adopted = household.adopt(theirs, pairing.device)) {
                is AppResult.Success -> adopted.data
                is AppResult.Failure -> return fail(adopted.message)
            }
            else -> household.merge(theirs, pairing.device)
        }
        // Pictures their receipts name that aren't on this phone yet.
        val missing = outcome?.receiptFilesNamed.orEmpty().filterNot { receipts.fileFor(it).isFile }
        send(WANT, JSONObject().put("names", JSONArray(missing)))
        // The host gives, the joiner takes: nothing to send back.
        if (mode == Mode.PAIR_JOIN) sentAll = true
        _state.value = State.Working(if (missing.isEmpty()) "Finishing…" else "Fetching ${missing.size} receipt pictures…")
        finishIfDone()
    }

    private fun finishIfDone() {
        if (!sentAll || !gotAll) return
        pairing.synced(System.currentTimeMillis())
        val done = outcome
        _state.value = State.Done(
            when {
                mode == Mode.PAIR_HOST -> "Paired. The other phone now has this household."
                mode == Mode.PAIR_JOIN -> "Paired. This phone now has the household."
                done == null -> "Synced."
                done.added + done.updated + done.deleted == 0 -> "Synced. Nothing had changed."
                else -> "Synced: ${done.added} added, ${done.updated} changed and ${done.deleted} deleted here."
            },
        )
        scope.launch { kotlinx.coroutines.delay(1_000); runCatching { client.stopAllEndpoints() } }
    }

    private fun send(type: String, header: JSONObject, body: ByteArray = ByteArray(0)) {
        val id = endpoint ?: return
        val bytes = ByteArrayOutputStream().also { out ->
            DataOutputStream(out).apply {
                writeUTF(type)
                writeUTF(header.toString())
                write(body)
                flush()
            }
        }.toByteArray()
        client.sendPayload(id, Payload.fromStream(ByteArrayInputStream(bytes)))
            .addOnFailureListener { fail("Couldn't send to the other phone: ${it.message}") }
    }

    private fun fail(reason: String) {
        _state.value = State.Failed(reason)
        runCatching {
            client.stopAdvertising()
            client.stopDiscovery()
            client.stopAllEndpoints()
        }
    }

    private companion object {
        const val SERVICE_ID = "com.rhys.financetracker.sync"
        const val HELLO = "hello"
        const val PROOF = "proof"
        const val JOIN = "join"
        const val PAIR = "pair"
        const val SNAPSHOT = "snapshot"
        const val WANT = "want"
        const val FILE = "file"
        const val SENT_ALL = "sent-all"
    }
}
