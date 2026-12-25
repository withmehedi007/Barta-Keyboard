package com.barta.keyboard.panel

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import com.barta.keyboard.R
import com.barta.keyboard.ai.AiException
import com.barta.keyboard.ai.AiPrompts
import com.barta.keyboard.ai.AiProvider
import com.barta.keyboard.ai.AiResult
import com.barta.keyboard.ai.AiRunner
import com.barta.keyboard.ai.AiSettings
import com.barta.keyboard.ai.AudioRecorder
import com.barta.keyboard.ai.BanglishCheck
import com.barta.keyboard.ai.LiveTranscript
import com.barta.keyboard.ai.PhoneSpeech
import com.barta.keyboard.ai.RefineAction
import com.barta.keyboard.ai.Reply
import com.barta.keyboard.ai.SecureStore
import com.barta.keyboard.ai.VietnameseCheck
import com.barta.keyboard.ai.VoiceStats
import com.barta.keyboard.ai.VoiceEngine
import com.barta.keyboard.ai.VoiceMode
import android.speech.SpeechRecognizer
import android.util.Log
import com.barta.keyboard.keyboard.KeyboardTheme

/**
 * Voice typing. Opening the panel starts listening at once in the chosen mode (বাংলা / BN = Banglish / EN / VI).
 * Two ways to turn speech into text ([VoiceEngine], a setting):
 * - PHONE (default, fast): the phone's own speech recognition writes the words live
 *   ([PhoneSpeech]); Stop sends only that text to the AI, which fixes it and applies the mode
 *   and any spoken instruction.
 * - AI_AUDIO: while the user speaks, the audio streams to Gemini's live transcription
 *   ([LiveTranscript]); Stop sends that text to the AI like the phone path. If streaming fails,
 *   the whole recording goes to the AI instead (slower, but nothing is lost).
 * Then:
 * - বাংলা, BN and EN: inserted straight away (Undo can take it back). A reply that should be
 *   Banglish and is not is asked for once more ([BanglishCheck]).
 * - VI: preview first, with the AI's literal Vietnamese → English under it.
 * - Listen: always records audio for the AI (a client's voice message from the speaker, in any
 *   language); shows the transcript and its Bangla meaning, each with a Copy button.
 *
 * Fail-safe: a finished recording or transcript is kept until its text is in. If the AI call
 * fails it can be sent again or its words can go in as they were heard ([insertHeard]), and if
 * the keyboard closed mid-way, the next open offers both.
 */
