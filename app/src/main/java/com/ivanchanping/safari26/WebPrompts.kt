/* Ported to Kotlin from Mozilla's geckoview_example BasicGeckoViewPrompt.java (MPL 2.0). This Source Code Form is
 * subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file,
 * You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.ivanchanping.safari26

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.DateFormat
import android.webkit.MimeTypeMap
import android.widget.DatePicker
import android.widget.LinearLayout
import android.widget.TimePicker
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.Autocomplete
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AlertPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AuthPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AutocompleteRequest
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BasePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BeforeUnloadPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ButtonPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ColorPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.DateTimePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.FilePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.FolderUploadPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PopupPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptInstanceDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse
import org.mozilla.geckoview.GeckoSession.PromptDelegate.RepostConfirmPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.SharePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.TextPrompt
import org.mozilla.geckoview.SlowScriptResponse
import java.io.File
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/** webAlertSpec — one website prompt as the glass alert ([WebAlert]) draws it: title, message, text fields, a list of
 *  rows (select / saved logins / colours) and the pill buttons (left to right; 3+ stack). */
class WebAlertSpec(
    val title: String,
    val message: String = "",
    val fields: List<WebField> = emptyList(),
    val items: List<WebItem> = emptyList(),
    val multi: Boolean = false,                       // rows toggle a ✓ instead of picking at once (<select multiple>)
    val secure: Boolean = false,                      // auth prompt over an encrypted connection -> small lock
    val buttons: List<WebButton> = emptyList(),
    val onItem: ((WebItem) -> Unit)? = null,
    val onCancel: () -> Unit,                         // back / tap outside a list
)
class WebField(val hint: String, val initial: String = "", val password: Boolean = false)
class WebItem(val label: String, val checked: Boolean = false, val enabled: Boolean = true, val header: Boolean = false,
              val separator: Boolean = false, val depth: Int = 0, val swatch: Int? = null, val tag: Any? = null)
class WebButton(val label: String, val primary: Boolean = false, val destructive: Boolean = false,
                val onClick: (texts: List<String>, picked: List<WebItem>) -> Unit)

/**
 * webPrompts — every prompt a website can raise (alert / confirm / prompt, HTTP login, <select>, colour, date/time, file
 * upload, save/pick password, card and address, leave-page, resend-form, slow script, pop-ups).
 *
 * Kotlin port of GeckoView's BasicGeckoViewPrompt.java (Mozilla geckoview_example; user 2026-12-09: avoid Java). The
 * Android AlertDialogs are replaced by the app's iOS glass alert ([WebAlert], drawn by BrowserScreen through
 * Ui.webAlert, set via [show]); date/time still use Android's DatePicker / TimePicker in a dialog and file upload uses the
 * system picker. If the page itself closes a prompt (navigation, prompt.setDelegate onPromptDismiss) the alert closes
 * too, and a <select> the page changes while open is redrawn (onPromptUpdate), as in the Java example.
 * Dropped from the Java file: onPermissionPrompt / onMediaPrompt (never called; site permissions use Browser.onPermissionAsk).
 * Each shown prompt and pressed button logs "webPrompt …" through Diag (uploads to the box).
 * Status: compile-checked; not yet seen on a phone.
 */
class WebPrompts(private val activity: Activity) : GeckoSession.PromptDelegate {
    var filePickerRequestCode = 1
    /** Set by MainActivity: draw (non-null) or remove (null) the glass alert. */
    var show: ((WebAlertSpec?) -> Unit)? = null
    private var shown: WebAlertSpec? = null
    private var fileResponse: GeckoResult<PromptResponse>? = null
    private var filePrompt: FilePrompt? = null

    /** Completes a result at most once (a second complete() throws). */
    private fun <T> GeckoResult<T>.once(): (T) -> Unit { var done = false; return { v -> if (!done) { done = true; complete(v) } } }

