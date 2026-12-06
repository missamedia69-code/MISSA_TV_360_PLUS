package com.missax.ui

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.format.Formatter
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.LocaleListCompat
import com.missax.R
import com.missax.core.Prefs
import com.missax.core.Profiles
import com.missax.core.account.AdminLock
import com.missax.core.account.Licence
import com.missax.core.account.Updater
import com.missax.core.downloads.Downloads
import com.missax.core.plugins.Extensions
import com.missax.core.universe.XUniverse
import kotlinx.coroutines.launch
import java.io.File

private data class Option(val value: String, val label: String)

/** Dialogue de choix (une valeur parmi plusieurs). */
@Composable
private fun ChoiceDialog(title: String, options: List<Option>, selected: String, onClose: () -> Unit, onPick: (String) -> Unit) {
    XDialog(onClose) {
        DialogTitle(title)
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(options) { o ->
                val on = o.value == selected
                ChoiceRow(o.label, on, if (on || (options.none { it.value == selected } && o == options.first())) Modifier.focusRequester(first) else Modifier) {
                    onPick(o.value); onClose()
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) =
    Text(title, color = XColors.TextDim, fontSize = 13.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 22.dp, bottom = 5.dp))

/** Ligne de réglage : titre, valeur ou description, ouvre un choix. */
@Composable
private fun SettingRow(title: String, value: String? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().focusCard(shape, onClick = onClick).background(XColors.Surface, shape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = XColors.Text, fontSize = 16.sp, modifier = Modifier.weight(1f))
        value?.let {
            Text(
                it, color = XColors.TextDim, fontSize = 14.sp, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(0.7f),
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
            )
        }
        Text("  ›", color = XColors.TextDim, fontSize = 18.sp)
    }
}

private enum class Open { LANGUAGE, LIGHT, QUALITY, AUDIO, SUBS, SUB_STYLE, SEEK, PIN_CHECK, PIN_NEW, ADMIN, ACCENT, FOLDER, PARALLEL, SUBSCRIPTION, SUPPORT, LEGAL, LICENSES, CONTACT }

/** Paramètres : un seul écran, par sections (cahier des charges, section 13). */
@Composable
fun SettingsPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<Open?>(null) }
    var tick by remember { mutableIntStateOf(0) } // relit les valeurs après un choix
    tick.hashCode()
    val auto = stringResource(R.string.set_auto)
    val on = stringResource(R.string.set_on)
    val off = stringResource(R.string.set_off)
    val source = stringResource(R.string.set_lang_source)
    val none = stringResource(R.string.set_sub_none)
    val langs = listOf("fr" to "Français", "en" to "English", "es" to "Español", "pt" to "Português", "ar" to "العربية", "de" to "Deutsch", "it" to "Italiano")
    val upToDate = stringResource(R.string.update_none)
    val dlItems by Downloads.items.collectAsState()
    val snap by Licence.snapshot
    val viewport = LocalConfiguration.current.screenWidthDp
    val sidePadding = if (viewport >= 1200) 40.dp else if (viewport >= 600) 32.dp else 20.dp

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.fillMaxWidth().widthIn(max = 960.dp),
            contentPadding = PaddingValues(horizontal = sidePadding, vertical = if (viewport >= 600) 30.dp else 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
        item { Column(Modifier.padding(bottom = 4.dp)) { Text(stringResource(R.string.nav_settings), color = XColors.Text, fontSize = if (viewport >= 600) 30.sp else 25.sp, fontWeight = FontWeight.Bold); Text("Personnalisez votre expérience Missa X TV", color = XColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 5.dp)) } }

        // Général
        item { Section(stringResource(R.string.set_general)) }
        item {
            val tags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
            SettingRow(stringResource(R.string.set_language), when {
                tags.startsWith("fr") -> "Français"; tags.startsWith("en") -> "English"; else -> stringResource(R.string.set_language_system)
            }) { open = Open.LANGUAGE }
        }
        item { Toggle(stringResource(R.string.settings_amoled), Prefs.amoled) { Prefs.amoled = it } }
        item { SettingRow(stringResource(R.string.set_accent), stringResource(AccentColor.current.label)) { open = Open.ACCENT } }
        item { Toggle(stringResource(R.string.set_xmas_icon), com.missax.core.brand.Brand.xmasIcon) { com.missax.core.brand.Brand.xmasIcon = it; tick++ } }
        item { Toggle(stringResource(R.string.settings_data_saver), Prefs.dataSaver) { Prefs.dataSaver = it } }
        item { SettingRow(stringResource(R.string.set_light), when (Prefs.lightMode) { "on" -> on; "off" -> off; else -> auto }) { open = Open.LIGHT } }

        // Lecteur
        item { Section(stringResource(R.string.set_player)) }
        item { SettingRow(stringResource(R.string.set_quality), PlayerPrefs.maxHeight.takeIf { it > 0 }?.let { "${it}p" } ?: auto) { open = Open.QUALITY } }
        item { SettingRow(stringResource(R.string.set_audio_lang), langs.firstOrNull { it.first == PlayerPrefs.audioLang }?.second ?: source) { open = Open.AUDIO } }
        item { SettingRow(stringResource(R.string.set_sub_lang), langs.firstOrNull { it.first == PlayerPrefs.subLang }?.second ?: none) { open = Open.SUBS } }
        item { SettingRow(stringResource(R.string.set_sub_style)) { open = Open.SUB_STYLE } }
        item { SettingRow(stringResource(R.string.set_seek), "${PlayerPrefs.seekMs / 1000} s") { open = Open.SEEK } }
        item { Toggle(stringResource(R.string.set_auto_next), PlayerPrefs.autoNext) { PlayerPrefs.autoNext = it; tick++ } }
        item { Toggle(stringResource(R.string.set_external), PlayerPrefs.external) { PlayerPrefs.external = it; tick++ } }

        // Contrôle parental
        item { Section(stringResource(R.string.set_parental)) }
        item {
            SettingRow(stringResource(R.string.set_parental_pin), stringResource(if (Profiles.parentalPin != null) R.string.set_pin_set else R.string.set_pin_unset)) {
                if (Profiles.parentalPin != null) Nav.parental { open = Open.PIN_NEW } else open = Open.PIN_NEW
            }
        }
        item { SettingRow(stringResource(R.string.set_profiles)) { Nav.go(Page.PROFILE) } }

        // Extensions (code administrateur)
        item { Section(stringResource(R.string.set_extensions)) }
        item {
            SettingRow("🔒  " + stringResource(R.string.set_extensions_manage), stringResource(R.string.set_extensions_desc)) {
                if (AdminLock.unlocked) Nav.open(Screen.Extensions) else open = Open.ADMIN
            }
        }

        // Téléchargements
        item { Section(stringResource(R.string.set_downloads)) }
        item {
            val folders = remember(tick) { Downloads.folders(context) }
            val current = Downloads.folder(context).absolutePath
            val f = folders.firstOrNull { it.path == current }
            SettingRow(stringResource(R.string.set_dl_folder), f?.let { folderLabel(context, it) } ?: current) { open = Open.FOLDER }
        }
        item { SettingRow(stringResource(R.string.set_dl_parallel), Downloads.parallel.toString()) { open = Open.PARALLEL } }

        // Compte
        item { Section(stringResource(R.string.set_account)) }
        item { SettingRow(stringResource(R.string.sub_title)) { open = Open.SUBSCRIPTION } }
        item { SettingRow(stringResource(R.string.set_contact), com.missax.core.account.Contact.saved.value ?: stringResource(R.string.set_contact_none)) { open = Open.CONTACT } }
        item {
            val code = snap?.code?.takeIf { it.isNotBlank() }
            SettingRow(stringResource(R.string.set_device_code), code ?: "—") { code?.let { copyText(context, it) } }
        }

        // Aide, à propos
        item { Section(stringResource(R.string.support_title)) }
        item { SettingRow(stringResource(R.string.support_title)) { open = Open.SUPPORT } }
        item { Section(stringResource(R.string.set_about)) }
        item { FullLogo(Modifier.padding(vertical = 8.dp), height = 56) }
        item { SettingRow(stringResource(R.string.set_version), appVersion) {} }
        item {
            SettingRow(stringResource(R.string.update_check)) {
                scope.launch {
                    if (Updater.check(context, force = true) == null) Toast.makeText(context, upToDate, Toast.LENGTH_SHORT).show()
                }
            }
        }
        item { SettingRow(stringResource(R.string.set_legal)) { open = Open.LEGAL } }
        item { SettingRow(stringResource(R.string.set_licenses)) { open = Open.LICENSES } }
        }
    }

    val close: () -> Unit = { open = null; tick++ }
    when (open) {
        Open.LANGUAGE -> ChoiceDialog(
            stringResource(R.string.set_language),
            listOf(Option("", stringResource(R.string.set_language_system)), Option("fr", "Français"), Option("en", "English")),
            AppCompatDelegate.getApplicationLocales().toLanguageTags().take(2), close,
        ) { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(it)) }
        Open.LIGHT -> ChoiceDialog(
            stringResource(R.string.set_light) + " — " + stringResource(R.string.set_light_desc),
            listOf(Option("auto", auto), Option("on", on), Option("off", off)), Prefs.lightMode, close,
        ) { Prefs.lightMode = it }
        Open.QUALITY -> ChoiceDialog(
            stringResource(R.string.set_quality),
            listOf(Option("0", auto), Option("2160", "2160p (4K)"), Option("1080", "1080p"), Option("720", "720p"), Option("480", "480p")),
            PlayerPrefs.maxHeight.toString(), close,
        ) { PlayerPrefs.maxHeight = it.toInt() }
        Open.AUDIO -> ChoiceDialog(
            stringResource(R.string.set_audio_lang), listOf(Option("", source)) + langs.map { Option(it.first, it.second) },
            PlayerPrefs.audioLang, close,
        ) { PlayerPrefs.audioLang = it }
        Open.SUBS -> ChoiceDialog(
            stringResource(R.string.set_sub_lang), listOf(Option("", none)) + langs.map { Option(it.first, it.second) },
            PlayerPrefs.subLang, close,
        ) { PlayerPrefs.subLang = it }
        Open.SUB_STYLE -> XDialog(close) {
            DialogTitle(stringResource(R.string.set_sub_style))
            SubtitleStyle(null)
            XButton(stringResource(R.string.done), primary = false, onClick = close)
        }
        Open.SEEK -> ChoiceDialog(
            stringResource(R.string.set_seek), listOf(5, 10, 15, 30).map { Option((it * 1000).toString(), "$it s") },
            PlayerPrefs.seekMs.toString(), close,
        ) { PlayerPrefs.seekMs = it.toLong() }
        Open.PIN_NEW -> NewPinDialog(R.string.pin_parental_new, close) { Profiles.parentalPin = it; close() }
        Open.ACCENT -> AccentDialog(close)
        Open.ADMIN -> AdminCodeDialog(close) { open = null; Nav.open(Screen.Extensions) }
        Open.FOLDER -> {
            val busy = stringResource(R.string.set_dl_folder_busy)
            ChoiceDialog(
                stringResource(R.string.set_dl_folder),
                Downloads.folders(context).map { Option(it.path, folderLabel(context, it)) },
                Downloads.folder(context).absolutePath, close,
            ) { path ->
                if (path != Downloads.folder(context).absolutePath && !Downloads.setFolder(context, path)) {
                    Toast.makeText(context, busy, Toast.LENGTH_LONG).show()
                }
            }
        }
        Open.PARALLEL -> ChoiceDialog(
            stringResource(R.string.set_dl_parallel), listOf(1, 2, 3).map { Option(it.toString(), it.toString()) },
            Downloads.parallel.toString(), close,
        ) { Downloads.parallel = it.toInt() }
        Open.SUBSCRIPTION -> SubscriptionDialog(onClose = close)
        Open.CONTACT -> ContactDialog(onClose = close)
        Open.SUPPORT -> SupportDialog(close)
        Open.LEGAL -> TextDialog(stringResource(R.string.set_legal), stringResource(R.string.legal_text), close)
        Open.LICENSES -> TextDialog(stringResource(R.string.set_licenses), stringResource(R.string.licenses_text), close)
        Open.PIN_CHECK, null -> {}
    }
    dlItems.size.hashCode()
}

