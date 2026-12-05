package com.missax.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.missax.BuildConfig
import com.missax.R
import com.missax.core.account.AdminLock
import com.missax.core.account.Announcements
import com.missax.core.account.Licence
import com.missax.core.account.Updater
import com.missax.core.player.XPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import qrcode.QRCode
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

fun isTv(context: Context) = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

fun shortDate(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT).format(Date(ms))

fun copyText(context: Context, text: String) {
    runCatching {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("MISSA", text))
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }
}

/** QR code noir sur blanc (paiement, e-mail d'assistance). */
@Composable
fun QrImage(text: String, size: Dp = 190.dp) {
    val bmp = remember(text) {
        runCatching {
            QRCode.ofSquares().withColor(android.graphics.Color.BLACK).withBackgroundColor(android.graphics.Color.WHITE)
                .build(text).render().nativeImage() as Bitmap
        }.getOrNull()
    }
    bmp?.let {
        Image(it.asImageBitmap(), null, Modifier.size(size).background(Color.White, RoundedCornerShape(8.dp)).padding(8.dp))
    }
}

/** Fenêtre au style MISSA X (fond, coins, marges). */
@Composable
fun XDialog(onDismiss: () -> Unit, width: Dp = 560.dp, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    TvDialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.widthIn(max = width).padding(16.dp).heightIn(max = 680.dp)
                .background(XColors.Surface, RoundedCornerShape(16.dp)).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) { content() }
    }
}

@Composable
fun DialogTitle(text: String) = Text(text, color = XColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)

@Composable
fun DialogText(text: String, dim: Boolean = false) =
    Text(text, color = if (dim) XColors.TextDim else XColors.Text, fontSize = 15.sp, lineHeight = 21.sp)

// ---------------------------------------------------------------------- Boucle de licence

/**
 * Tant que l'appli est au premier plan : chaque minute, état de la licence (le serveur est
 * redemandé de temps en temps), annonce du responsable, nouvelle version. Affiche l'écran de
 * blocage, ou les fenêtres de rappel hors vidéo.
 */
@Composable
fun LicenceGate() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var reminder by remember { mutableStateOf<Pair<Long, Boolean>?>(null) }
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                withContext(Dispatchers.IO) { if (Licence.shouldRefresh(context)) Licence.refresh(context) }
                val v = Licence.update(context)
                if (v == Licence.Verdict.GRACE && Licence.takeGraceReminder(context)) {
                    Toast.makeText(context, R.string.lic_grace, Toast.LENGTH_LONG).show()
                }
                if (v == Licence.Verdict.OPEN) Licence.takeExpiryReminder(context)?.let { reminder = it }
                if (!v.blocked) withContext(Dispatchers.IO) {
                    Announcements.check(context)
                    Updater.check(context)
                    com.missax.core.account.Contact.flush() // coordonnées saisies hors connexion
                }
                delay(60_000)
            }
        }
    }
    val verdict by Licence.verdict
    if (verdict.blocked) {
        LaunchedEffect(Unit) { XPlayer.stop() }
        BlockScreen(verdict)
        return
    }
    // Rien par-dessus une vidéo : les fenêtres attendent la fin de la lecture.
    if (Nav.current is Screen.Player) return
    val announcement by Announcements.pending
    val update by Updater.available
    when {
        announcement != null -> AnnouncementDialog(announcement!!)
        update != null -> UpdateDialog(update!!)
        reminder != null -> ReminderDialog(reminder!!) { reminder = null }
    }
}

@Composable
private fun AnnouncementDialog(a: Announcements.Announcement) {
    val context = LocalContext.current
    XDialog({ Announcements.seen(context, a) }) {
        DialogTitle(a.title)
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { DialogText(a.message) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val first = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
            XButton(stringResource(R.string.ok), modifier = Modifier.focusRequester(first)) { Announcements.seen(context, a) }
            a.link?.let { link ->
                XButton(stringResource(R.string.announcement_open), primary = false) {
                    Announcements.seen(context, a)
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, link.toUri())) }
                }
            }
        }
    }
}