    private fun present(spec: WebAlertSpec, prompt: BasePrompt? = null, onUpdate: ((BasePrompt) -> Unit)? = null): Boolean {
        val s = show ?: return false
        shown = spec; s(spec)
        prompt?.setDelegate(object : PromptInstanceDelegate {
            override fun onPromptDismiss(p: BasePrompt) { if (shown === spec) spec.onCancel() }
            override fun onPromptUpdate(p: BasePrompt) { if (shown === spec && onUpdate != null) onUpdate(p) }
        })
        Diag.log("webPrompt show \"${spec.title.take(60)}\" fields=${spec.fields.size} items=${spec.items.size}")
        return true
    }

    private fun close() { shown = null; show?.invoke(null) }

    private fun btn(label: String, primary: Boolean = false, destructive: Boolean = false, act: (List<String>, List<WebItem>) -> Unit) =
        WebButton(label, primary, destructive) { t, p -> Diag.log("webPrompt tap \"$label\""); close(); act(t, p) }

    /** JS alert/confirm/prompt: Gecko often gives no title — then the message becomes the bold title. */
    private fun titleMsg(title: String?, msg: String?): Pair<String, String> =
        if (title.isNullOrBlank()) (msg ?: "") to "" else title to (msg ?: "")

    /** Standard two-pill alert; [no] is the cancel-style pill, [yes] the blue one. */
    private fun twoButton(prompt: BasePrompt, title: String, msg: String, no: String, yes: String, destructive: Boolean = false,
                          onNo: () -> PromptResponse, onYes: () -> PromptResponse): GeckoResult<PromptResponse> {
        val res = GeckoResult<PromptResponse>(); val done = res.once()
        val spec = WebAlertSpec(title, msg,
            buttons = listOf(btn(no) { _, _ -> done(onNo()) },
                             btn(yes, primary = !destructive, destructive = destructive) { _, _ -> done(onYes()) }),
            onCancel = { close(); done(prompt.dismiss()) })
        return if (present(spec, prompt)) res else GeckoResult.fromValue(prompt.dismiss())
    }

    /** Pick one row from a list (saved card / address / login); Cancel pill below. */
    private fun <T : Autocomplete.Option<*>> pickOne(req: AutocompleteRequest<T>, title: String, labels: List<String>): GeckoResult<PromptResponse> {
        val res = GeckoResult<PromptResponse>(); val done = res.once()
        val spec = WebAlertSpec(title, items = labels.mapIndexed { i, l -> WebItem(l, tag = i) },
            onItem = { close(); done(req.confirm(req.options[it.tag as Int])) },
            buttons = listOf(btn("Cancel") { _, _ -> done(req.dismiss()) }),
            onCancel = { close(); done(req.dismiss()) })
        return if (present(spec)) res else GeckoResult.fromValue(req.dismiss())
    }

    private fun prefs() = activity.getSharedPreferences("safari26", 0)

    override fun onAlertPrompt(session: GeckoSession, prompt: AlertPrompt): GeckoResult<PromptResponse> {
        val res = GeckoResult<PromptResponse>(); val done = res.once()
        val (t, m) = titleMsg(prompt.title, prompt.message)
        val spec = WebAlertSpec(t, m, buttons = listOf(btn("OK", primary = true) { _, _ -> done(prompt.dismiss()) }),
            onCancel = { close(); done(prompt.dismiss()) })
        return if (present(spec, prompt)) res else GeckoResult.fromValue(prompt.dismiss())
    }

    override fun onButtonPrompt(session: GeckoSession, prompt: ButtonPrompt): GeckoResult<PromptResponse> {
        val (t, m) = titleMsg(prompt.title, prompt.message)
        return twoButton(prompt, t, m, "Cancel", "OK",
            onNo = { prompt.confirm(ButtonPrompt.Type.NEGATIVE) }, onYes = { prompt.confirm(ButtonPrompt.Type.POSITIVE) })
    }

    override fun onSharePrompt(session: GeckoSession, prompt: SharePrompt): GeckoResult<PromptResponse> =
        GeckoResult.fromValue(prompt.dismiss())