@SuppressLint("ViewConstructor")
class VoicePanelView(
    context: Context,
    private val theme: KeyboardTheme,
    private val actions: PanelActions,
) : FrameLayout(context) {

    private val ui = AiUi(context, theme, actions)
    private val settings = AiSettings.get(context)
    private val recorder = AudioRecorder(context)
    private val handler = Handler(Looper.getMainLooper())
    private var job: AiRunner.Job? = null
    private var listening = false
    private var startedAt = 0L

    /** Set while the phone's speech recognition is listening. */
    private var speech: PhoneSpeech? = null
    private var speechLevel = 0

    /** Set while the audio streams to the live transcription (AI_AUDIO, not Listen). */
    private var live: LiveTranscript? = null
    private val pendingText: java.io.File get() = java.io.File(context.cacheDir, "barta_pending.txt")

    private val modeChips = mutableMapOf<VoiceMode, android.widget.TextView>()
    private val listenChip: android.widget.TextView
    private val body = FrameLayout(context)

    private val ticker = object : Runnable {
        override fun run() {
            if (!recorder.isRecording && speech == null) return
            updateRecording()
            handler.postDelayed(this, 120L)
        }
    }

    // Recording state views, kept to update the timer and level.
    private var timerText: android.widget.TextView? = null
    private var levelBar: View? = null
    private var levelTrack: FrameLayout? = null
    private var liveText: android.widget.TextView? = null

    init {
        setBackgroundColor(theme.background)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8))
        }
        val top = ui.row(Gravity.CENTER_VERTICAL)
        VoiceMode.entries.forEach { m ->
            val chip = ui.chip(m.label) { chooseMode(m) }
            modeChips[m] = chip
            top.addView(chip)
            top.addView(ui.gapH(6))
        }
        top.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        listenChip = ui.chip(context.getString(R.string.voice_listen)) { toggleListen() }
        top.addView(listenChip)
        column.addView(top)
        column.addView(body, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = ui.dp(8) })
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        styleChips()
    }

    /** Called each time the mic button opens the panel. */
    fun open() {
        listening = false
        styleChips()
        if (recorder.waiting() != null || waitingText() != null) showPending() else start()
    }

    /** Called when the panel closes or the keyboard hides: stop without sending. */
    fun stopAll(keepRecording: Boolean = true) {
        handler.removeCallbacks(ticker)
        if (recorder.isRecording) {
            // The keyboard closed while recording: keep a real recording for the next open.
            val long = SystemClock.uptimeMillis() - startedAt > 2_000
            if (keepRecording && long && recorder.stop()) recorder.keep() else recorder.cancel()
        }
        speech?.let { s ->
            // Same for the phone path: keep what was heard so far.
            if (keepRecording && s.text.isNotBlank()) keepText(s.text)
            s.cancel()
        }
        speech = null
        live?.close()
        live = null
        job?.cancel()
        job = null
    }

    private fun chooseMode(m: VoiceMode) {
        settings.voiceMode = m
        if (listening) {
            listening = false
            stopAll()
            styleChips()
            start()
        } else {
            styleChips()
        }
    }

    private fun toggleListen() {
        listening = !listening
        stopAll()
        styleChips()
        start()
    }

    private fun styleChips() {
        val mode = settings.voiceMode
        modeChips.forEach { (m, chip) -> ui.styleChip(chip, !listening && m == mode) }
        ui.styleChip(listenChip, listening)
    }

    // ------------------------------------------------------------ states

    private fun start() {
        stopAll()
        recorder.pending.delete() // a new recording replaces one that was never sent
        pendingText.delete()
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showError(context.getString(R.string.voice_need_mic), context.getString(R.string.voice_open_settings)) { actions.openSettings() }
            return
        }
        if (!listening && settings.voiceEngine == VoiceEngine.PHONE && PhoneSpeech.available(context)) {
            startPhone()
        } else {
            startAudio()
        }
    }

    private fun startPhone() {
        val s = PhoneSpeech(context, object : PhoneSpeech.Listener {
            override fun onText(text: String) {
                liveText?.let {
                    it.text = text
                    it.setTextColor(theme.label)
                }
            }

            override fun onLevel(level: Int) {
                speechLevel = level
            }

            override fun onDone(text: String, error: Int?) {
                val done = speech ?: return
                speech = null
                val wait = if (done.stopTappedAt > 0) SystemClock.uptimeMillis() - done.stopTappedAt else -1
                VoiceStats.log(context, "phone speech: ${(SystemClock.uptimeMillis() - startedAt) / 1000} s spoken, ${text.length} chars, last words ${wait} ms after Stop, error $error, pieces ${done.trace.joinToString(" ")}")
                handler.removeCallbacks(ticker)
                phoneDone(text, error)
            }
        })
        speech = s
        speechLevel = 0
        startedAt = SystemClock.uptimeMillis()
        try {
            s.start(PhoneSpeech.languageFor(settings.voiceMode))
        } catch (e: Exception) {
            Log.w(TAG, "phone speech could not start", e)
            speech = null
            s.cancel()
            phoneDone("", SpeechRecognizer.ERROR_CLIENT)
            return
        }
        showRecording()
        handler.post(ticker)
    }

    /** Records audio for the AI: the AI_AUDIO setting, Listen, or when the phone's recognition failed. */
    private fun startAudio() {
        stopAll(keepRecording = false)
        val appContext = context.applicationContext
        val key = SecureStore.get(appContext).get(SecureStore.Secret.GEMINI_KEY)
        // Dictation streams live; Listen (a voice from the speaker) sends the whole recording.
        val stream = if (!listening && key.isNotBlank()) LiveTranscript(key) else null
        recorder.onFrame = stream?.let { s -> { pcm: ByteArray -> s.send(pcm) } }
        try {
            recorder.start(forSpeech = !listening)
        } catch (e: Exception) {
            recorder.onFrame = null
            showError(context.getString(R.string.voice_mic_busy), context.getString(R.string.ai_try_again)) { start() }
            return
        }
        live = stream?.also { it.open() }
        // Open the connection for the text call now, while the user is still speaking.
        Thread({ runCatching { AiProvider.create(appContext).warmUp() } }, "barta-warmup").start()
        startedAt = SystemClock.uptimeMillis()
        showRecording()
        handler.post(ticker)
    }

    private fun showRecording() {
        val col = column()
        // On the phone path the words appear here live, in place of the hint (2 lines, newest
        // words kept), so the panel keeps its height and Stop stays on screen.
        val hint = ui.text(context.getString(if (listening) R.string.voice_hint_listen else R.string.voice_hint_speak), 14f, theme.hint).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.START
        }
        col.addView(hint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val timer = ui.text("0:00", 28f, theme.label, bold = true).apply { gravity = Gravity.CENTER }
        col.addView(timer, wrap().apply { topMargin = ui.dp(6) })
        val track = FrameLayout(context).apply { background = PanelUi.rounded(theme.key, ui.dp(3).toFloat()) }
        val bar = View(context).apply { background = PanelUi.rounded(theme.accent, ui.dp(3).toFloat()) }
        track.addView(bar, LayoutParams(0, LayoutParams.MATCH_PARENT))
        col.addView(track, LinearLayout.LayoutParams(ui.dp(180), ui.dp(6)).apply { topMargin = ui.dp(8) })

        val stop = ImageView(context).apply {
            setImageDrawable(PanelUi.icon(context, R.drawable.ic_stop, theme.background))
            scaleType = ImageView.ScaleType.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(theme.accent)
            }
            contentDescription = context.getString(R.string.voice_stop)
            setOnClickListener {
                actions.keyFeedback(it)
                finishRecording()
            }
        }
        // With two lines of words above, Cancel must still fit under it.
        col.addView(stop, LinearLayout.LayoutParams(ui.dp(56), ui.dp(56)).apply { topMargin = ui.dp(8) })
        col.addView(ui.button(context.getString(R.string.ai_cancel)) { cancel() }, wrap().apply { topMargin = ui.dp(6) })
        setBody(col)
        timerText = timer
        levelTrack = track
        levelBar = bar
        liveText = hint.takeIf { speech != null || live != null }
    }

    private fun updateRecording() {
        val secs = (SystemClock.uptimeMillis() - startedAt) / 1000
        timerText?.text = "%d:%02d".format(secs / 60, secs % 60)
        val track = levelTrack ?: return
        val bar = levelBar ?: return
        live?.textSoFar?.takeIf { it.isNotBlank() }?.let { words ->
            liveText?.let {
                it.text = words
                it.setTextColor(theme.label)
            }
        }
        val level = if (speech != null) speechLevel else recorder.level()
        val w = track.width * level / 100
        if (bar.layoutParams.width != w) {
            bar.layoutParams = bar.layoutParams.apply { width = w }
        }
        if (secs * 1000 >= AudioRecorder.MAX_DURATION_MS) finishRecording()
    }

    private fun finishRecording() {
        handler.removeCallbacks(ticker)
        speech?.let { s ->
            // The last piece arrives in a moment, then phoneDone() sends the text.
            showWorking(s.text)
            s.stop()
            return
        }
        val elapsed = SystemClock.uptimeMillis() - startedAt
        val stream = live
        live = null
        if (!recorder.stop()) {
            stream?.close()
            val message = if (elapsed < 1_500) R.string.voice_too_short else R.string.voice_no_audio
            showError(context.getString(message), context.getString(R.string.ai_try_again)) { start() }
            return
        }
        val file = recorder.keep()
        if (stream != null) sendLive(stream, file) else send(file, listening)
    }

    /**
     * The streamed path: wait a moment for the last words, then send the text to the AI. If the
     * stream gave nothing, the whole recording goes to the AI instead.
     */
    private fun sendLive(stream: LiveTranscript, file: java.io.File) {
        showWorking(stream.textSoFar)
        val mode = settings.voiceMode
        val token = actions.fieldToken()
        val appContext = context.applicationContext
        val stoppedAt = SystemClock.uptimeMillis()
        var heard: String? = null
        job = AiRunner.run({
            val transcript = try {
                stream.finish()
            } finally {
                stream.close()
            }
            val streamMs = SystemClock.uptimeMillis() - stoppedAt
            val provider = AiProvider.create(appContext)
            val system = AiPrompts.system(settings)
            if (!transcript.isNullOrBlank()) {
                heard = keepText(transcript)
                val what = "live path ${mode.name}: ${(stoppedAt - startedAt) / 1000} s spoken, ${transcript.length} chars, stream $streamMs ms (${stream.trace})"
                val result = noted(what) { provider.fromText(system, AiPrompts.composeFromText(transcript, mode, AiPrompts.Transcriber.LIVE), Reply.PARAGRAPHS) }
                finish(provider, system, mode, false, result, transcript, AiPrompts.Transcriber.LIVE).also {
                    VoiceStats.log(appContext, "$what, ${timing(result, it.result)}, total ${SystemClock.uptimeMillis() - stoppedAt} ms after Stop")
                }
            } else {
                val what = "live path ${mode.name}: stream gave no text (${stream.trace}), sent the recording ${file.length() / 1024} KB"
                val result = noted(what) { provider.fromAudio(file, recorder.mimeType, system, AiPrompts.compose(mode), Reply.PARAGRAPHS) }
                finish(provider, system, mode, false, result).also {
                    VoiceStats.log(appContext, "$what, ${timing(result, it.result)}, total ${SystemClock.uptimeMillis() - stoppedAt} ms after Stop")
                }
            }
        }) { r ->
            job = null
            r.onSuccess { (result, check, vi) ->
                file.delete()
                pendingText.delete()
                onResult(result, check, vi, false, token)
            }
            r.onFailure {
                val text = heard
                showError(
                    AiRunner.message(it),
                    context.getString(R.string.voice_send_again),
                    secondary = context.getString(R.string.voice_speak_again) to { start() },
                    heard = text,
                ) { if (text != null) sendText(text, AiPrompts.Transcriber.LIVE) else send(file, false) }
            }
        }
    }

    private fun phoneDone(text: String, error: Int?) {
        if (text.isNotBlank()) {
            sendText(keepText(text))
            return
        }
        when (error) {
            null, SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                showError(context.getString(R.string.voice_no_speech), context.getString(R.string.voice_speak_again)) { start() }
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                showError(context.getString(R.string.voice_need_mic), context.getString(R.string.voice_open_settings)) { actions.openSettings() }
            else -> showError(
                context.getString(phoneErrorText(error), error),
                context.getString(R.string.voice_speak_again),
                secondary = context.getString(R.string.voice_use_ai_audio) to { startAudio() },
            ) { start() }
        }
    }

    private fun keepText(text: String): String {
        runCatching { pendingText.writeText(text) }
        return text
    }

    /** A transcript from the phone path that was never sent, if not too old. */
    private fun waitingText(): String? = pendingText.takeIf {
        it.exists() && System.currentTimeMillis() - it.lastModified() < PENDING_KEEP_MS
    }?.let { runCatching { it.readText() }.getOrNull() }?.takeIf { it.isNotBlank() }

    /** The fast path: a transcript (the phone's, or a kept live one) goes to the AI as text. */
    private fun sendText(transcript: String, by: AiPrompts.Transcriber = AiPrompts.Transcriber.PHONE) {
        showWorking(transcript)
        val mode = settings.voiceMode
        val token = actions.fieldToken()
        val appContext = context.applicationContext
        val sentAt = SystemClock.uptimeMillis()
        job = AiRunner.run({
            val provider = AiProvider.create(appContext)
            val system = AiPrompts.system(settings)
            val what = "${by.name.lowercase()} text ${mode.name}: ${transcript.length} chars"
            val result = noted(what) { provider.fromText(system, AiPrompts.composeFromText(transcript, mode, by), Reply.PARAGRAPHS) }
            finish(provider, system, mode, false, result, transcript, by).also {
                VoiceStats.log(appContext, "$what, ${timing(result, it.result)}, total ${SystemClock.uptimeMillis() - sentAt} ms")
            }
        }) { r ->
            job = null
            r.onSuccess { (result, check, vi) ->
                pendingText.delete()
                recorder.pending.delete()
                onResult(result, check, vi, false, token)
            }
            r.onFailure {
                showError(
                    AiRunner.message(it),
                    context.getString(R.string.voice_send_again),
                    secondary = context.getString(R.string.voice_speak_again) to { start() },
                    heard = transcript,
                ) { sendText(transcript, by) }
            }
        }
    }

    /** A finished reply; [vi]: show it first, with [check], the literal English translation. */
    private class Finished(val result: AiResult, val check: Result<String>?, val vi: Boolean) {
        operator fun component1() = result
        operator fun component2() = check
        operator fun component3() = vi
    }

    /**
     * Makes sure of the language. Banglish must be Banglish: if not, it is written again from
     * [heard], what the user said. VI mode must give Vietnamese, checked by a literal English translation.
     */
    private fun finish(
        provider: AiProvider, system: String, mode: VoiceMode, listen: Boolean, first: AiResult,
        heard: String? = null, by: AiPrompts.Transcriber = AiPrompts.Transcriber.LIVE,
    ): Finished {
        var result = first
        if (!listen && BanglishCheck.missed(mode, result, heard)) {
            result = if (heard != null) {
                provider.fromText(system, AiPrompts.banglishAgain(heard, mode, by), Reply.PARAGRAPHS)
            } else {
                provider.fromText(system, AiPrompts.refine(result.message, RefineAction.TO_BANGLISH), Reply.PARAGRAPHS)
            }
        }
        // If the model answered in English anyway, translate it.
        if (!listen && mode == VoiceMode.VI && result.message.isNotBlank() && !isVietnamese(result)) {
            result = provider.fromText(system, AiPrompts.refine(result.message, RefineAction.TO_VI), Reply.PARAGRAPHS)
        }
        val vi = !listen && (mode == VoiceMode.VI || isVietnamese(result))
        val viCheck = if (vi && result.message.isNotBlank()) VietnameseCheck.toEnglish(provider, result.message) else null
        return Finished(result, viCheck, vi)
    }

    /** Runs an AI call; when it fails, the timing log says why ([what] was sent, no text). */
    private fun noted(what: String, call: () -> AiResult): AiResult = try {
        call()
    } catch (e: AiException) {
        VoiceStats.log(context.applicationContext, "$what, AI FAILED: ${e.message} (${e.tries})")
        throw e
    }

    /** For the timing log. [last] is another reply than [first] when the language was wrong. */
    private fun timing(first: AiResult, last: AiResult) =
        "AI ${first.model} ${first.elapsedMs} ms (${first.tries})" + if (last !== first) ", asked again for the language ${last.elapsedMs} ms" else ""

    /** Sends a kept recording to the AI. On failure the same audio can be sent again. */
    private fun send(file: java.io.File, listen: Boolean) {
        showWorking()
        val mode = settings.voiceMode
        val token = actions.fieldToken()
        val mime = recorder.mimeType
        val appContext = context.applicationContext
        job = AiRunner.run({
            val provider = AiProvider.create(appContext)
            val system = AiPrompts.system(settings)
            val sentAt = SystemClock.uptimeMillis()
            val what = "audio path ${if (listen) "LISTEN" else mode.name}: ${file.length() / 1024} KB"
            val result = noted(what) { provider.fromAudio(file, mime, system, if (listen) AiPrompts.listen() else AiPrompts.compose(mode), if (listen) Reply.WITH_MEANING else Reply.PARAGRAPHS) }
            finish(provider, system, mode, listen, result).also {
                VoiceStats.log(appContext, "$what, ${timing(result, it.result)}, total ${SystemClock.uptimeMillis() - sentAt} ms")
            }
        }) { r ->
            job = null
            r.onSuccess { (result, check, vi) ->
                file.delete()
                pendingText.delete()
                onResult(result, check, vi, listen, token)
            }
            r.onFailure {
                showError(
                    AiRunner.message(it),
                    context.getString(R.string.voice_send_again),
                    secondary = context.getString(R.string.voice_speak_again) to { start() },
                ) { send(file, listen) }
            }
        }
    }

    /** The keyboard closed before the last recording became text: offer to send it now. */
    private fun showPending() {
        val col = column()
        val text = waitingText()
        val message = if (text != null) R.string.voice_pending_words else R.string.voice_pending
        col.addView(ui.text(context.getString(message), 15f).apply { gravity = Gravity.CENTER }, wrap())
        if (text != null) addHeard(col, text)
        val buttons = ui.row()
        buttons.addView(ui.button(context.getString(R.string.voice_pending_delete)) { start() })
        buttons.addView(ui.gapH(10))
        if (text != null) {
            buttons.addView(ui.button(context.getString(R.string.voice_insert_heard)) { insertHeard(text) })
            buttons.addView(ui.gapH(10))
        }
        buttons.addView(ui.button(context.getString(R.string.voice_pending_send), primary = true) {
            if (text != null) sendText(text) else send(recorder.pending, false)
        })
        col.addView(buttons, wrap().apply { topMargin = ui.dp(14) })
        setBody(col)
    }

    private fun onResult(result: AiResult, check: Result<String>?, vi: Boolean, listen: Boolean, token: Int) {
        if (result.message.isBlank()) {
            showError(context.getString(R.string.voice_no_speech), context.getString(R.string.voice_speak_again)) { start() }
            return
        }
        when {
            listen -> showListenResult(result)
            vi -> showViPreview(result.message, check, token)
            else -> {
                if (actions.fieldToken() != token) {
                    showError(context.getString(R.string.ai_field_changed), context.getString(R.string.voice_speak_again)) { start() }
                    return
                }
                actions.insertDictation(result.message)
                actions.closePanel()
            }
        }
    }

    private fun showViPreview(message: String, check: Result<String>?, token: Int) {
        val col = column(Gravity.TOP)
        val checkText = check?.fold({ it }, { AiRunner.message(it) }).orEmpty()
        col.addView(ui.preview(message, context.getString(R.string.ai_check_title), checkText), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val buttons = ui.row()
        buttons.addView(ui.button(context.getString(R.string.voice_speak_again)) { start() })
        buttons.addView(ui.gapH(10))
        buttons.addView(ui.button(context.getString(R.string.ai_insert), primary = true) {
            if (actions.fieldToken() != token) {
                showError(context.getString(R.string.ai_field_changed), context.getString(R.string.voice_speak_again)) { start() }
                return@button
            }
            actions.insertDictation(message)
            actions.closePanel()
        })
        col.addView(buttons, wrap().apply { topMargin = ui.dp(8) })
        setBody(col)
    }

    private fun showListenResult(result: AiResult) {
        val col = column(Gravity.TOP)
        col.addView(
            ui.preview(result.message, context.getString(R.string.voice_meaning_title), result.meaningBn.ifBlank { result.message }, theme.label, copy = true),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        val buttons = ui.row()
        buttons.addView(ui.button(context.getString(R.string.voice_listen_again)) { start() })
        buttons.addView(ui.gapH(10))
        buttons.addView(ui.button(ui.closeLabel(), primary = true) { actions.closePanel() })
        col.addView(buttons, wrap().apply { topMargin = ui.dp(8) })
        setBody(col)
    }

    private fun showWorking(heard: String = "") {
        val col = column()
        if (heard.isNotBlank()) {
            col.addView(
                ui.text(heard, 14f, theme.hint).apply {
                    gravity = Gravity.CENTER
                    maxLines = 3
                    ellipsize = android.text.TextUtils.TruncateAt.START
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = ui.dp(8) },
            )
        }
        col.addView(ProgressBar(context).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(theme.accent)
        }, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)))
        col.addView(
            ui.text(context.getString(if (listening) R.string.voice_working_listen else R.string.voice_working), 15f).apply { gravity = Gravity.CENTER },
            wrap().apply { topMargin = ui.dp(10) },
        )
        col.addView(ui.button(context.getString(R.string.ai_cancel)) { cancel() }, wrap().apply { topMargin = ui.dp(12) })
        setBody(col)
    }

    /** [heard]: the words of a message the AI did not answer; they can go in without it. */
    private fun showError(
        message: String, retryLabel: String, secondary: Pair<String, () -> Unit>? = null, heard: String? = null, retry: () -> Unit,
    ) {
        val col = column()
        col.addView(ui.text(message, 15f).apply { gravity = Gravity.CENTER }, wrap())
        if (heard != null) addHeard(col, heard)
        val first = listOfNotNull(
            ui.button(ui.closeLabel()) { actions.closePanel() },
            secondary?.let { ui.button(it.first, onClick = it.second) },
        )
        val last = listOfNotNull(
            heard?.let { ui.button(context.getString(R.string.voice_insert_heard)) { insertHeard(it) } },
            ui.button(retryLabel, primary = true, onClick = retry),
        )
        // Four buttons need two rows, the important ones on top; sideways the keyboard is wide and low.
        val rows = if (heard != null && !landscape) listOf(last, first) else listOf(first + last)
        rows.forEachIndexed { i, buttons ->
            val row = ui.row()
            buttons.forEachIndexed { k, button ->
                if (k > 0) row.addView(ui.gapH(10))
                row.addView(button)
            }
            col.addView(row, wrap().apply { topMargin = ui.dp(if (i > 0) 8 else if (heard != null) 12 else 14) })
        }
        setBody(col)
    }

    private val landscape get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** What was heard, the start of it, so the user sees what "Insert my words" puts in. */
    private fun addHeard(col: LinearLayout, heard: String) {
        col.addView(
            ui.text(heard, 14f, theme.hint).apply {
                gravity = Gravity.CENTER
                maxLines = if (landscape) 1 else 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(6) },
        )
    }

    /** The words as they were heard, without the AI: no punctuation, no other language. */
    private fun insertHeard(heard: String) {
        recorder.pending.delete()
        pendingText.delete()
        actions.insertDictation(heard)
        actions.closePanel()
    }

    private fun cancel() {
        stopAll(keepRecording = false)
        recorder.pending.delete()
        pendingText.delete()
        actions.closePanel()
    }

    private fun column(gravity: Int = Gravity.CENTER) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        this.gravity = gravity or Gravity.CENTER_HORIZONTAL
    }

    private fun wrap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)

    private fun setBody(v: View) {
        timerText = null
        levelBar = null
        levelTrack = null
        liveText = null
        body.removeAllViews()
        body.addView(v, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onDetachedFromWindow() {
        stopAll()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val TAG = "BartaAi"
        private const val PENDING_KEEP_MS = 30 * 60 * 1000L

        private fun isVietnamese(r: AiResult) =
            r.language.contains("viet", ignoreCase = true) && VietnameseCheck.looksVietnamese(r.message)

        private fun phoneErrorText(error: Int) = when (error) {
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> R.string.voice_phone_error_network
            SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> R.string.voice_phone_error_busy
            12, 13 -> R.string.voice_phone_error_language // ERROR_LANGUAGE_NOT_SUPPORTED / _UNAVAILABLE
            else -> R.string.voice_phone_error
        }
    }
}