@Composable
private fun ReminderDialog(r: Pair<Long, Boolean>, onClose: () -> Unit) {
    var renew by remember { mutableStateOf(false) }
    if (renew) { SubscriptionDialog(startOnPlans = true) { renew = false; onClose() }; return }
    val (endsAt, trial) = r
    XDialog(onClose) {
        DialogTitle(stringResource(if (trial) R.string.sub_reminder_trial_title else R.string.sub_reminder_title))
        DialogText(stringResource(if (trial) R.string.sub_reminder_trial else R.string.sub_reminder, shortDate(endsAt)))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            XButton(stringResource(R.string.sub_renew)) { renew = true }
            XButton(stringResource(R.string.sub_later), primary = false, onClick = onClose)
        }
    }
}

@Composable
fun UpdateDialog(info: Updater.Info) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val progress by Updater.progress
    XDialog({ Updater.later(context) }) {
        DialogTitle(stringResource(R.string.update_available, info.version))
        if (info.notes.isNotBlank()) Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { DialogText(info.notes, dim = true) }
        when (val p = progress) {
            is Updater.Progress.Downloading -> {
                DialogText(stringResource(R.string.update_downloading, (p.fraction * 100).toInt()))
                ProgressLine(p.fraction, Modifier.fillMaxWidth())
            }
            Updater.Progress.Installing -> DialogText(stringResource(R.string.update_installing))
            is Updater.Progress.Failed -> DialogText(stringResource(if (p.reason == "permission") R.string.update_permission else R.string.update_failed), dim = true)
            Updater.Progress.Idle -> {}
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val busy = progress is Updater.Progress.Downloading || progress is Updater.Progress.Installing
            XButton(stringResource(R.string.update_now)) { if (!busy) scope.launch { Updater.install(context, info) } }
            XButton(stringResource(R.string.sub_later), primary = false) { Updater.later(context) }
        }
    }
}

// ---------------------------------------------------------------------- Écran de blocage

private fun price(plan: Licence.Plan): String {
    val n = NumberFormat.getIntegerInstance(Locale.FRANCE).format(plan.amount)
    return if (plan.currency == "XAF") "$n FCFA" else "$n ${plan.currency}"
}

@Composable
private fun planLabel(plan: Licence.Plan) = when (plan.id) {
    "year" -> stringResource(R.string.lic_plan_year)
    "m1" -> stringResource(R.string.lic_plan_month)
    else -> stringResource(R.string.lic_plan_months, plan.id.removePrefix("m").toIntOrNull() ?: 1)
}

/**
 * Formules et QR code : sur TV, la formule choisie s'affiche en QR code (le téléphone paie pour
 * CETTE TV) ; sur téléphone, toucher une formule ouvre la page de paiement.
 */
@Composable
fun PlansPanel(onStatus: (String) -> Unit) {
    val context = LocalContext.current
    val tv = remember { isTv(context) }
    val scope = rememberCoroutineScope()
    val plans = remember { Licence.plans(context) }
    var selected by remember { mutableStateOf(plans.firstOrNull { it.id == "m1" } ?: plans.first()) }
    val opening = stringResource(R.string.lic_opening)
    val waiting = stringResource(R.string.lic_waiting)
    val noNet = stringResource(R.string.lic_no_network)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.lic_choose), color = XColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(plans) { plan ->
                val on = plan == selected
                val best = plan.id == "year"
                Column(
                    (if (plan == plans.first()) Modifier.focusRequester(first) else Modifier)
                        .focusCard(RoundedCornerShape(12.dp)) {
                            selected = plan
                            if (!tv) {
                                onStatus(opening)
                                scope.launch {
                                    val url = Licence.createPayment(context, plan.id) ?: Licence.payUrlFor(context, plan.id)
                                    if (url == null) onStatus(noNet)
                                    else if (runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }.isSuccess) onStatus(waiting)
                                }
                            }
                        }
                        .background(if (on) XColors.Accent else XColors.SurfaceHigh, RoundedCornerShape(12.dp))
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val fg = if (on) XColors.OnAccent else XColors.Text
                    Text(planLabel(plan), color = fg, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(price(plan), color = fg, fontSize = 14.sp)
                    if (best) Text(stringResource(R.string.lic_plan_best), color = if (on) XColors.OnAccent else XColors.Accent, fontSize = 12.sp)
                }
            }
        }
        if (tv) {
            val url = Licence.payUrlFor(context, selected.id)
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                url?.let { QrImage(it, 170.dp) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DialogText(stringResource(R.string.lic_scan_plan, planLabel(selected), price(selected)))
                    DialogText(stringResource(R.string.lic_scan, Licence.SITE_ACTIVATE), dim = true)
                    DialogText(stringResource(R.string.lic_two_devices), dim = true)
                }
            }
        } else DialogText(stringResource(R.string.lic_two_devices), dim = true)
    }
}

