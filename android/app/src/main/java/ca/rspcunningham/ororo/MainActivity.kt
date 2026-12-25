package ca.rspcunningham.ororo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.Locale

val Ink = Color(0xFF090E18)
val Panel = Color(0xFF1A2637)
val Mint = Color(0xFF74F5D5)
val Muted = Color(0xFFABBDCF)
val White = Color.White
val Round = RoundedCornerShape(10.dp)
val Sky = Brush.linearGradient(listOf(Color(0xFF133142), Ink, Color(0xFF111429)))

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Ororo() }
    }
}

@Composable
fun Ororo(model: TvModel = viewModel()) {
    MaterialTheme(colorScheme = darkColorScheme(primary = Mint, background = Ink, surface = Panel)) {
        val holder = rememberSaveableStateHolder()
        val catalog = model.catalog
        val detail = model.selection
        val playing = model.playing
        val busy = model.busy
        Box(Modifier.fillMaxSize().background(Sky), contentAlignment = Alignment.Center) {
            when {
                busy != null -> {
                    BackHandler { model.cancel() }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Mint)
                        Spacer(Modifier.height(16.dp))
                        Text(busy, color = White)
                    }
                }
                catalog == null -> Login { model.connect(it) }
                playing != null -> key(playing) { PlayerScreen(model, playing) }
                detail != null -> {
                    BackHandler { model.selection = null }
                    holder.SaveableStateProvider("detail-" + detail.title.key) { Detail(model, detail) }
                }
                else -> holder.SaveableStateProvider("browse-" + model.email) { Browse(model, catalog) }
            }
            model.error?.let { message ->
                Choices(message, listOf("OK"), 0, { model.error = null }) { model.error = null }
            }
        }
    }
}

@Composable
fun Modifier.initialFocus(enabled: Boolean = true): Modifier {
    if (!enabled) return this
    val target = remember { FocusRequester() }
    LaunchedEffect(target) { target.requestFocus() }
    return focusRequester(target)
}

@Composable
fun Action(label: String, modifier: Modifier = Modifier, selected: Boolean = false,
           onClick: () -> Unit) {
    var focus by remember { mutableStateOf(false) }
    Box(modifier.focusProperties { canFocus = true }.onFocusChanged { focus = it.isFocused }.clip(Round)
        .background(if (focus) Mint else if (selected) Color(0xFF174641) else Panel)
        .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(label, color = if (focus) Ink else if (selected) Mint else White, fontSize = 14.sp,
            lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Choices(title: String, options: List<String>, selected: Int, close: () -> Unit, choose: (Int) -> Unit) {
    Dialog(onDismissRequest = close) {
        Column(Modifier.width(366.dp).clip(Round).background(Ink).padding(22.dp)) {
            Text(title, fontSize = 19.sp, lineHeight = 25.sp, color = White, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            val active = selected.coerceAtLeast(0)
            LazyColumn(state = rememberLazyListState(active), modifier = Modifier.heightIn(max = 280.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(options) { i, name ->
                    Action(name, Modifier.fillMaxWidth().initialFocus(i == active), i == selected) { choose(i) }
                }
            }
        }
    }
}

@Composable
fun Brand() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(22.dp)) {
            drawCircle(Mint)
            val path = androidx.compose.ui.graphics.Path()
            path.moveTo(size.width * .4f, size.height * .26f)
            path.lineTo(size.width * .76f, size.height * .5f)
            path.lineTo(size.width * .4f, size.height * .74f)
            path.close()
            drawPath(path, Ink)
        }
        Text(" Ororo", fontSize = 24.sp, color = White, letterSpacing = (-1).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun Login(connect: (Account) -> Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var missing by remember { mutableStateOf(false) }
    val second = remember { FocusRequester() }
    val submit = {
        missing = email.isBlank() || password.isEmpty()
        if (!missing) connect(Account(email.trim(), password))
    }
    Box(Modifier.fillMaxSize().background(Sky).verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
        Row(Modifier.fillMaxWidth().heightIn(min = 500.dp).padding(horizontal = 72.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(50.dp)) {
            Column(Modifier.weight(1f)) {
                Brand()
                Spacer(Modifier.height(24.dp))
                Text("One screen.\nTwo languages.", color = White, fontWeight = FontWeight.Bold,
                    fontSize = 38.sp, lineHeight = 44.sp, letterSpacing = (-1).sp)
                Spacer(Modifier.height(12.dp))
                Text("Watch with two subtitle tracks at once.\nChoose your languages in Settings or during playback.",
                    color = Muted, fontSize = 16.sp, lineHeight = 23.sp)
            }
            Column(Modifier.width(344.dp).padding(vertical = 26.dp).clip(Round).background(Ink.copy(.78f)).padding(26.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Sign in to Ororo", color = White, fontWeight = FontWeight.Bold, fontSize = 23.sp)
                Text("Use your ororo.tv account.", color = Muted, fontSize = 14.sp)
                OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth().initialFocus(),
                    label = { Text("Email") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { second.requestFocus() }))
                OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth().focusRequester(second),
                    label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }))
                if (missing) Text("Enter your email and password.", color = Color(0xFFFFB38A))
                Action("Sign in", Modifier.fillMaxWidth(), selected = true) { submit() }
            }
        }
    }
}

fun languageName(code: String) = if (code.isEmpty()) "Off" else Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).ifBlank { code }

@Composable
fun LanguageMenu(model: TvModel, first: Boolean, codes: List<String>, close: () -> Unit) {
    val options = (listOf("") + codes).distinct()
    Choices(if (first) "Main subtitles" else "Second subtitles", options.map(::languageName),
        options.indexOf(if (first) model.primary else model.secondary), close) {
        model.language(first, options[it])
        close()
    }
}

@Composable
fun Settings(model: TvModel) {
    var prompt by remember { mutableStateOf("") }
    Column(Modifier.padding(horizontal = 40.dp, vertical = 8.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Settings", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = White)
        Text("The second language appears above the main subtitles when available.", color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Action("Main   ·   " + languageName(model.primary)) { prompt = "main" }
            Action("Second   ·   " + languageName(model.secondary)) { prompt = "second" }
        }
        Spacer(Modifier.height(12.dp))
        Text(model.email.orEmpty(), color = White, fontWeight = FontWeight.Bold)
        Text("Your history and My List are saved on this TV.", color = Muted)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Action("Refresh catalog") { model.refresh() }
            Action("Clear watch history") { prompt = "Clear your watch history on this TV?" }
            Action("Sign out") { prompt = "Sign out of Ororo?" }
        }
    }
    when (prompt) {
        "" -> Unit
        "main", "second" -> LanguageMenu(model, prompt == "main",
            "en ru es it pl pt tr de fr cs uk nl el ro".split(" ")) { prompt = "" }
        else -> Choices(prompt, listOf("Cancel", "Confirm"), 0, { prompt = "" }) {
            if (it == 1) { if (prompt.startsWith("Clear")) model.clear() else model.signOut() }
            prompt = ""
        }
    }
}
