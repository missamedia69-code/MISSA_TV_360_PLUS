package com.missax.ui

import androidx.compose.ui.text.style.TextAlign

import androidx.compose.foundation.layout.systemBarsPadding

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.LocaleListCompat
import coil3.compose.AsyncImage
import com.missax.R
import com.missax.core.Prefs
import com.missax.core.account.Contact
import com.missax.core.account.Licence
import com.missax.core.brand.Brand
import com.missax.core.plugins.Extensions
import com.missax.core.universe.Universes
import com.missax.core.universe.XUniverse
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ------------------------------------------------------------------------------ Chargement

/** Image de démarrage (section 21.4) : portrait ou paysage ; variantes anglaise et Noël si fournies. */
private fun bootImage(context: Context, portrait: Boolean): Int {
    val base = if (portrait) "demarrage_portrait" else "demarrage_paysage"
    val en = AppCompatDelegate.getApplicationLocales().toLanguageTags().startsWith("en")
    fun id(name: String) = context.resources.getIdentifier(name, "drawable", context.packageName)
    return listOfNotNull(
        if (Brand.isDecember()) id(base + "_noel") else null,
        if (en) id(base + "_en") else null,
    ).firstOrNull { it != 0 } ?: if (portrait) R.drawable.demarrage_portrait else R.drawable.demarrage_paysage
}

/**
 * Écran de chargement (sections 20.1 et 21.4) : l'image du propriétaire, et tout en bas une
 * barre fine et une ligne qui suit le vrai travail. On passe dès que l'accueil peut s'afficher
 * depuis la base (au plus 3 s) ; à la toute première ouverture, on attend les extensions, puis
 * « Continuer ».
 */