/** « Votre essai est terminé » : tout l'écran, Retour ferme l'appli (pas de contournement). */
@Composable
private fun BlockScreen(verdict: Licence.Verdict) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val snap by Licence.snapshot
    var status by remember { mutableStateOf<String?>(null) }
    var link by remember { mutableStateOf(false) }
    var help by remember { mutableStateOf(false) }
    val checking = stringResource(R.string.lic_checking)
    val notYet = stringResource(R.string.lic_not_yet)
    val noNet = stringResource(R.string.lic_no_network)
    BackHandler { activity?.finishAffinity() }
    // Vérifie toutes les 5 s : l'écran disparaît tout seul dès que le paiement est confirmé.
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            Licence.refresh(context)
        }
    }
    Box(Modifier.fillMaxSize().background(XColors.Background), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 760.dp).verticalScroll(rememberScrollState()).padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Logo et titre sur une ligne : la page tient en hauteur sur une TV 720p.
            Row(verticalAlignment = Alignment.CenterVertically) {
            FullLogo(Modifier.padding(end = 20.dp), height = 44)
            Text(
                stringResource(
                    when (verdict) {
                        Licence.Verdict.BANNED -> R.string.lic_title_banned
                        Licence.Verdict.RETIRED -> R.string.lic_title_retired
                        Licence.Verdict.BLOCKED_OFFLINE -> R.string.lic_title_offline
                        else -> if ((snap?.expiresAt ?: 0L) == 0L) R.string.lic_title_trial else R.string.lic_title_expired
                    }
                ),
                color = XColors.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold,
            )
            }
            // Arrêt de l'ancienne appli : le message du serveur (section 22.1), sinon le nôtre.
            if (verdict == Licence.Verdict.RETIRED) DialogText(snap?.message?.takeIf { it.isNotBlank() } ?: stringResource(R.string.lic_retired))
            else DialogText(
                stringResource(
                    when (verdict) {
                        Licence.Verdict.BANNED -> R.string.lic_banned
                        Licence.Verdict.BLOCKED_OFFLINE -> R.string.lic_offline
                        else -> if ((snap?.expiresAt ?: 0L) == 0L) R.string.lic_trial_over else R.string.lic_expired
                    }
                )
            )
            if (verdict == Licence.Verdict.BLOCKED_PAY) PlansPanel { status = it }
            snap?.code?.takeIf { it.isNotBlank() }?.let { code ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.lic_your_code), color = XColors.TextDim, fontSize = 15.sp)
                    Text(code, color = XColors.Accent, fontSize = 22.sp, fontWeight = FontWeight.Black)
                }
            }
            status?.let { DialogText(it, dim = true) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (verdict != Licence.Verdict.BANNED) XButton(stringResource(R.string.lic_check)) {
                    status = checking
                    scope.launch {
                        val ok = Licence.refresh(context)
                        status = if (!ok) noNet else if (Licence.update(context).blocked) notYet else null
                    }
                }
                if (verdict == Licence.Verdict.BLOCKED_PAY) XButton(stringResource(R.string.lic_link), primary = false) { link = true }
                XButton(stringResource(R.string.help), primary = false) { help = true }
                XButton(stringResource(R.string.lic_quit), primary = false) { activity?.finishAffinity() }
            }
        }
    }
    if (link) LinkDialog { link = false }
    if (help) SupportDialog { help = false }
}

/** Deuxième appareil : rattache cet appareil à l'abonnement de l'appareil qui a payé. */
@Composable
private fun LinkDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    val texts = mapOf(
        Licence.LinkResult.BAD_CODE to stringResource(R.string.lic_link_bad),
        Licence.LinkResult.NO_SUBSCRIPTION to stringResource(R.string.lic_link_nosub),
        Licence.LinkResult.TOO_MANY to stringResource(R.string.lic_link_full),
        Licence.LinkResult.LOCKED to stringResource(R.string.lic_link_locked),
        Licence.LinkResult.RETIRED to stringResource(R.string.lic_link_retired),
        Licence.LinkResult.NETWORK to stringResource(R.string.lic_no_network),
    )
    XDialog(onClose) {
        DialogTitle(stringResource(R.string.lic_link))
        DialogText(stringResource(R.string.lic_link_help), dim = true)
        InputField(code, { code = it.uppercase().take(14) }, "MISSA-XXXXXX", Modifier.fillMaxWidth())
        message?.let { Text(it, color = XColors.Error, fontSize = 14.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            XButton(stringResource(R.string.lic_link_go)) {
                if (code.isBlank()) return@XButton
                scope.launch {
                    val r = Licence.link(context, code)
                    if (r == Licence.LinkResult.OK) onClose() else message = texts[r]
                }
            }
            XButton(stringResource(R.string.cancel), primary = false, onClick = onClose)
        }
    }
}

