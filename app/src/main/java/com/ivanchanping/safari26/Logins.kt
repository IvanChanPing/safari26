package com.ivanchanping.safari26

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.Autocomplete
import org.mozilla.geckoview.GeckoResult
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Logins.kt — saved passwords for GeckoView's login autofill (Autocomplete.StorageDelegate on the runtime).
 * Gecko asks onLoginFetch(domain) when a login form appears (it then autofills / shows the login picker in
 * BasicGeckoViewPrompt.onLoginSelect) and calls onLoginSave after the user taps "Save Password".
 * Storage: one JSON list encrypted with AES-256-GCM; the key lives in the Android Keystore (never leaves the phone).
 * Private tabs: Gecko does not save logins from private browsing.
 */
class Logins(ctx: Context) : Autocomplete.StorageDelegate {
    private val prefs = ctx.getSharedPreferences("safari26_logins", Context.MODE_PRIVATE)
    private val alias = "safari26-logins"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return g.generateKey()
    }

    private fun readAll(): MutableList<Autocomplete.LoginEntry> {
        val blob = prefs.getString("blob", null) ?: return mutableListOf()
        return try {
            val raw = Base64.decode(blob, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
            val arr = JSONArray(String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8))
            MutableList(arr.length()) { i -> arr.getJSONObject(i).let { o ->
                Autocomplete.LoginEntry.Builder().guid(o.optString("guid")).origin(o.optString("origin"))
                    .formActionOrigin(o.optString("form").ifBlank { null }).httpRealm(o.optString("realm").ifBlank { null })
                    .username(o.optString("user")).password(o.optString("pass")).build()
            } }
        } catch (e: Exception) { Diag.log("logins read failed: $e"); mutableListOf() }
    }

    private fun writeAll(list: List<Autocomplete.LoginEntry>) {
        val arr = JSONArray()
        list.forEach { l -> arr.put(JSONObject().put("guid", l.guid).put("origin", l.origin).put("form", l.formActionOrigin ?: "")
            .put("realm", l.httpRealm ?: "").put("user", l.username).put("pass", l.password)) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.iv + c.doFinal(arr.toString().toByteArray(Charsets.UTF_8))
        prefs.edit().putString("blob", Base64.encodeToString(out, Base64.NO_WRAP)).apply()
    }

    private fun host(origin: String?) = try { Uri.parse(origin ?: "").host ?: origin ?: "" } catch (_: Exception) { origin ?: "" }

    override fun onLoginFetch(domain: String): GeckoResult<Array<Autocomplete.LoginEntry>> =
        GeckoResult.fromValue(readAll().filter { val h = host(it.origin); h == domain || h.endsWith(".$domain") || domain.endsWith(".$h") }.toTypedArray())

    override fun onLoginFetch(): GeckoResult<Array<Autocomplete.LoginEntry>> = GeckoResult.fromValue(readAll().toTypedArray())

    override fun onLoginSave(login: Autocomplete.LoginEntry) {
        val list = readAll()
        val i = list.indexOfFirst { (login.guid != null && it.guid == login.guid) || (it.origin == login.origin && it.username == login.username) }
        val entry = Autocomplete.LoginEntry.Builder().guid(login.guid ?: list.getOrNull(i)?.guid ?: UUID.randomUUID().toString())
            .origin(login.origin).formActionOrigin(login.formActionOrigin).httpRealm(login.httpRealm)
            .username(login.username).password(login.password).build()
        if (i >= 0) list[i] = entry else list.add(entry)
        writeAll(list)
    }
}