@Composable
fun BootScreen(onReady: () -> Unit) {
    val context = LocalContext.current
    val cfg = LocalConfiguration.current
    val portrait = cfg.screenHeightDp > cfg.screenWidthDp
    val image = remember(portrait) { bootImage(context, portrait) }
    val progress by Extensions.progress.collectAsState()
    val ext by Extensions.state.collectAsState()
    val universes by Universes.state.collectAsState()
    val homeReady = universes[XUniverse.HOME.id]?.rows?.isNotEmpty() == true
    val first = remember { !Prefs.getBoolean("boot_done") }
    var canContinue by remember { mutableStateOf(false) }
    val ready by rememberUpdatedState(homeReady)
    val extDone by rememberUpdatedState(!ext.loading)

    LaunchedEffect(Unit) {
        val t0 = System.currentTimeMillis()
        if (!first) {
            while (true) {
                val elapsed = System.currentTimeMillis() - t0
                if ((ready && elapsed >= 700) || elapsed >= 3_000) break
                delay(100)
            }
            onReady()
        } else {
            // Première installation : extensions à télécharger (au plus 2 min, puis on laisse passer).
            // Box : dès que l'accueil a du contenu, la suite se télécharge derrière (2 min 30 d'attente
            // mesurées sur une TV de 512 Mo, alors que l'accueil était prêt au bout de 30 s).
            while (!extDone && !(ready && Prefs.lightDevice) && System.currentTimeMillis() - t0 < 120_000) delay(200)
            canContinue = true
        }
    }
    val (done, total) = progress
    val status = when {
        total > 0 && done < total -> stringResource(R.string.boot_ext, done, total)
        canContinue -> stringResource(R.string.boot_ready)
        first && !extDone -> if (total > 0) stringResource(R.string.boot_ext, done, total) else stringResource(R.string.boot_ext_start)
        !homeReady && !canContinue -> stringResource(R.string.boot_catalog)
        else -> stringResource(R.string.boot_ready)
    }
    val fraction = when {
        canContinue || (homeReady && (total == 0 || done >= total)) -> 1f
        total > 0 -> 0.1f + 0.8f * done / total
        else -> 0.1f
    }

    Box(Modifier.fillMaxSize().background(XColors.Background)) {
        if (image != 0) AsyncImage(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        // Rien par-dessus l'image, sauf les 8 % du bas : dégradé noir léger (55 %), barre, état.
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))))
                .padding(horizontal = 32.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (canContinue) {
                val fr = remember { FocusRequester() }
                LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
                XButton(stringResource(R.string.boot_continue), modifier = Modifier.focusRequester(fr).padding(bottom = 8.dp)) {
                    Prefs.putBoolean("boot_done", true); onReady()
                }
            }
            Box(Modifier.fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(2.dp))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(XColors.Accent, RoundedCornerShape(2.dp)))
            }
            Text(status, color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

// ------------------------------------------------------------------------------ Langue

/** Première ouverture : Français ou English (section 20.2), présélection selon le téléphone. */
@Composable
fun LanguageScreen(onDone: () -> Unit) {
    val deviceEn = remember { java.util.Locale.getDefault().language == "en" }
    val frFocus = remember { FocusRequester() }
    val enFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { (if (deviceEn) enFocus else frFocus).requestFocus() } }
    fun choose(tag: String) {
        Prefs.putBoolean("lang_chosen", true)
        onDone()
        // Changement immédiat de toute l'appli (l'activité se recrée dans la nouvelle langue).
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
    }
    // Mise en page soignée (demande du propriétaire) : drapeaux, cartes centrées, empilées sur
    // téléphone (elles débordaient de l'écran), côte à côte sur tablette et TV.
    val compact = isCompact()
    Column(
        Modifier.fillMaxSize().background(XColors.Background).systemBarsPadding().padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Logo(height = if (compact) 48 else 56)
        Spacer(Modifier.height(if (compact) 28.dp else 32.dp))
        // Texte de cet écran dans les deux langues.
        Text("Choisissez votre langue", color = XColors.Text, fontSize = if (compact) 22.sp else 26.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center)
        Text("Choose your language", color = XColors.TextDim, fontSize = if (compact) 15.sp else 18.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(if (compact) 28.dp else 36.dp))
        val fr: @Composable (Modifier) -> Unit = { m -> LanguageChoice("🇫🇷", "Français", "Toute l'appli en français", m.focusRequester(frFocus)) { choose("fr") } }
        val en: @Composable (Modifier) -> Unit = { m -> LanguageChoice("🇬🇧", "English", "The whole app in English", m.focusRequester(enFocus)) { choose("en") } }
        if (compact) {
            Column(Modifier.widthIn(max = 360.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                fr(Modifier.fillMaxWidth()); en(Modifier.fillMaxWidth())
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) { fr(Modifier.width(280.dp)); en(Modifier.width(280.dp)) }
        }
    }
}

/** Carte de langue : drapeau, nom, phrase dans la langue ; contour au focus seulement. */
@Composable
private fun LanguageChoice(flag: String, name: String, detail: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.focusCard(shape, onClick = onClick).background(XColors.Surface, shape).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(flag, fontSize = 30.sp)
        Column(Modifier.padding(start = 14.dp).weight(1f)) {
            Text(name, color = XColors.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = XColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
        Text("›", color = XColors.TextDim, fontSize = 22.sp)
    }
}

// ------------------------------------------------------------------------------ Coordonnées

private const val PRIVACY_URL = "https://missatv.pages.dev/confidentialite.html"
private const val PHONE_PAGE = "https://missatv.pages.dev/contact-appareil?code="

/** Première ouverture (et 2 rappels au plus) : « Restons en contact » en plein écran (section 20.3). */
@Composable
fun ContactScreen(onDone: () -> Unit, onLater: () -> Unit) {
    BackHandler(onBack = onLater)
    Box(Modifier.fillMaxSize().background(XColors.Background), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 1000.dp).verticalScroll(rememberScrollState()).padding(32.dp)) {
            Logo(height = 40, modifier = Modifier.padding(bottom = 12.dp))
            ContactForm(onDone, onLater)
        }
    }
}

/**
 * Formulaire WhatsApp / e-mail, consentement obligatoire, Valider / Plus tard. Sur TV, un QR
 * code ouvre la saisie sur le téléphone ; l'écran se valide tout seul quand le serveur l'a reçue.
 */