// ---------------------------------------------------------------------- Mon abonnement

@Composable
fun SubscriptionDialog(startOnPlans: Boolean = false, onClose: () -> Unit) {
    val context = LocalContext.current
    val snap by Licence.snapshot
    var plans by remember { mutableStateOf(startOnPlans) }
    var devices by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { Licence.refresh(context) }
    if (devices) { DevicesDialog { devices = false }; return }
    XDialog(onClose, width = 720.dp) {
        FullLogo(height = 48)
        DialogTitle(stringResource(R.string.sub_title))
        val s = snap
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val now = System.currentTimeMillis() + (s?.serverOffset ?: 0)
        DialogText(
            when {
                s == null -> stringResource(R.string.sub_unknown)
                !s.enforced -> stringResource(R.string.sub_free)
                s.expiresAt > now -> stringResource(R.string.sub_active, shortDate(s.expiresAt))
                s.graceEndsAt > now -> stringResource(R.string.sub_grace, shortDate(s.graceEndsAt))
                s.expiresAt == 0L && s.trialEndsAt > now -> stringResource(R.string.sub_trial, shortDate(s.trialEndsAt))
                else -> stringResource(R.string.sub_expired)
            }
        )
        s?.code?.takeIf { it.isNotBlank() }?.let { code ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.lic_your_code), color = XColors.TextDim, fontSize = 15.sp)
                Text(code, color = XColors.Accent, fontSize = 20.sp, fontWeight = FontWeight.Black)
            }
            DialogText(stringResource(R.string.sub_second_device), dim = true)
        }
        if (plans) PlansPanel { status = it }
        status?.let { DialogText(it, dim = true) }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!plans) item { XButton(stringResource(R.string.sub_renew)) { plans = true } }
            item { XButton(stringResource(R.string.devices_title), primary = false) { devices = true } }
            s?.code?.takeIf { it.isNotBlank() }?.let { code -> item { XButton("⧉  $code", primary = false) { copyText(context, code) } } }
            item { XButton(stringResource(R.string.close), primary = false, onClick = onClose) }
        }
    }
}

@Composable
private fun DevicesDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<Licence.Devices?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Licence.Device?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    val texts = mapOf(
        Licence.DetachResult.OK to stringResource(R.string.devices_removed),
        Licence.DetachResult.LIMIT to stringResource(R.string.devices_limit),
        Licence.DetachResult.REFUSED to stringResource(R.string.devices_refused),
        Licence.DetachResult.NETWORK to stringResource(R.string.devices_network),
    )
    LaunchedEffect(reload) { info = Licence.devices(context); loaded = true }
    XDialog(onClose) {
        val i = info
        DialogTitle(if (i != null && i.devices.isNotEmpty()) stringResource(R.string.devices_header, i.devices.size, i.maxDevices) else stringResource(R.string.devices_title))
        when {
            !loaded -> DialogText(stringResource(R.string.devices_loading), dim = true)
            i == null -> DialogText(stringResource(R.string.devices_network), dim = true)
            !i.subscribed || i.devices.isEmpty() -> DialogText(stringResource(R.string.devices_none), dim = true)
            else -> LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(i.devices) { d ->
                    val days = ((System.currentTimeMillis() - d.lastSeen) / 86_400_000L).toInt()
                    val seen = when (days) {
                        0 -> stringResource(R.string.devices_seen_today)
                        1 -> stringResource(R.string.devices_seen_yesterday)
                        else -> stringResource(R.string.devices_seen_days, days)
                    }
                    Row(
                        Modifier.fillMaxWidth().background(XColors.SurfaceHigh, RoundedCornerShape(10.dp)).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text((d.model ?: d.code) + if (d.current) " — " + stringResource(R.string.devices_this) else "",
                                color = XColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text(d.code + " · " + seen + if (d.inactive) " · " + stringResource(R.string.devices_inactive) else "",
                                color = XColors.TextDim, fontSize = 13.sp)
                        }
                        if (!d.current) XButton(stringResource(R.string.devices_remove), primary = false) { confirm = d }
                    }
                }
            }
        }
        message?.let { DialogText(it, dim = true) }
        XButton(stringResource(R.string.close), primary = false, onClick = onClose)
    }
    confirm?.let { d ->
        XDialog({ confirm = null }) {
            DialogTitle(stringResource(R.string.devices_remove) + " ?")
            DialogText(stringResource(R.string.devices_remove_message, d.model ?: d.code, info?.detachesLeft ?: 0))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                XButton(stringResource(R.string.devices_remove)) {
                    confirm = null
                    scope.launch {
                        val r = Licence.detach(context, d.code)
                        message = texts[r]
                        reload++
                    }
                }
                XButton(stringResource(R.string.cancel), primary = false) { confirm = null }
            }
        }
    }
}

