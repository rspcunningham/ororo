package ca.rspcunningham.ororo

import android.os.Handler
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*
import kotlinx.coroutines.android.asCoroutineDispatcher
import java.util.Locale

private fun clock(ms: Long): String {
    val t = ms.coerceAtLeast(0) / 1000
    return if (t < 3600) String.format(Locale.ROOT, "%d:%02d", t / 60, t % 60)
    else String.format(Locale.ROOT, "%d:%02d:%02d", t / 3600, t / 60 % 60, t % 60)
}

@Composable
private fun currentTrack(client: OroroApi, tracks: List<Track>, lang: String): Captions? {
    val context = LocalContext.current
    val track = tracks.find { it.lang == lang }
    val captions by produceState<Captions?>(null, track) {
        value = null
        if (track != null) {
            try { value = withContext(Dispatchers.IO) { client.subtitles(track) } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                Toast.makeText(context, "Couldn’t load " + languageName(lang) + " subtitles", Toast.LENGTH_SHORT).show()
            }
        }
    }
    return captions
}

@Composable
private fun Caption(text: String, secondary: Boolean) {
    if (text.isNotBlank()) {
        Text(text, modifier = Modifier.background(Color.Black.copy(.76f)).padding(horizontal = 8.dp, vertical = 2.dp),
            textAlign = TextAlign.Center, color = if (secondary) Mint else White, fontWeight = FontWeight.SemiBold,
            fontSize = if (secondary) 19.sp else 22.sp, lineHeight = if (secondary) 23.sp else 26.sp)
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun PlayerScreen(model: TvModel, item: Playing) {
    val context = LocalContext.current
    val client = model.api
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(AudioAttributes.DEFAULT, true)
            setHandleAudioBecomingNoisy(true)
        }
    }
    val playbackThread = remember(player) {
        Handler(player.applicationLooper).asCoroutineDispatcher().immediate
    }
    var tracks by remember { mutableStateOf(emptyList<Track>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var position by remember { mutableLongStateOf(item.startMs) }
    var duration by remember { mutableLongStateOf(0L) }
    var paused by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf<Boolean?>(null) }
    var resumeAfterMenu by remember { mutableStateOf(false) }
    var controls by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    val primary = currentTrack(client, tracks, model.primary)
    val secondary = currentTrack(client, tracks, model.secondary)
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current

    fun save() {
        if (player.duration > 0 && player.currentPosition > 0)
            model.record(item, player.currentPosition, player.duration)
    }
    fun leave() { save(); model.playing = null }
    BackHandler { leave() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        resumeAfterMenu = false
        player.pause()
        save()
    }
    DisposableEffect(player) {
        val events = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { paused = !playWhenReady }
            override fun onPlayerError(e: PlaybackException) {
                error = "Playback stopped. Retry to request a new stream from Ororo."
            }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
                if (state == Player.STATE_ENDED) {
                    val total = player.duration.coerceAtLeast(1L)
                    model.record(item, total, total)
                    val next = item.next
                    if (next != null) model.play(item.selection, next, true) else model.playing = null
                }
            }
        }
        player.addListener(events)
        onDispose {
            if (player.playbackState != Player.STATE_ENDED) save()
            player.removeListener(events)
            player.release()
        }
    }
    LaunchedEffect(retry) {
        error = null
        buffering = true
        try {
            val stream = withContext(Dispatchers.IO) { client.playback(item) }
            // Media3 requires all player calls on its application looper, including after a network request.
            withContext(playbackThread) {
                tracks = stream.subtitles.orEmpty()
                player.setMediaItem(MediaItem.Builder().setUri(stream.url!!)
                    .setMimeType(MimeTypes.APPLICATION_M3U8).build(), position)
                player.prepare()
                player.playWhenReady = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && menu == null
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.explain() }
    }
    LaunchedEffect(player) {
        var last = 0L
        while (isActive) {
            if (player.duration > 0) {
                duration = player.duration
                position = player.currentPosition
                if (kotlin.math.abs(position - last) >= 10_000) { save(); last = position }
            }
            delay(125)
        }
    }
    LaunchedEffect(interaction, paused, buffering) {
        controls = true
        if (!paused && !buffering) { delay(3800); controls = false }
    }
    fun seek(by: Long) {
        if (duration > 0) player.seekTo((player.currentPosition + by).coerceIn(0L, duration))
    }
    fun handle(event: KeyEvent): Boolean {
        val key = event.keyCode
        if (event.action != KeyEvent.ACTION_DOWN) return false
        if (event.repeatCount > 0 && key !in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT))
            return false
        when (key) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ->
                if (player.playWhenReady) player.pause() else player.play()
            KeyEvent.KEYCODE_MEDIA_PLAY -> player.play()
            KeyEvent.KEYCODE_MEDIA_PAUSE -> player.pause()
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> seek(-10_000)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> seek(10_000)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CAPTIONS -> {
                resumeAfterMenu = player.playWhenReady
                player.pause()
                menu = key != KeyEvent.KEYCODE_DPAD_DOWN
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> item.next?.let { model.play(item.selection, it, true) }
            else -> return false
        }
        interaction++
        return true
    }

    Box(Modifier.fillMaxSize().background(Color.Black).initialFocus()
        .onPreviewKeyEvent { handle(it.nativeKeyEvent) }.focusable(), contentAlignment = Alignment.Center) {
        AndroidView(factory = { ctx -> PlayerView(ctx).apply {
            useController = false
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            this.player = player
        } }, modifier = Modifier.fillMaxSize(), update = { it.keepScreenOn = !paused && error == null })
        if (buffering && error == null) CircularProgressIndicator(color = Mint)
        if (controls) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(
                listOf(Color.Transparent, Color.Black.copy(.95f)))).padding(38.dp, 18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(listOfNotNull(item.selection.title.name, item.episode?.label).joinToString("   ·   "),
                    color = White, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1)
                LinearProgressIndicator(progress = { if (duration > 0) position.toFloat() / duration else 0f },
                    modifier = Modifier.fillMaxWidth(), color = Mint, trackColor = Panel)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(clock(position) + "  /  " + clock(duration), color = White, fontSize = 13.sp)
                    Text("OK  ${if (paused) "Play" else "Pause"}      ← →  10s      ↑  Main subtitles      ↓  Second subtitles",
                        color = White, fontSize = 13.sp)
                }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = if (controls) 112.dp else 25.dp)
            .fillMaxWidth(.86f), horizontalAlignment = Alignment.CenterHorizontally) {
            Caption(secondary?.at(position).orEmpty(), true)
            Caption(primary?.at(position).orEmpty(), false)
        }
        menu?.let { first ->
            LanguageMenu(model, first, tracks.map { it.lang }) {
                menu = null
                if (resumeAfterMenu) player.play()
                interaction++
            }
        }
        error?.let { message ->
            Choices(message, listOf("Retry", "Go back"), 0, { leave() }) {
                if (it == 0) retry++ else leave()
            }
        }
    }
}
