package com.rhys.financetracker.data.sync

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Which phone this is, and which phone it syncs with.
 *
 * Pairing happens once, with both people checking the same four digits on
 * both screens; the household phone then hands the other a secret. Later
 * syncs prove each phone holds it before anything is sent, so a phone
 * nearby that merely calls itself the other one gets nothing. Kept in
 * encrypted storage, as the PIN is.
 */
@Singleton
class SyncPairing @Inject constructor(@ApplicationContext private val context: Context) {

    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context,
            FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    /** This phone's name for syncing, made once. */
    val device: String
        get() = prefs.getString(KEY_DEVICE, null) ?: SyncIds.newUid().also { prefs.edit().putString(KEY_DEVICE, it).apply() }

    /** The other phone, once paired. */
    data class Paired(val device: String, val name: String, val lastSyncAt: Long?)

    val paired: Paired?
        get() {
            val other = prefs.getString(KEY_OTHER, null) ?: return null
            if (prefs.getString(KEY_SECRET, null) == null) return null
            return Paired(other, prefs.getString(KEY_OTHER_NAME, null) ?: "The other phone", prefs.getLong(KEY_LAST, 0L).takeIf { it > 0 })
        }

    /** A new secret, made by the household phone when pairing. */
    fun newSecret(): String {
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun pair(otherDevice: String, otherName: String, secret: String) {
        prefs.edit()
            .putString(KEY_OTHER, otherDevice)
            .putString(KEY_OTHER_NAME, otherName)
            .putString(KEY_SECRET, secret)
            .remove(KEY_LAST)
            .apply()
    }

    fun forget() {
        prefs.edit().remove(KEY_OTHER).remove(KEY_OTHER_NAME).remove(KEY_SECRET).remove(KEY_LAST).apply()
    }

    fun synced(at: Long) {
        prefs.edit().putLong(KEY_LAST, at).apply()
    }

    /** Proof of holding the secret, for the [challenge] the other phone sent. */
    fun proof(challenge: String): String? {
        val secret = prefs.getString(KEY_SECRET, null) ?: return null
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret.toByteArray(), "HmacSHA256")) }
        return mac.doFinal(challenge.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** A one-off challenge for the other phone to answer. */
    fun challenge(): String = SyncIds.newUid()

    /** Whether [answer] proves the other phone holds the secret. */
    fun proves(challenge: String, answer: String): Boolean {
        val expected = proof(challenge) ?: return false
        return java.security.MessageDigest.isEqual(expected.toByteArray(), answer.toByteArray())
    }

    private companion object {
        const val FILE_NAME = "sync_prefs"
        const val KEY_DEVICE = "device"
        const val KEY_OTHER = "other_device"
        const val KEY_OTHER_NAME = "other_name"
        const val KEY_SECRET = "secret"
        const val KEY_LAST = "last_sync_at"
    }
}