    override fun onRepostConfirmPrompt(session: GeckoSession, prompt: RepostConfirmPrompt): GeckoResult<PromptResponse> =
        twoButton(prompt, activity.getString(R.string.repost_confirm_title), activity.getString(R.string.repost_confirm_message),
            activity.getString(R.string.repost_confirm_cancel), activity.getString(R.string.repost_confirm_resend),
            onNo = { prompt.confirm(AllowOrDeny.DENY) }, onYes = { prompt.confirm(AllowOrDeny.ALLOW) })

    /** Safari26: ask before saving a card (Firefox CreditCardSaveDialog); off when Settings > AutoFill > Credit Cards is off. */
    override fun onCreditCardSave(session: GeckoSession, request: AutocompleteRequest<Autocomplete.CreditCardSaveOption>): GeckoResult<PromptResponse> {
        if (request.options.isEmpty() || !prefs().getBoolean("set:autofillCards", true)) return GeckoResult.fromValue(request.dismiss())
        val option = request.options[0]
        val num = option.value.number ?: ""
        return saveAsk(request, "Save this card?", "•••• " + num.takeLast(4), "Save", "Not Now") { request.confirm(option) }
    }

    /** Safari26: ask before saving an address (only when "Use Contact Info" is on). */
    override fun onAddressSave(session: GeckoSession, request: AutocompleteRequest<Autocomplete.AddressSaveOption>): GeckoResult<PromptResponse> {
        if (request.options.isEmpty() || !prefs().getBoolean("set:autofillContact", false)) return GeckoResult.fromValue(request.dismiss())
        val option = request.options[0]
        val msg = ((option.value.name ?: "") + "\n" + (option.value.streetAddress ?: "")).trim()
        return saveAsk(request, "Save this address?", msg, "Save", "Not Now") { request.confirm(option) }
    }

    /** Safari26: ask before saving (the example confirmed silently). Saved logins go to Logins.kt (encrypted on the phone). */
    override fun onLoginSave(session: GeckoSession, request: AutocompleteRequest<Autocomplete.LoginSaveOption>): GeckoResult<PromptResponse> {
        if (request.options.isEmpty()) return GeckoResult.fromValue(request.dismiss())
        val option = request.options[0]
        val site = Uri.parse(option.value.origin).host ?: option.value.origin
        return saveAsk(request, activity.getString(R.string.save_login_title, site), option.value.username,
            activity.getString(R.string.save_login_save), activity.getString(R.string.save_login_never)) { request.confirm(option) }
    }

    private fun saveAsk(req: AutocompleteRequest<*>, title: String, msg: String, yes: String, no: String, confirm: () -> PromptResponse): GeckoResult<PromptResponse> {
        val res = GeckoResult<PromptResponse>(); val done = res.once()
        val spec = WebAlertSpec(title, msg,
            buttons = listOf(btn(no) { _, _ -> done(req.dismiss()) }, btn(yes, primary = true) { _, _ -> done(confirm()) }),
            onCancel = { close(); done(req.dismiss()) })
        return if (present(spec)) res else GeckoResult.fromValue(req.dismiss())
    }

    /** Safari26: pick which saved card fills the form. */
    override fun onCreditCardSelect(session: GeckoSession, request: AutocompleteRequest<Autocomplete.CreditCardSelectOption>): GeckoResult<PromptResponse> {
        if (request.options.isEmpty()) return GeckoResult.fromValue(request.dismiss())
        return pickOne(request, "Credit Cards", request.options.map { "•••• " + (it.value.number ?: "").takeLast(4) })
    }

    /** Safari26: pick which saved address fills the form. */
    override fun onAddressSelect(session: GeckoSession, request: AutocompleteRequest<Autocomplete.AddressSelectOption>): GeckoResult<PromptResponse> {
        if (request.options.isEmpty()) return GeckoResult.fromValue(request.dismiss())
        return pickOne(request, "Addresses", request.options.map { ((it.value.name ?: "") + "  " + (it.value.streetAddress ?: "")).trim() })
    }

    /** Safari26: choose which saved login to fill (one login = filled directly). */
    override fun onLoginSelect(session: GeckoSession, request: AutocompleteRequest<Autocomplete.LoginSelectOption>): GeckoResult<PromptResponse> {
        if (request.options.isEmpty()) return GeckoResult.fromValue(request.dismiss())
        if (request.options.size == 1) return GeckoResult.fromValue(request.confirm(request.options[0]))
        return pickOne(request, "Passwords", request.options.map { o -> o.value.username.ifEmpty { "(no username)" } })
    }

