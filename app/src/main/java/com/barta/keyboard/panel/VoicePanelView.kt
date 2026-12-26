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
import android.widget.Toast
import com.barta.keyboard.R
import com.barta.keyboard.ai.AiException
import com.barta.keyboard.ai.AiPrompts
import com.barta.keyboard.ai.AiProvider
import com.barta.keyboard.ai.AiResult
import com.barta.keyboard.ai.AiRunner
import com.barta.keyboard.ai.AiSettings
import com.barta.keyboard.ai.AudioRecorder
import com.barta.keyboard.ai.BanglishCheck
import com.barta.keyboard.ai.LineBreaks
import com.barta.keyboard.ai.LiveTranscript
import com.barta.keyboard.ai.PhoneSpeech
import com.barta.keyboard.ai.Punctuation
import com.barta.keyboard.ai.RefineAction
import com.barta.keyboard.ai.Reply
import com.barta.keyboard.ai.SecureStore
import com.barta.keyboard.ai.VietnameseCheck
import com.barta.keyboard.ai.VoiceAsk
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
 * Since v0.7.17 also:
 * - As spoken: the words go in as they were heard; the AI only adds the punctuation ([Punctuation]),
 *   and without its answer they go in as they are. Remembered like the language.
 * - Reply: the user says what to answer to the message copied last (or just heard with Listen);
 *   the AI writes it in that message's language. In a language that is not the user's own it is
 *   shown first, with its literal English.
 * - Edit: the user says what to change in the text of the text box (or the selection).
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
    /** "As spoken" waits only so long for the punctuation. */
    private var giveUp: Runnable? = null
    private var startedAt = 0L

    /** What the voice is for. */
    private enum class Task { WRITE, AS_SPOKEN, REPLY, EDIT, LISTEN }

    private var task = Task.WRITE
    private val listening get() = task == Task.LISTEN
    /** For [Task.REPLY]: the message to answer. */
    private var received = ""
    /** The message Listen shows right now: Reply is for this one, not for the one copied last. */
    private var shownMessage: String? = null
    /** For [Task.EDIT]: the text to change. */
    private var source: AiSource? = null

    /** Set while the phone's speech recognition is listening. */
    private var speech: PhoneSpeech? = null
    private var speechLevel = 0

    /** Set while the audio streams to the live transcription (AI_AUDIO, not Listen). */
    private var live: LiveTranscript? = null
    private val pendingText: java.io.File get() = java.io.File(context.cacheDir, "barta_pending.txt")

    private val modeChips = mutableMapOf<VoiceMode, android.widget.TextView>()
    private val taskChips = mutableMapOf<Task, android.widget.TextView>()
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
    private var hintText: android.widget.TextView? = null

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
        fun taskChip(t: Task, label: Int) = ui.chip(context.getString(label)) { choose(t) }.also { taskChips[t] = it }
        val asSpoken = taskChip(Task.AS_SPOKEN, R.string.voice_as_spoken)
        val listen = taskChip(Task.LISTEN, R.string.voice_listen)
        val reply = taskChip(Task.REPLY, R.string.voice_reply)
        val edit = taskChip(Task.EDIT, R.string.voice_edit)
        fun space() = View(context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }
        column.addView(top)
        if (landscape) {
            // Wide and low: everything in one row.
            listOf(asSpoken, space(), listen, ui.gapH(6), reply, ui.gapH(6), edit).forEach(top::addView)
        } else {
            listOf(space(), listen).forEach(top::addView)
            val second = ui.row(Gravity.CENTER_VERTICAL)
            listOf(asSpoken, space(), reply, ui.gapH(6), edit).forEach(second::addView)
            column.addView(second, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(6) })
        }
        column.addView(body, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = ui.dp(8) })
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        styleChips()
    }

    /** Called each time the mic button opens the panel. */
    fun open() {
        task = writing()
        styleChips()
        if (recorder.waiting() != null || waitingText() != null) showPending() else start()
    }

    /** Called when the panel closes or the keyboard hides: stop without sending. */
    fun stopAll(keepRecording: Boolean = true) {
        handler.removeCallbacks(ticker)
        // A reply or a change belongs to the text of this moment: the next open must not offer it as a message.
        val now = task == Task.REPLY || task == Task.EDIT
        if (now) {
            recorder.cancel()
            recorder.pending.delete()
            pendingText.delete()
        }
        if (recorder.isRecording) {
            // The keyboard closed while recording: keep a real recording for the next open.
            val long = SystemClock.uptimeMillis() - startedAt > 2_000
            if (keepRecording && long && recorder.stop()) recorder.keep() else recorder.cancel()
        }
        speech?.let { s ->
            // Same for the phone path: keep what was heard so far.
            if (keepRecording && !now && s.text.isNotBlank()) keepText(s.text)
            s.cancel()
        }
        speech = null
        live?.close()
        live = null
        giveUp?.let(handler::removeCallbacks)
        job?.cancel()
        job = null
    }

    /** Plain voice typing, the way the user left it. */
    private fun writing() = if (settings.asSpoken) Task.AS_SPOKEN else Task.WRITE

    private fun chooseMode(m: VoiceMode) {
        settings.voiceMode = m
        settings.asSpoken = false
        change(Task.WRITE)
    }

    /** A second tap on a chosen button goes back to plain voice typing. */
    private fun choose(t: Task) {
        if (t == Task.AS_SPOKEN) settings.asSpoken = task != Task.AS_SPOKEN
        change(if (t == task || t == Task.AS_SPOKEN) writing() else t)
    }

    private fun change(to: Task) {
        val plain = setOf(Task.WRITE, Task.AS_SPOKEN)
        if (task in plain && to in plain) {
            // The same recording serves both: it goes on. Words that are already shown stay.
            val old = context.getString(hint())
            task = to
            hintText?.takeIf { it.text.toString() == old }?.let { it.text = context.getString(hint()) }
            styleChips()
            return
        }
        stopAll()
        task = to
        styleChips()
        begin()
    }

    private fun styleChips() {
        val mode = settings.voiceMode
        modeChips.forEach { (m, chip) -> ui.styleChip(chip, task == Task.WRITE && m == mode) }
        taskChips.forEach { (t, chip) -> ui.styleChip(chip, t == task) }
    }

    /** Starts [task]; Reply and Edit first take the text they are for. */
    private fun begin() {
        if (task == Task.REPLY) {
            received = shownMessage ?: actions.lastCopied().orEmpty()
            if (received.isEmpty()) {
                showError(context.getString(R.string.voice_reply_need), context.getString(R.string.voice_listen)) { change(Task.LISTEN) }
                return
            }
        }
        if (task == Task.EDIT) {
            source = actions.editSource()
            if (source == null) {
                showError(context.getString(R.string.voice_edit_need), context.getString(R.string.voice_write)) { change(writing()) }
                return
            }
        }
        start()
    }

    /** What the AI is asked to do with the words. */
    private fun ask(): VoiceAsk {
        val text = source?.text
        return when {
            task == Task.REPLY -> VoiceAsk.Answer(received)
            task == Task.EDIT && text != null -> VoiceAsk.Change(text)
            else -> VoiceAsk.Write(settings.voiceMode)
        }
    }

    private fun hint() = when (task) {
        Task.WRITE -> R.string.voice_hint_speak
        Task.AS_SPOKEN -> R.string.voice_hint_as_spoken
        Task.REPLY -> R.string.voice_hint_reply
        Task.EDIT -> R.string.voice_hint_edit
        Task.LISTEN -> R.string.voice_hint_listen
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
        // The message to answer, or the text to change: the start of it, so the user sees it is the right one.
        val about = when (task) {
            Task.REPLY -> context.getString(R.string.voice_reply_to, oneLine(received))
            Task.EDIT -> context.getString(R.string.voice_edit_text, oneLine(source?.text.orEmpty()))
            else -> null
        }
        if (about != null) {
            val line = ui.text(about, 13f, theme.accent).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            col.addView(line, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = ui.dp(6) })
        }
        // The words appear here live, in place of the hint, so the panel keeps its height and Stop
        // stays on screen.
        val hint = lastLines(context.getString(hint()))
        col.addView(hint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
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
        // Cancel, Stop in the middle and the time side by side: they fit on a low keyboard too.
        val timer = ui.text("0:00", 24f, theme.label, bold = true)
        val row = ui.row()
        fun side(v: View) = FrameLayout(context).apply { addView(v, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER)) }
        row.addView(side(ui.button(context.getString(R.string.ai_cancel)) { cancel() }), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(stop, LinearLayout.LayoutParams(ui.dp(56), ui.dp(56)))
        row.addView(side(timer), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        col.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(if (landscape) 6 else 12) })
        setBody(col)
        timerText = timer
        hintText = hint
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
        val ask = ask()
        val asSpoken = task == Task.AS_SPOKEN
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
            if (asSpoken && !transcript.isNullOrBlank()) {
                VoiceStats.log(appContext, "live path as spoken: ${(stoppedAt - startedAt) / 1000} s spoken, ${transcript.length} chars, stream $streamMs ms (${stream.trace})")
                heard = transcript
                return@run Finished(AiResult(transcript), null, null)
            }
            val provider = AiProvider.create(appContext)
            val system = AiPrompts.system(settings)
            if (asSpoken) {
                noted("as spoken: stream gave no text (${stream.trace}), sent the recording") {
                    provider.fromAudio(file, recorder.mimeType, system, AiPrompts.verbatim(), Reply.TEXT)
                }.let { Finished(it, null, null) }
            } else if (!transcript.isNullOrBlank()) {
                heard = keepText(transcript)
                val what = "live path ${ask.tag}: ${(stoppedAt - startedAt) / 1000} s spoken, ${transcript.length} chars, stream $streamMs ms (${stream.trace})"
                val result = noted(what) { provider.fromText(system, AiPrompts.composeFromText(transcript, ask, AiPrompts.Transcriber.LIVE), Reply.PARAGRAPHS) }
                finish(provider, system, ask, result, transcript, AiPrompts.Transcriber.LIVE).also {
                    VoiceStats.log(appContext, "$what, ${timing(result, it.result)}, total ${SystemClock.uptimeMillis() - stoppedAt} ms after Stop")
                }
            } else {
                val what = "live path ${ask.tag}: stream gave no text (${stream.trace}), sent the recording ${file.length() / 1024} KB"
                val result = noted(what) { provider.fromAudio(file, recorder.mimeType, system, AiPrompts.compose(ask), Reply.PARAGRAPHS) }
                finish(provider, system, ask, result).also {
                    VoiceStats.log(appContext, "$what, ${timing(result, it.result)}, total ${SystemClock.uptimeMillis() - stoppedAt} ms after Stop")
                }
            }
        }) { r ->
            job = null
            r.onSuccess { (result, check, foreign) ->
                file.delete()
                val words = heard
                if (asSpoken && words != null) {
                    sendSpoken(keepText(words), token)
                    return@onSuccess
                }
                pendingText.delete()
                onResult(result, check, foreign, false, token)
            }
            r.onFailure {
                val text = heard
                showError(
                    AiRunner.message(it),
                    context.getString(R.string.voice_send_again),
                    secondary = context.getString(R.string.voice_speak_again) to { start() },
                    heard = text.takeIf { ask !is VoiceAsk.Change },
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
        if (task == Task.AS_SPOKEN) {
            sendSpoken(transcript, actions.fieldToken())
            return
        }
        showWorking(transcript)
        val ask = ask()
        val token = actions.fieldToken()
        val appContext = context.applicationContext
        val sentAt = SystemClock.uptimeMillis()
        job = AiRunner.run({
            val provider = AiProvider.create(appContext)
            val system = AiPrompts.system(settings)
            val what = "${by.name.lowercase()} text ${ask.tag}: ${transcript.length} chars"
            val result = noted(what) { provider.fromText(system, AiPrompts.composeFromText(transcript, ask, by), Reply.PARAGRAPHS) }
            finish(provider, system, ask, result, transcript, by).also {
                VoiceStats.log(appContext, "$what, ${timing(result, it.result)}, total ${SystemClock.uptimeMillis() - sentAt} ms")
            }
        }) { r ->
            job = null
            r.onSuccess { (result, check, foreign) ->
                pendingText.delete()
                recorder.pending.delete()
                onResult(result, check, foreign, false, token)
            }
            r.onFailure {
                showError(
                    AiRunner.message(it),
                    context.getString(R.string.voice_send_again),
                    secondary = context.getString(R.string.voice_speak_again) to { start() },
                    heard = transcript.takeIf { ask !is VoiceAsk.Change },
                ) { sendText(transcript, by) }
            }
        }
    }

    /** As spoken: the AI adds the punctuation. Without an answer in time the words go in as they are. */
    private fun sendSpoken(words: String, token: Int) {
        showWorking(words)
        val appContext = context.applicationContext
        val sentAt = SystemClock.uptimeMillis()
        fun finish(text: String, how: String) {
            giveUp?.let(handler::removeCallbacks)
            giveUp = null
            job = null
            VoiceStats.log(appContext, "as spoken: ${words.length} chars, $how, total ${SystemClock.uptimeMillis() - sentAt} ms")
            recorder.pending.delete()
            pendingText.delete()
            put(text, token)
        }
        fun plain(why: String) {
            Toast.makeText(appContext, R.string.voice_no_marks, Toast.LENGTH_SHORT).show()
            finish(words, why)
        }
        job = AiRunner.run({ Punctuation.add(AiProvider.create(appContext), words) }) { r ->
            r.onSuccess { finish(it.message, "AI ${it.model} ${it.elapsedMs} ms (${it.tries})") }
            r.onFailure { plain("AI FAILED: ${it.message}") }
        }
        giveUp = Runnable {
            job?.cancel()
            plain("AI too slow")
        }.also { handler.postDelayed(it, MARKS_WAIT_MS) }
    }

    /** A finished text; in a [foreign] language it is shown first, with [check], its literal English. */
    private class Finished(val result: AiResult, val check: Result<String>?, val foreign: String?) {
        operator fun component1() = result
        operator fun component2() = check
        operator fun component3() = foreign
    }

    /**
     * Makes sure of the language. Banglish must be Banglish: if not, it is written again from
     * [heard], what the user said (not after Edit, which must leave the user's own words alone). VI mode and the reply to a Vietnamese message must give Vietnamese.
     * What the user cannot read is checked by a literal English translation.
     */
    private fun finish(
        provider: AiProvider, system: String, ask: VoiceAsk, first: AiResult,
        heard: String? = null, by: AiPrompts.Transcriber = AiPrompts.Transcriber.LIVE,
    ): Finished {
        var result = first
        val mode = (ask as? VoiceAsk.Write)?.mode
        if (ask !is VoiceAsk.Change && BanglishCheck.missed(mode, result, heard)) {
            result = if (heard != null) {
                provider.fromText(system, AiPrompts.banglishAgain(heard, ask, by), Reply.PARAGRAPHS)
            } else {
                provider.fromText(system, AiPrompts.refine(result.message, RefineAction.TO_BANGLISH), Reply.PARAGRAPHS)
            }
        }
        // The language of a reply is that of the message, unless the user names another one.
        val follows = ask is VoiceAsk.Answer && heard != null && !BanglishCheck.namesOtherLanguage(heard)
        if (ask is VoiceAsk.Answer && heard != null && follows && result.message.isNotBlank() && BanglishCheck.otherScript(ask.received, result.message)) {
            result = provider.fromText(system, AiPrompts.answerAgain(heard, ask, by), Reply.PARAGRAPHS)
        }
        // If the model answered in English anyway, translate it.
        val wantsVi = mode == VoiceMode.VI ||
            (ask is VoiceAsk.Answer && follows && VietnameseCheck.looksVietnamese(ask.received))
        if (wantsVi && result.message.isNotBlank() && !isVietnamese(result)) {
            result = provider.fromText(system, AiPrompts.refine(result.message, RefineAction.TO_VI), Reply.PARAGRAPHS)
        }
        if (ask !is VoiceAsk.Change && heard != null) result = result.copy(message = LineBreaks.tidy(result.message, heard))
        val foreign = when {
            mode == VoiceMode.VI || isVietnamese(result) -> VietnameseCheck.VIETNAMESE
            mode == null -> VietnameseCheck.otherLanguage(result)
            else -> null
        }
        val check = if (foreign != null && result.message.isNotBlank()) VietnameseCheck.toEnglish(provider, result.message, foreign) else null
        return Finished(result, check, foreign)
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
        "AI ${first.model} ${first.elapsedMs} ms (${first.tries})" + if (last.tries != first.tries) ", asked again for the language ${last.elapsedMs} ms" else ""

    /** Sends a kept recording to the AI. On failure the same audio can be sent again. */
    private fun send(file: java.io.File, listen: Boolean) {
        showWorking()
        val ask = ask()
        val asSpoken = !listen && task == Task.AS_SPOKEN
        val token = actions.fieldToken()
        val mime = recorder.mimeType
        val appContext = context.applicationContext
        job = AiRunner.run({
            val provider = AiProvider.create(appContext)
            val system = AiPrompts.system(settings)
            val sentAt = SystemClock.uptimeMillis()
            val what = "audio path ${if (listen) "LISTEN" else if (asSpoken) "as spoken" else ask.tag}: ${file.length() / 1024} KB"
            val result = noted(what) {
                when {
                    listen -> provider.fromAudio(file, mime, system, AiPrompts.listen(), Reply.WITH_MEANING)
                    asSpoken -> provider.fromAudio(file, mime, system, AiPrompts.verbatim(), Reply.TEXT)
                    else -> provider.fromAudio(file, mime, system, AiPrompts.compose(ask), Reply.PARAGRAPHS)
                }
            }
            (if (listen || asSpoken) Finished(result, null, null) else finish(provider, system, ask, result)).also {
                VoiceStats.log(appContext, "$what, ${timing(result, it.result)}, total ${SystemClock.uptimeMillis() - sentAt} ms")
            }
        }) { r ->
            job = null
            r.onSuccess { (result, check, foreign) ->
                file.delete()
                pendingText.delete()
                onResult(result, check, foreign, listen, token)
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

    private fun onResult(result: AiResult, check: Result<String>?, foreign: String?, listen: Boolean, token: Int) {
        if (result.message.isBlank()) {
            showError(context.getString(R.string.voice_no_speech), context.getString(R.string.voice_speak_again)) { start() }
            return
        }
        when {
            listen -> showListenResult(result)
            foreign != null -> showPreview(result.message, foreign, check, token)
            else -> put(result.message, token)
        }
    }

    /** The finished text goes in: at the cursor, or after Edit in place of the old text. */
    private fun put(message: String, token: Int) {
        val old = source.takeIf { task == Task.EDIT }
        val changed = old?.sameBreaks(message)
        if (changed != null && changed.trim() == old.text.trim()) {
            showError(context.getString(R.string.voice_edit_same), context.getString(R.string.voice_speak_again)) { start() }
            return
        }
        if (actions.fieldToken() != token || (changed != null && !actions.replaceAiSource(old, changed))) {
            showError(context.getString(R.string.ai_field_changed), context.getString(R.string.voice_speak_again)) { if (changed != null) begin() else start() }
            return
        }
        if (changed != null) {
            showEdited()
        } else {
            actions.insertDictation(message)
            actions.closePanel()
        }
    }

    private fun showEdited() {
        val col = column()
        col.addView(ui.text(context.getString(R.string.ai_done), 15f).apply { gravity = Gravity.CENTER }, wrap())
        val buttons = ui.row()
        buttons.addView(ui.button(context.getString(R.string.edit_undo)) {
            actions.undo()
            actions.closePanel()
        })
        buttons.addView(ui.gapH(10))
        buttons.addView(ui.button(context.getString(R.string.voice_edit_again)) { begin() })
        buttons.addView(ui.gapH(10))
        buttons.addView(ui.button(context.getString(R.string.ai_back_to_keys), primary = true) { actions.closePanel() })
        col.addView(buttons, wrap().apply { topMargin = ui.dp(14) })
        setBody(col)
    }

    private fun showPreview(message: String, language: String, check: Result<String>?, token: Int) {
        val col = column(Gravity.TOP)
        val checkText = check?.fold({ it }, { AiRunner.message(it) }).orEmpty()
        val title = if (language == VietnameseCheck.VIETNAMESE) context.getString(R.string.ai_check_title) else context.getString(R.string.ai_check_title_other, language)
        col.addView(ui.preview(message, title, checkText), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val buttons = ui.row()
        buttons.addView(ui.button(context.getString(R.string.voice_speak_again)) { start() })
        buttons.addView(ui.gapH(10))
        buttons.addView(ui.button(context.getString(R.string.ai_insert), primary = true) { put(message, token) })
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
        buttons.addView(ui.button(ui.closeLabel()) { actions.closePanel() })
        buttons.addView(ui.gapH(10))
        buttons.addView(ui.button(context.getString(R.string.voice_reply), primary = true) { change(Task.REPLY) })
        col.addView(buttons, wrap().apply { topMargin = ui.dp(8) })
        setBody(col)
        shownMessage = result.message
    }

    private fun showWorking(heard: String = "") {
        val col = column()
        if (heard.isNotBlank()) {
            col.addView(
                lastLines(heard),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = ui.dp(8) },
            )
        }
        val row = ui.row()
        row.addView(ProgressBar(context).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(theme.accent)
        }, LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)))
        row.addView(ui.gapH(12))
        row.addView(ui.text(context.getString(if (listening) R.string.voice_working_listen else R.string.voice_working), 15f))
        col.addView(row, wrap())
        col.addView(ui.button(context.getString(R.string.ai_cancel)) { cancel() }, wrap().apply { topMargin = ui.dp(14) })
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

    /**
     * The last two lines of a text that may grow, one line sideways, where the keyboard is low.
     * A TextView with BOTTOM gravity scrolls to its end by itself.
     */
    private fun lastLines(text: String) = ui.text(text, 14f, theme.hint).apply {
        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        maxLines = if (landscape) 1 else 2
    }

    private fun oneLine(text: String) = text.trim().replace(Regex("\\s+"), " ")

    private fun wrap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)

    private fun setBody(v: View) {
        timerText = null
        levelBar = null
        levelTrack = null
        liveText = null
        hintText = null
        shownMessage = null
        body.removeAllViews()
        body.addView(v, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onDetachedFromWindow() {
        stopAll()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val TAG = "BartaAi"
        private const val MARKS_WAIT_MS = 6_000L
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
