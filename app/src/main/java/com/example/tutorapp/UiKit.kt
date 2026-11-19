package com.example.tutorapp

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Единый стиль. Все базовые цвета берутся из ресурсов темы,
 * поэтому корректно работают и днём, и ночью.
 */
object UiKit {

    const val ACCENT = "#1976D2"
    const val GREEN = "#2E9E5B"
    const val RED = "#D32F2F"
    const val ORANGE = "#EF8C00"
    const val GRAY = "#90A4AE"
    const val PURPLE = "#7B1FA2"

    const val FIELD_BG = "#F1F6FB"
    const val TEXT_MAIN = "#0D2B45"
    const val HINT = "#8FA6BC"
    const val ACCENT_DARK = "#0D47A1"

    fun dp(context: Context, v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    private fun res(context: Context, id: Int): Int =
        androidx.core.content.ContextCompat.getColor(context, id)

    fun surface(c: Context): Int = res(c, R.color.card_background)
    fun fieldBg(c: Context): Int = res(c, R.color.field_background)
    fun textMain(c: Context): Int = res(c, R.color.text_primary)
    fun textHint(c: Context): Int = res(c, R.color.text_secondary)
    fun accent(c: Context): Int = res(c, R.color.accent)
    fun groupBg(c: Context): Int = res(c, R.color.group_card_background)
    fun divider(c: Context): Int = res(c, R.color.divider)

    fun successBg(c: Context): Int = res(c, R.color.status_success_bg)
    fun dangerBg(c: Context): Int = res(c, R.color.status_danger_bg)
    fun warnBg(c: Context): Int = res(c, R.color.status_warn_bg)
    fun successText(c: Context): Int = res(c, R.color.status_success_text)
    fun dangerText(c: Context): Int = res(c, R.color.status_danger_text)
    fun warnText(c: Context): Int = res(c, R.color.status_warn_text)

    fun rounded(color: String, radiusDp: Int, context: Context): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(context, radiusDp).toFloat()
            setColor(Color.parseColor(color))
        }

    fun roundedInt(color: Int, radiusDp: Int, context: Context): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(context, radiusDp).toFloat()
            setColor(color)
        }

    fun outlined(radiusDp: Int, strokeColor: Int, context: Context): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(context, radiusDp).toFloat()
            setColor(Color.TRANSPARENT)
            setStroke(dp(context, 2), strokeColor)
        }

    fun outlined(radiusDp: Int, strokeColor: String, context: Context): GradientDrawable =
        outlined(radiusDp, Color.parseColor(strokeColor), context)

    fun sectionTitle(context: Context, title: String): TextView = TextView(context).apply {
        text = title
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(textMain(context))
        gravity = Gravity.CENTER
        setPadding(0, dp(context, 14), 0, dp(context, 10))
    }

    fun fieldRow(
        context: Context,
        iconRes: Int,
        hint: String,
        inputType: Int,
        initial: String = "",
        required: Boolean = false,
        suffix: String? = null
    ): Triple<LinearLayout, EditText, TextView?> {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedInt(fieldBg(context), 16, context)
            setPadding(dp(context, 14), dp(context, 8), dp(context, 14), dp(context, 8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(context, 10) }
        }
        row.addView(ImageView(context).apply {
            setImageResource(iconRes)
            setColorFilter(accent(context))
            layoutParams = LinearLayout.LayoutParams(dp(context, 24), dp(context, 24))
                .apply { marginEnd = dp(context, 12) }
        })
        val edit = EditText(context).apply {
            this.hint = hint
            setHintTextColor(textHint(context))
            setTextColor(textMain(context))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            background = null
            this.inputType = inputType
            setSingleLine(true)
            setText(initial)
            setSelection(initial.length)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(edit)
        var suffixView: TextView? = null
        if (suffix != null) {
            suffixView = TextView(context).apply {
                text = suffix
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(textHint(context))
                setPadding(dp(context, 6), 0, 0, 0)
            }
            row.addView(suffixView)
        }
        if (required) {
            row.addView(TextView(context).apply {
                text = "*"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setTextColor(textMain(context))
                setPadding(dp(context, 8), 0, 0, 0)
            })
        }
        return Triple(row, edit, suffixView)
    }

    fun infoRow(
        context: Context,
        label: String,
        value: String,
        valueColor: String = TEXT_MAIN
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, dp(context, 5), 0, dp(context, 5))
        addView(TextView(context).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(textHint(context))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        addView(TextView(context).apply {
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (valueColor == TEXT_MAIN) textMain(context) else Color.parseColor(valueColor))
        })
    }

    fun badge(context: Context, text: String, color: String): TextView = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.WHITE)
        background = rounded(color, 12, context)
        setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6))
    }

    fun primaryButton(context: Context, text: String, onClick: () -> Unit): TextView = TextView(context).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.WHITE)
        setPadding(0, dp(context, 14), 0, dp(context, 14))
        background = roundedInt(accent(context), 16, context)
        setOnClickListener { onClick() }
    }

    fun secondaryButton(context: Context, text: String, onClick: () -> Unit): TextView = TextView(context).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(textMain(context))
        setPadding(0, dp(context, 14), 0, dp(context, 14))
        background = roundedInt(fieldBg(context), 16, context)
        setOnClickListener { onClick() }
    }

    fun screenTitle(context: Context, text: String): TextView = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(textMain(context))
        gravity = Gravity.CENTER
        setPadding(0, dp(context, 4), 0, dp(context, 12))
    }

    fun card(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedInt(surface(context), 24, context)
        setPadding(dp(context, 20), dp(context, 20), dp(context, 20), dp(context, 16))
    }

    fun money(v: Double): String =
        if (v % 1.0 == 0.0) "${v.toInt()} ₽" else String.format("%.2f ₽", v)

    fun humanDate(iso: String): String {
        val p = iso.split("-")
        return if (p.size == 3) "${p[2]}.${p[1]}.${p[0]}" else iso
    }
}