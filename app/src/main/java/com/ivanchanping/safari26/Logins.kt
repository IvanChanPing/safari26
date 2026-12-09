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
    private val app = ctx.getSharedPreferences("safari26", Context.MODE_PRIVATE)   // Settings > AutoFill switches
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

    // ---------------------------------------------------------------- addresses + credit cards
    // savedAutofill — Firefox GeckoAutocompleteStorageDelegate / GeckoCreditCardsAddressesStorageDelegate: Gecko asks
    // onAddressFetch / onCreditCardFetch when a form appears and gets NOTHING while the matching switch is off
    // (Settings > AutoFill: "Use Contact Info" = addresses, default off as iOS 0981; "Credit Cards", default on).
    // Stored like logins: one AES-256-GCM JSON list per kind ("addr", "cards"), key in the Android Keystore.
    private fun load(k: String): JSONArray {
        val blob = prefs.getString(k, null) ?: return JSONArray()
        return try {
            val raw = Base64.decode(blob, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
            JSONArray(String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8))
        } catch (e: Exception) { Diag.log("autofill read $k failed: $e"); JSONArray() }
    }
    private fun store(k: String, arr: JSONArray) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        prefs.edit().putString(k, Base64.encodeToString(c.iv + c.doFinal(arr.toString().toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)).apply()
    }
    private fun objs(k: String) = load(k).let { a -> List(a.length()) { a.getJSONObject(it) } }
    private fun upsert(k: String, o: JSONObject) {
        val list = objs(k).toMutableList(); val i = list.indexOfFirst { it.optString("guid") == o.optString("guid") }
        if (i >= 0) list[i] = o else list.add(o)
        store(k, JSONArray().apply { list.forEach { put(it) } })
    }
    fun delete(k: String, guid: String) = store(k, JSONArray().apply { objs(k).filter { it.optString("guid") != guid }.forEach { put(it) } })

    private val addrFields = listOf("name", "givenName", "additionalName", "familyName", "organization", "streetAddress",
        "addressLevel1", "addressLevel2", "addressLevel3", "postalCode", "country", "tel", "email")
    private fun addrOf(o: JSONObject) = Autocomplete.Address.Builder().guid(o.optString("guid")).name(o.optString("name"))
        .givenName(o.optString("givenName")).additionalName(o.optString("additionalName")).familyName(o.optString("familyName"))
        .organization(o.optString("organization")).streetAddress(o.optString("streetAddress")).addressLevel1(o.optString("addressLevel1"))
        .addressLevel2(o.optString("addressLevel2")).addressLevel3(o.optString("addressLevel3")).postalCode(o.optString("postalCode"))
        .country(o.optString("country")).tel(o.optString("tel")).email(o.optString("email")).build()
    private fun cardOf(o: JSONObject) = Autocomplete.CreditCard.Builder().guid(o.optString("guid")).name(o.optString("name"))
        .number(o.optString("number")).expirationMonth(o.optString("month")).expirationYear(o.optString("year")).build()

    val contactOn get() = app.getBoolean("set:autofillContact", false)
    val cardsOn get() = app.getBoolean("set:autofillCards", true)
    /** For Settings lists: guid to (title, subtitle). */
    fun savedAddresses() = objs("addr").map { o -> o.optString("guid") to (listOf(o.optString("name"), listOf(o.optString("givenName"), o.optString("familyName")).filter { it.isNotBlank() }.joinToString(" "))
        .firstOrNull { it.isNotBlank() } ?: o.optString("streetAddress").ifBlank { "Address" }) to listOf(o.optString("streetAddress"), o.optString("addressLevel2")).filter { it.isNotBlank() }.joinToString(", ")) }
    fun savedCards() = objs("cards").map { o -> o.optString("guid") to ("•••• " + o.optString("number").takeLast(4)) to
        (listOf(o.optString("name"), o.optString("month").padStart(2, '0') + "/" + o.optString("year").takeLast(2)).filter { it.isNotBlank() }.joinToString("  ")) }

    override fun onAddressFetch(): GeckoResult<Array<Autocomplete.Address>> =
        GeckoResult.fromValue(if (contactOn) objs("addr").map { addrOf(it) }.toTypedArray() else emptyArray())
    override fun onCreditCardFetch(): GeckoResult<Array<Autocomplete.CreditCard>> =
        GeckoResult.fromValue(if (cardsOn) objs("cards").map { cardOf(it) }.toTypedArray() else emptyArray())
    override fun onAddressSave(address: Autocomplete.Address) {
        val o = JSONObject().put("guid", address.guid?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString())
        val vals = listOf(address.name, address.givenName, address.additionalName, address.familyName, address.organization, address.streetAddress,
            address.addressLevel1, address.addressLevel2, address.addressLevel3, address.postalCode, address.country, address.tel, address.email)
        addrFields.forEachIndexed { i, f -> o.put(f, vals[i] ?: "") }
        upsert("addr", o)
    }
    override fun onCreditCardSave(creditCard: Autocomplete.CreditCard) {
        upsert("cards", JSONObject().put("guid", creditCard.guid?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString())
            .put("name", creditCard.name ?: "").put("number", creditCard.number ?: "")
            .put("month", creditCard.expirationMonth ?: "").put("year", creditCard.expirationYear ?: ""))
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