// ---------------------------------------------------------------------- Aide et contact

/**
 * Comme MISSA TV 360 PLUS (4.9.8, choix du responsable) : l'utilisateur écrit par e-mail ;
 * l'e-mail est prérempli (sujet, code de l'appareil, version, modèle). Sur TV, un QR code
 * ouvre le même e-mail sur le téléphone.
 */
@Composable
fun SupportDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val cats = listOf(
        R.string.support_cat_problem, R.string.support_cat_payment, R.string.support_cat_content,
        R.string.support_cat_suggestion, R.string.support_cat_other,
    )
    var cat by remember { mutableStateOf(cats.first()) }
    val subject = "MISSA X TV — " + stringResource(cat)
    val code = Licence.snapshot.value?.code?.takeIf { it.isNotBlank() }
    val body = buildString {
        append("\n\n\n---\n")
        code?.let { append("Code : ").append(it).append('\n') }
        append("Version : ").append(Licence.version).append('\n')
        append("Appareil : ").append(Licence.model()).append('\n')
        append("Android : ").append(Build.VERSION.RELEASE ?: "").append('\n')
    }
    val mailto = "mailto:${AdminLock.CONTACT_EMAIL}?subject=" + Uri.encode(subject) + "&body=" + Uri.encode(body)
    XDialog(onClose, width = 760.dp) {
        DialogTitle(stringResource(R.string.support_title))
        DialogText(stringResource(R.string.support_intro, AdminLock.CONTACT_EMAIL), dim = true)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(cats) { c -> Pill(stringResource(c), c == cat) { cat = c } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            QrImage(mailto, 170.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DialogText(stringResource(R.string.support_scan))
                Text(AdminLock.CONTACT_EMAIL, color = XColors.Accent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                code?.let { DialogText(stringResource(R.string.lic_your_code) + " : " + it, dim = true) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            XButton(stringResource(R.string.support_write)) {
                runCatching { context.startActivity(Intent(Intent.ACTION_SENDTO, mailto.toUri())) }
                    .onFailure { copyText(context, AdminLock.CONTACT_EMAIL) }
            }
            XButton("⧉  " + AdminLock.CONTACT_EMAIL, primary = false) { copyText(context, AdminLock.CONTACT_EMAIL) }
            XButton(stringResource(R.string.close), primary = false, onClick = onClose)
        }
    }
}

/** Code administrateur des extensions (pavé à 4 chiffres, comme le code parental). */
@Composable
fun AdminCodeDialog(onCancel: () -> Unit, onOk: () -> Unit) {
    var error by remember { mutableStateOf<String?>(null) }
    val wrong = stringResource(R.string.pin_wrong)
    Column {
        PinPad(
            stringResource(R.string.admin_title) + "\n" + stringResource(R.string.admin_buy, AdminLock.CONTACT_EMAIL),
            error,
            onDone = { code -> if (AdminLock.check(code)) onOk() else error = wrong },
            onCancel = onCancel,
        )
    }
}

@Composable
fun TextDialog(title: String, text: String, onClose: () -> Unit) {
    XDialog(onClose, width = 760.dp) {
        DialogTitle(title)
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Text(text, color = XColors.TextDim, fontSize = 14.sp, lineHeight = 21.sp, textAlign = TextAlign.Start)
        }
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        XButton(stringResource(R.string.close), primary = false, modifier = Modifier.focusRequester(first), onClick = onClose)
    }
}

/** Version de l'appli affichée dans À propos. */
val appVersion get() = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