    override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: BeforeUnloadPrompt): GeckoResult<PromptResponse> =
        twoButton(prompt, activity.getString(R.string.before_unload_title), activity.getString(R.string.before_unload_message),
            activity.getString(R.string.before_unload_stay), activity.getString(R.string.before_unload_leave_page), destructive = true,
            onNo = { prompt.confirm(AllowOrDeny.DENY) }, onYes = { prompt.confirm(AllowOrDeny.ALLOW) })

    override fun onFolderUploadPrompt(session: GeckoSession, prompt: FolderUploadPrompt): GeckoResult<PromptResponse> =
        twoButton(prompt, activity.getString(R.string.folder_upload_title), activity.getString(R.string.folder_upload_message),
            activity.getString(R.string.folder_upload_confirm_cancel), activity.getString(R.string.folder_upload_confirm_accept),
            onNo = { prompt.confirm(AllowOrDeny.DENY) }, onYes = { prompt.confirm(AllowOrDeny.ALLOW) })

    override fun onTextPrompt(session: GeckoSession, prompt: TextPrompt): GeckoResult<PromptResponse> {
        val res = GeckoResult<PromptResponse>(); val done = res.once()
        val (t, m) = titleMsg(prompt.title, prompt.message)
        val spec = WebAlertSpec(t, m, fields = listOf(WebField("", prompt.defaultValue ?: "")),
            buttons = listOf(btn("Cancel") { _, _ -> done(prompt.dismiss()) },
                             btn("OK", primary = true) { texts, _ -> done(prompt.confirm(texts[0])) }),
            onCancel = { close(); done(prompt.dismiss()) })
        return if (present(spec, prompt)) res else GeckoResult.fromValue(prompt.dismiss())
    }

    override fun onAuthPrompt(session: GeckoSession, prompt: AuthPrompt): GeckoResult<PromptResponse> {
        val res = GeckoResult<PromptResponse>(); val done = res.once()
        val o = prompt.authOptions
        val onlyPassword = (o.flags and AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD) != 0
        val fields = buildList {
            if (!onlyPassword) add(WebField(activity.getString(R.string.username), o.username ?: ""))
            add(WebField(activity.getString(R.string.password), o.password ?: "", password = true))
        }
        val spec = WebAlertSpec(prompt.title ?: "", prompt.message ?: "", fields = fields, secure = o.level != AuthPrompt.AuthOptions.Level.NONE,
            buttons = listOf(btn("Cancel") { _, _ -> done(prompt.dismiss()) },
                             btn("Log In", primary = true) { t, _ -> done(if (onlyPassword) prompt.confirm(t[0]) else prompt.confirm(t[0], t[1])) }),
            onCancel = { close(); done(prompt.dismiss()) })
        return if (present(spec, prompt)) res else GeckoResult.fromValue(prompt.dismiss())
    }

    /** Flattens a <select>'s choices into rows; option groups become grey headers with their options indented. A MENU
     *  (context menu) keeps sub-menus closed: tapping one opens it as its own list. */
    private fun choiceRows(type: Int, choices: Array<ChoicePrompt.Choice>, depth: Int, out: MutableList<WebItem>) {
        for (c in choices) {
            val kids = c.items
            val group = kids != null && type != ChoicePrompt.Type.MENU
            out += WebItem(c.label, c.selected, enabled = !c.disabled && !c.separator && !group, header = group,
                separator = c.separator, depth = depth, tag = c)
            if (group) choiceRows(type, kids!!, depth + 1, out)
        }
    }

    private fun showChoice(title: String?, message: String?, type: Int, choices: Array<ChoicePrompt.Choice>, prompt: ChoicePrompt,
                           done: (PromptResponse) -> Unit) {
        val rows = ArrayList<WebItem>().also { choiceRows(type, choices, 0, it) }
        val cancel = { close(); done(prompt.dismiss()) }
        val spec = if (type == ChoicePrompt.Type.MULTIPLE) WebAlertSpec(title ?: "", message ?: "", items = rows, multi = true,
            buttons = listOf(btn("Cancel") { _, _ -> done(prompt.dismiss()) },
                             btn("Done", primary = true) { _, picked -> done(prompt.confirm(picked.map { (it.tag as ChoicePrompt.Choice).id }.toTypedArray())) }),
            onCancel = cancel)
        else WebAlertSpec(title ?: "", message ?: "", items = rows,
            onItem = { row ->
                val c = row.tag as ChoicePrompt.Choice
                val kids = c.items
                if (type == ChoicePrompt.Type.MENU && kids != null) showChoice(c.label, null, type, kids, prompt, done)   // sub-menu
                else { Diag.log("webPrompt pick \"${c.label.take(40)}\""); close(); done(prompt.confirm(c)) }
            },
            buttons = listOf(btn("Cancel") { _, _ -> done(prompt.dismiss()) }),
            onCancel = cancel)
        if (!present(spec, prompt) { p -> val n = p as ChoicePrompt; showChoice(n.title, n.message, n.type, n.choices, n, done) }) done(prompt.dismiss())
    }

    override fun onChoicePrompt(session: GeckoSession, prompt: ChoicePrompt): GeckoResult<PromptResponse> {
        val res = GeckoResult<PromptResponse>()
        showChoice(prompt.title, prompt.message, prompt.type, prompt.choices, prompt, res.once())
        return res
    }

    override fun onColorPrompt(session: GeckoSession, prompt: ColorPrompt): GeckoResult<PromptResponse> {
        val res = GeckoResult<PromptResponse>(); val done = res.once()
        val initial = try { android.graphics.Color.parseColor(prompt.defaultValue) } catch (e: IllegalArgumentException) { 0 }
        val names = listOf("Red" to 0xffff4444, "Dark Red" to 0xffcc0000, "Orange" to 0xffffbb33, "Dark Orange" to 0xffff8800,
            "Green" to 0xff99cc00, "Dark Green" to 0xff669900, "Blue" to 0xff33b5e5, "Dark Blue" to 0xff0099cc, "Purple" to 0xffaa66cc,
            "White" to 0xffffffff, "Light Gray" to 0xffaaaaaa, "Dark Gray" to 0xff555555, "Black" to 0xff000000)
        val spec = WebAlertSpec(prompt.title ?: "Colors", items = names.map { (n, c) -> WebItem(n, c.toInt() == initial, swatch = c.toInt(), tag = c.toInt()) },
            onItem = { close(); done(prompt.confirm(String.format("#%06x", 0xffffff and (it.tag as Int)))) },
            buttons = listOf(btn("Cancel") { _, _ -> done(prompt.dismiss()) }),
            onCancel = { close(); done(prompt.dismiss()) })
        return if (present(spec, prompt)) res else GeckoResult.fromValue(prompt.dismiss())
    }

    private fun parseDate(f: SimpleDateFormat, value: String?, defaultToNow: Boolean): Date? =
        try { if (!value.isNullOrEmpty()) f.parse(value) else null } catch (e: ParseException) { null } ?: if (defaultToNow) Date() else null

    /** Date / time inputs: Android's DatePicker / TimePicker in a dialog (Cancel / Clear / OK), as in the Java example. */
    override fun onDateTimePrompt(session: GeckoSession, prompt: DateTimePrompt): GeckoResult<PromptResponse> {
        val format = when (prompt.type) {
            DateTimePrompt.Type.DATE -> "yyyy-MM-dd"
            DateTimePrompt.Type.MONTH -> "yyyy-MM"
            DateTimePrompt.Type.WEEK -> "yyyy-'W'ww"
            DateTimePrompt.Type.TIME -> "HH:mm"
            DateTimePrompt.Type.DATETIME_LOCAL -> "yyyy-MM-dd'T'HH:mm"
            else -> return GeckoResult.fromValue(prompt.dismiss())
        }
        val formatter = SimpleDateFormat(format, Locale.ROOT)
        val minDate = parseDate(formatter, prompt.minValue, false)
        val maxDate = parseDate(formatter, prompt.maxValue, false)
        val cal: Calendar = formatter.calendar.apply { time = parseDate(formatter, prompt.defaultValue, true)!! }
        val hasDate = prompt.type != DateTimePrompt.Type.TIME
        val hasTime = prompt.type == DateTimePrompt.Type.TIME || prompt.type == DateTimePrompt.Type.DATETIME_LOCAL
        val datePicker = if (hasDate) DatePicker(activity).apply {
            init(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH), null)
            minDate?.let { setMinDate(it.time) }; maxDate?.let { setMaxDate(it.time) }
        } else null
        val timePicker = if (hasTime) TimePicker(activity).apply {
            hour = cal.get(Calendar.HOUR_OF_DAY); minute = cal.get(Calendar.MINUTE)
            setIs24HourView(DateFormat.is24HourFormat(activity))
        } else null
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            datePicker?.let { addView(it) }; timePicker?.let { addView(it) }
        }
        val res = GeckoResult<PromptResponse>(); val done = res.once()
        val dialog = AlertDialog.Builder(activity).setTitle(prompt.title).setView(android.widget.ScrollView(activity).apply { addView(box) })
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.clear_field) { _, _ -> done(prompt.confirm("")) }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                datePicker?.let { cal.set(it.year, it.month, it.dayOfMonth) }
                timePicker?.let { cal.set(Calendar.HOUR_OF_DAY, it.hour); cal.set(Calendar.MINUTE, it.minute) }
                done(prompt.confirm(formatter.format(cal.time)))
            }.create()
        dialog.setOnDismissListener { if (!prompt.isComplete) done(prompt.dismiss()) }
        dialog.show()
        prompt.setDelegate(object : PromptInstanceDelegate { override fun onPromptDismiss(p: BasePrompt) { dialog.dismiss() } })
        return res
    }

    /** File upload: the system picker (ACTIVITY result comes back through MainActivity.onActivityResult -> [onFileCallbackResult]). */
    override fun onFilePrompt(session: GeckoSession, prompt: FilePrompt): GeckoResult<PromptResponse> {
        val intent = if (prompt.type == FilePrompt.Type.FOLDER) Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addCategory(Intent.CATEGORY_DEFAULT)
        else {
            // Merge all given MIME types into one, using a wildcard where they differ.
            var type: String? = null; var sub: String? = null
            prompt.mimeTypes?.forEach { raw ->
                val n = raw.trim().lowercase(Locale.ROOT)
                val slash = n.indexOf('/').let { if (it < 0) n.length else it }
                val t = n.substring(0, slash); val s = n.substring(minOf(slash + 1, n.length))
                type = if (type == null || type == t) t else "*"
                sub = if (sub == null || sub == s) s else "*"
            }
            Intent(Intent.ACTION_GET_CONTENT).apply {
                setType((type ?: "*") + "/" + (sub ?: "*"))
                addCategory(Intent.CATEGORY_OPENABLE)
                putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                if (prompt.type == FilePrompt.Type.MULTIPLE) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                if (!prompt.mimeTypes.isNullOrEmpty()) putExtra(Intent.EXTRA_MIME_TYPES, prompt.mimeTypes)
            }
        }
        val res = GeckoResult<PromptResponse>()
        return try {
            fileResponse = res; filePrompt = prompt
            @Suppress("DEPRECATION") activity.startActivityForResult(intent, filePickerRequestCode)
            Diag.log("webPrompt filePicker type=${prompt.type}")
            res
        } catch (e: ActivityNotFoundException) {
            Diag.log("webPrompt filePicker no activity: $e"); fileResponse = null; filePrompt = null
            GeckoResult.fromValue(prompt.dismiss())
        }
    }

    fun onFileCallbackResult(resultCode: Int, data: Intent?) {
        val res = fileResponse ?: return
        val prompt = filePrompt ?: return
        fileResponse = null; filePrompt = null
        if (resultCode != Activity.RESULT_OK || data == null) { res.complete(prompt.dismiss()); return }
        var uri = data.data
        if (prompt.type == FilePrompt.Type.FOLDER) { res.complete(prompt.confirm(activity, uri!!)); return }
        val clip = data.clipData
        if (prompt.type == FilePrompt.Type.MULTIPLE && clip != null) {
            val uris = (0 until clip.itemCount).mapNotNull { i -> clip.getItemAt(i).uri?.let { if ("file".equals(it.scheme, true)) it else toFileUri(activity, "/temps", it) } }
            res.complete(if (uris.isEmpty()) prompt.dismiss() else prompt.confirm(activity, uris.toTypedArray())); return
        }
        if (uri == null) { res.complete(prompt.dismiss()); return }
        if (!"file".equals(uri.scheme, ignoreCase = true)) uri = toFileUri(activity.baseContext, "/temps", uri)
        res.complete(if (uri == null) prompt.dismiss() else prompt.confirm(activity, uri))
    }

    /** Copies a content:// [uri] into the cache folder [dir] and returns its file:// Uri (null on failure). */
    private fun toFileUri(context: Context, dir: String, uri: Uri): Uri? {
        val cache = File(context.cacheDir, dir)
        if (!cache.exists() && !cache.mkdirs()) return null
        val cr = context.contentResolver
        val name = fileName(cr, uri) ?: (UUID.randomUUID().toString().replace("-", "") + System.currentTimeMillis() +
            (cr.getType(uri)?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }?.let { ".$it" } ?: ""))
        val out = File(cache, name.replace(Regex("[^a-zA-Z0-9._]+"), "_"))
        return try {
            (cr.openInputStream(uri) ?: return null).use { input -> out.outputStream().use { input.copyTo(it) } }
            Uri.fromFile(out)
        } catch (e: Exception) { Diag.log("webPrompt file copy failed: $e"); null }
    }

    private fun fileName(cr: ContentResolver, uri: Uri): String? =
        cr.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { c.getString(it) } else null
        }

    /** "Page is slow": Wait / Stop (called by Browser's ContentDelegate.onSlowScript). */
    fun onSlowScriptPrompt(session: GeckoSession, title: String, reportAction: GeckoResult<SlowScriptResponse>) {
        val done = reportAction.once()
        val spec = WebAlertSpec(title, buttons = listOf(
            btn(activity.getString(R.string.wait)) { _, _ -> done(SlowScriptResponse.CONTINUE) },
            btn(activity.getString(R.string.stop), primary = true) { _, _ -> done(SlowScriptResponse.STOP) }),
            onCancel = { close(); done(SlowScriptResponse.CONTINUE) })
        if (!present(spec)) done(SlowScriptResponse.CONTINUE)
    }

    /** Set by MainActivity: small toast at the top (e.g. "Pop-up blocked"). */
    var toast: ((String) -> Unit)? = null

    /** Gecko asks only for pop-ups a page opens without a tap. Settings > Block Pop-ups (default on) -> deny + toast. */
    override fun onPopupPrompt(session: GeckoSession, prompt: PopupPrompt): GeckoResult<PromptResponse> {
        val block = prefs().getBoolean("set:blockPopups", true)
        Diag.log("webPrompt popup ${prompt.targetUri?.take(80)} blocked=$block")
        if (block) toast?.invoke("Pop-up blocked")
        return GeckoResult.fromValue(prompt.confirm(if (block) AllowOrDeny.DENY else AllowOrDeny.ALLOW))
    }
}