/** Couleur du thème : six choix avec leur pastille d'aperçu, appliqués tout de suite. */
@Composable
private fun AccentDialog(onClose: () -> Unit) {
    XDialog(onClose, width = 520.dp) {
        DialogTitle(stringResource(R.string.set_accent))
        DialogText(stringResource(R.string.set_accent_desc), dim = true)
        AccentColor.entries.forEach { a ->
            val selected = a == AccentColor.current
            Row(
                Modifier.fillMaxWidth().focusCard(RoundedCornerShape(10.dp)) { AccentColor.set(a) }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(Modifier.size(24.dp).background(a.color, CircleShape), contentAlignment = Alignment.Center) {
                    if (selected) Text("✓", color = a.on, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                Text(stringResource(a.label), color = XColors.Text, fontSize = 16.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
            }
        }
        XButton(stringResource(R.string.done), onClick = onClose)
    }
}

@Composable
private fun folderLabel(context: Context, f: Downloads.Folder) =
    stringResource(if (f.removable) R.string.set_dl_sd else R.string.set_dl_internal, Formatter.formatShortFileSize(context, f.free))

/** Écrit la configuration dans le dossier Téléchargements de l'appareil ; renvoie l'emplacement. */
fun exportExtensionsConfig(context: Context, json: String): String? = runCatching {
    val name = "missa_extensions_config_" + java.text.SimpleDateFormat("yyyy_MM_dd_HH_mm", java.util.Locale.ROOT).format(java.util.Date()) + ".json"
    if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/json")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) } ?: return null
        Environment.DIRECTORY_DOWNLOADS + "/" + name
    } else {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
        File(dir.apply { mkdirs() }, name).apply { writeText(json) }.absolutePath
    }
}.getOrNull()
