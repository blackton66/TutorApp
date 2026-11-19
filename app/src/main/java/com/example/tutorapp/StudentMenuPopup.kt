package com.example.tutorapp

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Единое всплывающее меню (карточка по центру).
 * Используется и для учеников, и для занятий — вид одинаковый.
 */
object StudentMenuPopup {

    data class Item(
        val title: String,
        val iconRes: Int,
        val enabled: Boolean = true,
        val danger: Boolean = false,
        val onClick: () -> Unit
    )

    fun show(context: Context, anchor: View, title: String, items: List<Item>) {
        fun dp(v: Int) = UiKit.dp(context, v)

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setDimAmount(0.45f)

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedInt(UiKit.surface(context), 24, context)
            setPadding(dp(8), dp(16), dp(8), dp(8))
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(14))
        }
        header.addView(ImageView(context).apply {
            setImageResource(android.R.drawable.ic_menu_myplaces)
            setColorFilter(UiKit.accent(context))
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(12) }
        })
        header.addView(TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(UiKit.textMain(context))
            maxLines = 3
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(header)

        items.forEach { item ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(13), dp(16), dp(13))
                isClickable = item.enabled
                if (item.enabled) {
                    setBackgroundResource(selectableBg(context))
                    setOnClickListener {
                        dialog.dismiss()
                        item.onClick()
                    }
                }
            }
            val tint = when {
                !item.enabled -> UiKit.textHint(context)
                item.danger -> Color.parseColor(UiKit.RED)
                else -> UiKit.accent(context)
            }
            row.addView(ImageView(context).apply {
                setImageResource(item.iconRes)
                setColorFilter(tint)
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(16) }
            })
            row.addView(TextView(context).apply {
                text = item.title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(
                    when {
                        !item.enabled -> UiKit.textHint(context)
                        item.danger -> Color.parseColor(UiKit.RED)
                        else -> UiKit.textMain(context)
                    }
                )
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            card.addView(row)
        }

        card.addView(View(context).apply {
            setBackgroundColor(UiKit.divider(context))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
                .apply { topMargin = dp(8) }
        })
        card.addView(TextView(context).apply {
            text = "Отмена"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(UiKit.textMain(context))
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(16), dp(14), dp(14))
            setBackgroundResource(selectableBg(context))
            setOnClickListener { dialog.dismiss() }
        })

        dialog.setContentView(ScrollView(context).apply {
            addView(card)
            isVerticalScrollBarEnabled = false
        })
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(true)
        dialog.show()

        dialog.window?.apply {
            setLayout(
                (context.resources.displayMetrics.widthPixels * 0.90).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setGravity(Gravity.CENTER)
        }
    }

    private fun selectableBg(context: Context): Int {
        val tv = TypedValue()
        return if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true))
            tv.resourceId else 0
    }
}