/**
 * webAlert — the glass alert for website prompts: centred 300 dp white glass panel (30 dp corners, alertPop), bold
 * centred title, message, pill text fields (password fields hidden), a scrolling list of rows (✓ column, colour dot,
 * grey group headers, indented options), then the pills — two side by side (grey left, blue right), three or more
 * stacked. Same look as InputAlert / ConfirmAlert in Ui.kt. Tapping outside only cancels when the alert is a list.
 */
@Composable
fun WebAlert(spec: WebAlertSpec) {
    val texts = remember(spec) { spec.fields.map { mutableStateOf(it.initial) } }
    val picked = remember(spec) { mutableStateListOf<WebItem>().apply { if (spec.multi) addAll(spec.items.filter { it.checked && !it.header }) } }
    val fr = remember(spec) { FocusRequester() }
    Box(Modifier.fillMaxSize().background(Color(0x33000000))
        .clickable(remember { MutableInteractionSource() }, null) { if (spec.items.isNotEmpty()) spec.onCancel() },
        contentAlignment = Alignment.Center) {
        GlassPanel(Modifier.alertPop().width(300.dp).imePadding(), radius = 30.dp) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (spec.title.isNotBlank()) Text(spec.title, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center))
                if (spec.message.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(spec.message, style = TextStyle(fontSize = 14.sp, textAlign = TextAlign.Center, color = Color(0xFF3C3C43)),
                        modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()))
                }
                if (spec.secure) { Spacer(Modifier.height(6.dp)); Icon(Icons.Filled.Lock, "Secure", Modifier.size(16.dp), tint = Ios.Secondary) }
                texts.forEachIndexed { i, s ->
                    val f = spec.fields[i]
                    Spacer(Modifier.height(if (i == 0) 14.dp else 8.dp))
                    BasicTextField(s.value, { s.value = it }, singleLine = true, textStyle = TextStyle(fontSize = 17.sp), cursorBrush = SolidColor(Ios.Blue),
                        visualTransformation = if (f.password) PasswordVisualTransformation() else VisualTransformation.None,
                        keyboardOptions = if (f.password) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default,
                        decorationBox = { inner -> Box { if (s.value.isEmpty() && f.hint.isNotEmpty()) Text(f.hint, fontSize = 17.sp, color = Ios.Secondary); inner() } },
                        modifier = Modifier.fillMaxWidth().height(40.dp).clip(CircleShape).background(Ios.Fill).padding(horizontal = 14.dp, vertical = 9.dp)
                            .then(if (i == 0) Modifier.focusRequester(fr) else Modifier))
                }
                if (spec.items.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        spec.items.forEach { it -> WebAlertRow(it, if (spec.multi) it in picked else it.checked) {
                            if (spec.multi) { if (it in picked) picked.remove(it) else picked.add(it) } else spec.onItem?.invoke(it)
                        } }
                    }
                }
                if (spec.buttons.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    val tap: (WebButton) -> Unit = { b -> b.onClick(texts.map { it.value }, picked.toList()) }
                    @Composable fun Pill(b: WebButton, m: Modifier) =
                        if (b.primary) BluePill(b.label, m) { tap(b) }
                        else BluePill(b.label, m, color = Ios.Fill, textColor = if (b.destructive) Ios.Red else Color.Black) { tap(b) }
                    if (spec.buttons.size <= 2) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { spec.buttons.forEach { Pill(it, Modifier.weight(1f)) } }
                    else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { spec.buttons.forEach { Pill(it, Modifier.fillMaxWidth()) } }
                }
            }
        }
    }
    if (spec.fields.isNotEmpty()) LaunchedEffect(spec) { fr.requestFocus() }
}

/** webAlertRow — one 44 dp list row: separator line, grey group header, or ✓ column + optional colour dot + label. */
@Composable
private fun WebAlertRow(item: WebItem, checked: Boolean, onClick: () -> Unit) {
    when {
        item.separator -> HorizontalDivider(Modifier.padding(vertical = 4.dp), color = Color(0x1F000000))
        item.header -> Text(item.label, style = TextStyle(fontSize = 13.sp, color = Ios.Secondary, fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(start = (8 + 16 * item.depth).dp, top = 10.dp, bottom = 4.dp))
        else -> Row(Modifier.fillMaxWidth().height(44.dp).clip(CircleShape).iosPressRow(item.enabled) { onClick() }
            .alpha(if (item.enabled) 1f else 0.4f).padding(start = (4 + 16 * item.depth).dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(28.dp)) { if (checked) Icon(Icons.Filled.Check, null, Modifier.size(18.dp), tint = Ios.Blue) }
            item.swatch?.let { Box(Modifier.padding(end = 10.dp).size(20.dp).clip(CircleShape).background(Color(it))) }
            Text(item.label, fontSize = 17.sp, maxLines = 1, modifier = Modifier.weight(1f))
        }
    }
}
