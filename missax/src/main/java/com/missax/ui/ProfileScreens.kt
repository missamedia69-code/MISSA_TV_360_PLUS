package com.missax.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.missax.R
import com.missax.core.Prefs
import com.missax.core.Profile
import com.missax.core.Profiles
import com.missax.core.universe.XUniverse

@Composable
fun Avatar(p: Profile, size: Int, selected: Boolean = false, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size.dp).background(Color(p.color), CircleShape)
            .border(if (selected) 3.dp else 0.dp, if (selected) XColors.Accent else Color.Transparent, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(p.avatar, fontSize = (size * 0.48f).sp)
        if (p.kids) Text("🧸", fontSize = (size * 0.22f).sp, modifier = Modifier.align(Alignment.BottomEnd))
    }
}

/** « Qui regarde ? » : au démarrage (plusieurs profils) et pour changer de profil. */
@Composable
fun ProfileChooser() {
    var editing by remember { mutableStateOf<Profile?>(null) }
    var manage by remember { mutableStateOf(false) }
    BackHandler { Profiles.choosing = false }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val viewport = LocalConfiguration.current.screenWidthDp
    val cardWidth = when {
        viewport >= 1200 -> 176.dp
        viewport >= 600 -> 148.dp
        else -> 120.dp
    }
    val avatarSize = if (viewport >= 600) 112 else 88
    val side = if (viewport >= 600) 40.dp else 20.dp
    Column(
        Modifier.fillMaxSize().background(XColors.Background).padding(horizontal = side, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
    ) {
        Logo(height = if (viewport >= 600) 56 else 44)
        Text(stringResource(if (manage) R.string.profiles_manage else R.string.profiles_who), color = XColors.Text, fontSize = if (viewport >= 600) 28.sp else 24.sp, fontWeight = FontWeight.Bold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(if (viewport >= 600) 28.dp else 16.dp), contentPadding = PaddingValues(8.dp)) {
            items(Profiles.list, key = { it.id }) { p ->
                Column(
                    Modifier.width(cardWidth).then(if (p.id == Profiles.current.id) Modifier.focusRequester(first) else Modifier)
                        .focusCard(RoundedCornerShape(16.dp)) {
                            if (manage) editing = p
                            else openProfile(p)
                        }.padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Avatar(p, avatarSize, p.id == Profiles.current.id)
                    Text((if (manage) "✎ " else "") + p.name, color = XColors.Text, fontSize = 16.sp, modifier = Modifier.padding(top = 8.dp), maxLines = 1)
                    if (p.pin != null) Text("🔒", fontSize = 12.sp)
                }
            }
            if (Profiles.list.size < Profiles.MAX) item {
                Column(
                    Modifier.width(cardWidth).focusCard(RoundedCornerShape(16.dp)) {
                        editing = Profile(-1, "", Profiles.avatars[Profiles.list.size % Profiles.avatars.size], Profiles.colors[Profiles.list.size % Profiles.colors.size])
                    }.padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(avatarSize.dp).background(XColors.SurfaceHigh, CircleShape), contentAlignment = Alignment.Center) {
                        Text("+", color = XColors.Text, fontSize = 40.sp)
                    }
                    Text(stringResource(R.string.profiles_add), color = XColors.TextDim, fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            XButton(stringResource(if (manage) R.string.done else R.string.profiles_manage), primary = false) {
                if (manage || !Profiles.kidsMode) manage = !manage else Nav.parental { manage = true }
            }
        }
    }
    editing?.let { p -> ProfileEditor(p) { editing = null } }
}

private fun openProfile(p: Profile) {
    val enter = {
        Profiles.select(p)
        Nav.reset()
    }
    if (p.pin != null && p.id != Profiles.current.id) Nav.pinRequest = Nav.PinRequest(R.string.pin_profile, p.pin, enter)
    else enter()
}

@Composable
private fun ProfileEditor(start: Profile, onClose: () -> Unit) {
    var p by remember { mutableStateOf(start) }
    var setPin by remember { mutableStateOf(false) }
    var setParental by remember { mutableStateOf(false) }
    val save = {
        val saved = Profiles.upsert(p.copy(name = p.name.trim().ifEmpty { "Profil" }))
        if (saved.id == Profiles.current.id) Nav.reset()
        onClose()
    }
    TvDialog(onDismissRequest = onClose) {
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 600.dp).background(XColors.Surface, RoundedCornerShape(16.dp)),
            contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Avatar(p, 72)
                    Text(stringResource(if (start.id < 0) R.string.profiles_add else R.string.profiles_edit), color = XColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }
            item { InputField(p.name, { p = p.copy(name = it.take(20)) }, stringResource(R.string.profile_name), Modifier.fillMaxWidth()) }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(Profiles.avatars) { a ->
                        Box(Modifier.size(48.dp).focusCard(CircleShape) { p = p.copy(avatar = a) }
                            .background(if (p.avatar == a) XColors.Accent else XColors.SurfaceHigh, CircleShape), contentAlignment = Alignment.Center) {
                            Text(a, fontSize = 24.sp)
                        }
                    }
                }
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(Profiles.colors) { c ->
                        Box(Modifier.size(40.dp).focusCard(CircleShape) { p = p.copy(color = c) }.background(Color(c), CircleShape)
                            .border(if (p.color == c) 3.dp else 0.dp, Color.White, CircleShape))
                    }
                }
            }
            item {
                Toggle(stringResource(R.string.profile_kids), p.kids) { on ->
                    if (on && Profiles.parentalPin == null) setParental = true
                    p = p.copy(kids = on)
                }
            }
            item {
                Toggle(stringResource(R.string.profile_pin), p.pin != null) { on -> if (on) setPin = true else p = p.copy(pin = null) }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    XButton(stringResource(R.string.save)) { save() }
                    XButton(stringResource(R.string.cancel), primary = false, onClick = onClose)
                    if (start.id >= 0 && Profiles.list.size > 1) XButton(stringResource(R.string.delete), primary = false) {
                        Profiles.delete(start); Nav.reset(); onClose()
                    }
                }
            }
        }
    }
    if (setPin) NewPinDialog(R.string.profile_pin, { setPin = false }) { p = p.copy(pin = it); setPin = false }
    if (setParental) NewPinDialog(R.string.pin_parental_new, { setParental = false; p = p.copy(kids = false) }) {
        Profiles.parentalPin = it; setParental = false
    }
}

