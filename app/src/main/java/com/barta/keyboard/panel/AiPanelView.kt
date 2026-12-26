package com.barta.keyboard.panel

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import com.barta.keyboard.R
import com.barta.keyboard.ai.AiException
import com.barta.keyboard.ai.AiPrompts
import com.barta.keyboard.ai.AiProvider
import com.barta.keyboard.ai.AiRunner
import com.barta.keyboard.ai.AiSettings
import com.barta.keyboard.ai.BanglishCheck
import com.barta.keyboard.ai.RefineAction
import com.barta.keyboard.ai.Reply
import com.barta.keyboard.ai.VietnameseCheck
import com.barta.keyboard.ai.VoiceStats
import com.barta.keyboard.keyboard.KeyboardTheme

/**
 * The ✨ button: rewrites the selection, or the text before the cursor.
 * Fix / Professional / Casual / Short / English, বাংলা, Banglish, Vietnamese. The new text replaces the
 * old (Undo takes it back); Vietnamese is previewed first with a literal
 * English translation by the AI (what the client reads).
 */
@SuppressLint("ViewConstructor")
class AiPanelView(
    context: Context,
    private val theme: KeyboardTheme,
    private val actions: PanelActions,
) : FrameLayout(context) {

    private val ui = AiUi(context, theme, actions)
    private var job: AiRunner.Job? = null

    init {
        setBackgroundColor(theme.background)
    }

    /** Called each time the ✨ button opens the panel. */
    fun open() {
        job?.cancel()
        showChoices()
    }

    fun stopAll() {
        job?.cancel()
        job = null
    }

    private fun showChoices() {
        val source = actions.aiSource()
        val col = column(Gravity.TOP)
        val hint = when {
            source == null -> R.string.ai_hint_empty
            source.isSelection -> R.string.ai_hint_selection
            else -> R.string.ai_hint_before_cursor
        }
        col.addView(ui.text(context.getString(hint), 13f, theme.hint), wrap().apply { bottomMargin = ui.dp(8) })
        val rows = listOf(
            listOf(RefineAction.FIX to R.string.ai_fix, RefineAction.PRO to R.string.ai_pro),
            listOf(RefineAction.CASUAL to R.string.ai_casual, RefineAction.SHORT to R.string.ai_short),
            listOf(
                RefineAction.TO_EN to R.string.ai_to_en, RefineAction.TO_BN to R.string.ai_to_bn,
                RefineAction.TO_BANGLISH to R.string.ai_to_banglish, RefineAction.TO_VI to R.string.ai_to_vi,
            ),
        )
        rows.forEach { row ->
            val line = ui.row()
            row.forEachIndexed { i, (action, label) ->
                if (i > 0) line.addView(ui.gapH(8))
                val b = ui.button(context.getString(label)) { run(action) }
                b.setPadding(ui.dp(4), 0, ui.dp(4), 0)
                b.maxLines = 1
                b.isEnabled = source != null
                b.alpha = if (source != null) 1f else 0.4f
                // Four languages in a row: as wide as their names, the rest shared out.
                line.addView(b, LinearLayout.LayoutParams(if (row.size > 2) LinearLayout.LayoutParams.WRAP_CONTENT else 0, ui.dp(44), 1f))
            }
            col.addView(line, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = ui.dp(8) })
        }
        col.addView(ui.button(context.getString(R.string.ai_back_to_keys)) { actions.closePanel() }, wrap())
        // Scrolls when the keyboard is set low, so the last rows are never cut off.
        setBody(ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            addView(col)
        })
    }

    private fun run(action: RefineAction) {
        val source = actions.aiSource() ?: return showChoices()
        showWorking()
        val appContext = context.applicationContext
        job = AiRunner.run({
            val settings = AiSettings.get(appContext)
            val provider = AiProvider.create(appContext)
            val what = "ai button $action: ${source.text.length} chars"
            var result = try {
                provider.fromText(AiPrompts.system(settings), AiPrompts.refine(source.text, action), Reply.PARAGRAPHS)
            } catch (e: AiException) {
                VoiceStats.log(appContext, "$what, AI FAILED: ${e.message} (${e.tries})")
                throw e
            }
            VoiceStats.log(appContext, "$what, AI ${result.model} ${result.elapsedMs} ms (${result.tries})")
            // → Vietnamese must really be Vietnamese; ask once more if the model wrote English.
            if (action == RefineAction.TO_VI && result.message.isNotBlank() && !VietnameseCheck.looksVietnamese(result.message)) {
                result = provider.fromText(AiPrompts.system(settings), AiPrompts.refine(result.message, action), Reply.PARAGRAPHS)
            }
            if (action == RefineAction.TO_BANGLISH && result.message.isNotBlank() && !BanglishCheck.looksBanglish(result.message)) {
                result = provider.fromText(AiPrompts.system(settings), AiPrompts.refine(result.message, action), Reply.PARAGRAPHS)
            }
            result = result.copy(message = source.sameBreaks(result.message))
            val check = if (action == RefineAction.TO_VI && result.message.isNotBlank()) {
                VietnameseCheck.toEnglish(provider, result.message)
            } else {
                null
            }
            result to check
        }) { r ->
            job = null
            r.onSuccess { (result, check) ->
                when {
                    result.message.isBlank() -> showError(context.getString(R.string.ai_empty_reply))
                    action == RefineAction.TO_VI -> showViPreview(source, result.message, check)
                    else -> replace(source, result.message)
                }
            }
            r.onFailure { showError(AiRunner.message(it)) }
        }
    }

    private fun replace(source: com.barta.keyboard.panel.AiSource, text: String) {
        if (!actions.replaceAiSource(source, text)) {
            showError(context.getString(R.string.ai_field_changed))
            return
        }
        val col = column()
        col.addView(ui.text(context.getString(R.string.ai_done), 15f).apply { gravity = Gravity.CENTER }, wrap())
        val buttons = ui.row()
        buttons.addView(ui.button(context.getString(R.string.edit_undo)) {
            actions.undo()
            showChoices()
        })
        buttons.addView(ui.gapH(10))
        buttons.addView(ui.button(context.getString(R.string.ai_back_to_keys), primary = true) { actions.closePanel() })
        col.addView(buttons, wrap().apply { topMargin = ui.dp(14) })
        setBody(col)
    }

    private fun showViPreview(source: com.barta.keyboard.panel.AiSource, message: String, check: Result<String>?) {
        val col = column(Gravity.TOP)
        val checkText = check?.fold({ it }, { AiRunner.message(it) }).orEmpty()
        col.addView(ui.preview(message, context.getString(R.string.ai_check_title), checkText), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val buttons = ui.row()
        buttons.addView(ui.button(ui.closeLabel()) { showChoices() })
        buttons.addView(ui.gapH(10))
        buttons.addView(ui.button(context.getString(R.string.ai_insert), primary = true) { replace(source, message) })
        col.addView(buttons, wrap().apply { topMargin = ui.dp(8) })
        setBody(col)
    }

    private fun showWorking() {
        val col = column()
        col.addView(ProgressBar(context).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(theme.accent)
        }, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)))
        col.addView(ui.text(context.getString(R.string.ai_working), 15f).apply { gravity = Gravity.CENTER }, wrap().apply { topMargin = ui.dp(10) })
        col.addView(ui.button(context.getString(R.string.ai_cancel)) {
            stopAll()
            showChoices()
        }, wrap().apply { topMargin = ui.dp(12) })
        setBody(col)
    }

    private fun showError(message: String) {
        val col = column()
        col.addView(ui.text(message, 15f).apply { gravity = Gravity.CENTER }, wrap())
        col.addView(ui.button(context.getString(R.string.ai_back), primary = true) { showChoices() }, wrap().apply { topMargin = ui.dp(14) })
        setBody(col)
    }

    private fun column(gravity: Int = Gravity.CENTER) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        this.gravity = gravity or Gravity.CENTER_HORIZONTAL
        setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(8))
    }

    private fun wrap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)

    private fun setBody(v: View) {
        removeAllViews()
        addView(v, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onDetachedFromWindow() {
        stopAll()
        super.onDetachedFromWindow()
    }
}