@Composable
fun ContactForm(onDone: () -> Unit, onLater: (() -> Unit)?) {
    val context = LocalContext.current
    val tv = remember { isTv(context) }
    val scope = rememberCoroutineScope()
    var whatsapp by remember { mutableStateOf(true) }
    var country by remember { mutableStateOf(Contact.defaultCountry(context)) }
    var countryOpen by remember { mutableStateOf(false) }
    var number by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var consent by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val validate = remember { FocusRequester() }
    val lang = if (AppCompatDelegate.getApplicationLocales().toLanguageTags().startsWith("en")) "en" else "fr"
    val snap by Licence.snapshot
    val code = snap?.code?.takeIf { it.isNotBlank() }

    val badPhone = stringResource(R.string.contact_bad_phone, country.digits.last.toString())
    val badEmail = stringResource(R.string.contact_bad_email)
    val needConsent = stringResource(R.string.contact_need_consent)
    val okText = stringResource(R.string.contact_saved_ok)
    val laterText = stringResource(R.string.contact_saved_later)
    val tooMany = stringResource(R.string.contact_too_many)

    // TV : saisie sur le téléphone via le QR code ; on regarde toutes les 5 s si elle est arrivée.
    if (tv && code != null) LaunchedEffect(code) {
        while (true) {
            delay(5_000)
            Contact.receivedFromPhone(context)?.let { type ->
                Contact.done(type, context.getString(R.string.contact_via_phone)); onDone(); return@LaunchedEffect
            }
        }
    }

    fun submit() {
        if (!consent) { message = needConsent; return }
        val value = if (whatsapp) Contact.phone(country, number) else Contact.email(email)
        if (value == null) { message = if (whatsapp) badPhone else badEmail; return }
        busy = true
        scope.launch {
            val r = Contact.save(context, if (whatsapp) "whatsapp" else "email", value, if (whatsapp) country.iso else null, lang)
            busy = false
            when (r) {
                Contact.Result.OK -> { message = okText; delay(900); onDone() }
                Contact.Result.LATER -> { message = laterText; delay(1_800); onDone() }
                Contact.Result.INVALID -> message = if (whatsapp) badPhone else badEmail
                Contact.Result.TOO_MANY -> message = tooMany
            }
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.contact_title), color = XColors.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.contact_text), color = XColors.TextDim, fontSize = 15.sp)
            Row {
                TextTab(stringResource(R.string.contact_whatsapp), whatsapp) { whatsapp = true; message = null }
                TextTab(stringResource(R.string.contact_email), !whatsapp) { whatsapp = false; message = null }
            }
            if (whatsapp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SelectLink(stringResource(R.string.contact_country), "${country.name} +${country.dial}") { countryOpen = true }
                    InputField(number, { t -> number = t.filter { it.isDigit() || it == ' ' }.take(16) }, stringResource(R.string.contact_number),
                        Modifier.weight(1f), onSubmit = ::submit)
                }
            } else {
                InputField(email, { email = it.take(254) }, stringResource(R.string.contact_email_hint), Modifier.fillMaxWidth(), onSubmit = ::submit)
            }
            // Case obligatoire pour envoyer.
            Row(
                Modifier.fillMaxWidth().focusCard(RoundedCornerShape(10.dp)) { consent = !consent; message = null }.padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (consent) "☑" else "☐", color = if (consent) XColors.Accent else XColors.TextDim, fontSize = 22.sp)
                Text(stringResource(R.string.contact_consent), color = XColors.Text, fontSize = 15.sp, modifier = Modifier.padding(start = 10.dp))
            }
            ActionLink(stringResource(R.string.contact_privacy) + " · missatv.pages.dev/confidentialite", dim = true,
                modifier = Modifier.focusProperties { down = validate }) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            message?.let { Text(it, color = if (it == okText || it == laterText) XColors.Positive else XColors.Error, fontSize = 14.sp) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                XButton(stringResource(if (busy) R.string.loading else R.string.contact_validate), modifier = Modifier.focusRequester(validate)) {
                    if (!busy) submit()
                }
                onLater?.let { ActionLink(stringResource(R.string.contact_later), dim = true, onClick = it) }
            }
        }
        if (tv && code != null) {
            Column(Modifier.width(240.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Spacer(Modifier.height(40.dp))
                QrImage(PHONE_PAGE + code, 200.dp)
                Text(stringResource(R.string.contact_qr), color = XColors.TextDim, fontSize = 13.sp)
            }
        }
    }

    if (countryOpen) XDialog({ countryOpen = false }, width = 480.dp) {
        DialogTitle(stringResource(R.string.contact_country))
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(Contact.countries, key = { it.iso }) { c ->
                ChoiceRow("${c.name}  +${c.dial}", c == country) { country = c; countryOpen = false }
            }
        }
    }
}

/** Paramètres → Compte → Mes coordonnées : voir, modifier ou supprimer (droit de retrait). */
@Composable
fun ContactDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved by Contact.saved
    var editing by remember { mutableStateOf(saved == null) }
    var message by remember { mutableStateOf<String?>(null) }
    val deleted = stringResource(R.string.contact_deleted)
    val failed = stringResource(R.string.contact_delete_failed)
    XDialog(onClose, width = if (editing) 900.dp else 560.dp) {
        if (editing) {
            ContactForm(onDone = onClose, onLater = null)
        } else {
            DialogTitle(stringResource(R.string.set_contact))
            DialogText(saved ?: stringResource(R.string.set_contact_none))
            message?.let { DialogText(it, dim = true) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                XButton(stringResource(R.string.contact_edit)) { editing = true }
                XButton(stringResource(R.string.contact_delete), primary = false) {
                    scope.launch { message = if (Contact.delete(context)) deleted else failed }
                }
                XButton(stringResource(R.string.close), primary = false, onClick = onClose)
            }
        }
    }
}