/** Pavé de 4 chiffres (télécommande : chiffres ou flèches + OK). */
@Composable
fun PinPad(title: String, error: String?, onDone: (String) -> Unit, onCancel: () -> Unit) {
    var code by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    fun type(d: String) {
        if (code.length >= 4) return
        code += d
        if (code.length == 4) { val c = code; code = ""; onDone(c) }
    }
    TvDialog(onDismissRequest = onCancel) {
        Column(
            Modifier.background(XColors.Surface, RoundedCornerShape(16.dp)).padding(24.dp)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val native = e.nativeKeyEvent.keyCode
                    val n = native - android.view.KeyEvent.KEYCODE_0
                    val n2 = native - android.view.KeyEvent.KEYCODE_NUMPAD_0
                    when {
                        n in 0..9 -> { type(n.toString()); true }
                        n2 in 0..9 -> { type(n2.toString()); true }
                        e.key == Key.Backspace || e.key == Key.Delete -> { code = code.dropLast(1); true }
                        else -> false
                    }
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, color = XColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(4) { i -> Box(Modifier.size(18.dp).background(if (i < code.length) XColors.Accent else XColors.SurfaceHigh, CircleShape)) }
            }
            error?.let { Text(it, color = XColors.Error, fontSize = 14.sp) }
            listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "✕")).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { k ->
                        RoundIcon(k, size = 56, modifier = if (k == "1") Modifier.focusRequester(first) else Modifier) {
                            when (k) {
                                "⌫" -> code = code.dropLast(1)
                                "✕" -> onCancel()
                                else -> type(k)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Demande de code en cours ([Nav.pinRequest]). */
@Composable
fun PinRequestDialog(req: Nav.PinRequest) {
    var error by remember(req) { mutableStateOf<String?>(null) }
    val wrong = stringResource(R.string.pin_wrong)
    PinPad(stringResource(req.title), error, onDone = { code ->
        if (code == req.pin) { Nav.pinRequest = null; req.onOk() } else error = wrong
    }, onCancel = { Nav.pinRequest = null })
}

/** Nouveau code : saisi deux fois. */
@Composable
fun NewPinDialog(title: Int, onCancel: () -> Unit, onSet: (String) -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var step by remember { mutableIntStateOf(0) }
    val mismatch = stringResource(R.string.pin_mismatch)
    var error by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.key(step) {
        PinPad(stringResource(if (first == null) title else R.string.pin_confirm), error, onDone = { code ->
            val f = first
            when {
                f == null -> { first = code; error = null; step++ }
                f == code -> onSet(code)
                else -> { first = null; error = mismatch; step++ }
            }
        }, onCancel = onCancel)
    }
}

/** Page Profil de la barre : profil en cours, changer, gérer, options. */
@Composable
fun ProfilePage() {
    var noAsk by remember { mutableStateOf(Profiles.noAsk) }
    var setParental by remember { mutableStateOf(false) }
    val p = Profiles.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Avatar(p, 80)
                Column {
                    Text(p.name, color = XColors.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(if (p.kids) R.string.profile_kids else R.string.profile_standard), color = XColors.TextDim, fontSize = 14.sp)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                XButton(stringResource(R.string.profiles_switch)) { if (Profiles.kidsMode) Nav.leaveKids() else Profiles.choosing = true }
                XButton(stringResource(R.string.nav_settings), primary = false) { Nav.go(Page.SETTINGS) }
            }
        }
        if (!Profiles.kidsMode) {
            item { Toggle(stringResource(R.string.profiles_no_ask), noAsk) { noAsk = it; Profiles.noAsk = it } }
            item {
                Toggle(stringResource(R.string.pin_parental_set), Profiles.parentalPin != null) { on ->
                    if (on) setParental = true else if (Profiles.list.none { it.kids }) Profiles.parentalPin = null
                }
            }
        }
    }
    if (setParental) NewPinDialog(R.string.pin_parental_new, { setParental = false }) { Profiles.parentalPin = it; setParental = false }
}

/** Première ouverture : accueil en 3 étapes (cahier des charges, section 3). */
@Composable
fun Onboarding(onDone: () -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    var saver by remember { mutableStateOf(Prefs.dataSaver) }
    val next = remember { FocusRequester() }
    LaunchedEffect(step) { runCatching { next.requestFocus() } }
    BackHandler(enabled = step > 0) { step-- }
    val compact = LocalConfiguration.current.screenWidthDp < 600
    Column(
        Modifier.fillMaxSize().background(XColors.Background)
            .padding(horizontal = if (compact) 20.dp else 48.dp, vertical = if (compact) 20.dp else 32.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 20.dp, Alignment.CenterVertically),
    ) {
        Logo(height = 56)
        Text(stringResource(listOf(R.string.onb_title_1, R.string.onb_title_2, R.string.onb_title_3)[step]),
            color = XColors.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        when (step) {
            0 -> {
                Text(stringResource(R.string.onb_text_1), color = XColors.TextDim, fontSize = 16.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(XUniverse.entries.filter { it != XUniverse.HOME }) { u ->
                        Column(Modifier.width(96.dp).background(XColors.Surface, RoundedCornerShape(12.dp)).padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            UniverseIcon(u, true, 36)
                            Text(stringResource(u.shortTitle), color = XColors.Text, fontSize = 12.sp, maxLines = 2, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
            1 -> {
                Text(stringResource(R.string.onb_text_2), color = XColors.TextDim, fontSize = 16.sp)
                Box(Modifier.fillMaxWidth().widthIn(max = 520.dp)) { Toggle(stringResource(R.string.settings_data_saver), saver) { saver = it; Prefs.dataSaver = it } }
                Text(stringResource(R.string.onb_saver_hint), color = XColors.TextDim, fontSize = 13.sp)
            }
            else -> Text(stringResource(R.string.onb_text_3), color = XColors.TextDim, fontSize = 16.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (step > 0) XButton(stringResource(R.string.back), primary = false) { step-- }
            XButton(stringResource(if (step < 2) R.string.onb_continue else R.string.onb_start), modifier = Modifier.focusRequester(next)) {
                if (step < 2) step++ else onDone()
            }
            if (step < 2) XButton(stringResource(R.string.onb_skip), primary = false, onClick = onDone)
        }
    }
}
