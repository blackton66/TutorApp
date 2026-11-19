package com.example.tutorapp

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.core.content.ContextCompat
import kotlin.math.max

class WeekGridView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    data class Block(
        val lessonId: Long,
        val dayIndex: Int,
        val startMin: Int,
        val endMin: Int,
        val title: String,
        val time: String,
        val isGroup: Boolean,
        val status: Int,
        val conflict: Boolean
    )

    private var blocks: List<Block> = emptyList()
    private var hourFrom: Int = 8
    private var hourTo: Int = 22

    private var dayLabels: List<String> = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
    private var dayNumbers: List<String> = listOf("", "", "", "", "", "", "")
    private var todayIndex: Int = -1

    var onBlockClick: ((Long) -> Unit)? = null
    var onEmptyClick: ((dayIndex: Int, minutes: Int) -> Unit)? = null
    var onBlockLongClick: ((Long) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val headerH = dp(44f)
    private val timeColW = dp(42f)
    private var hourHeight = dp(52f)

    private val pGrid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.divider)
        strokeWidth = dp(1f)
    }
    private val pHourText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_secondary)
        textSize = dp(11f)
        textAlign = Paint.Align.RIGHT
    }
    private val pDayText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_primary)
        textSize = dp(12f)
        textAlign = Paint.Align.CENTER
    }
    private val pDayNum = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(15f)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val pBlockTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(11f)
        isFakeBoldText = true
    }
    private val pBlockTime = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(10f)
    }
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
    }
    private val pNow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D32F2F")
        strokeWidth = dp(2f)
    }
    private val pTodayBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.field_background)
    }

    private val accent = ContextCompat.getColor(context, R.color.accent)
    private val groupAccent = ContextCompat.getColor(context, R.color.group_accent)
    private val groupBg = ContextCompat.getColor(context, R.color.group_card_background)
    private val surface = ContextCompat.getColor(context, R.color.card_background)
    private val textMain = ContextCompat.getColor(context, R.color.text_primary)
    private val textHint = ContextCompat.getColor(context, R.color.text_secondary)
    private val warnBg = ContextCompat.getColor(context, R.color.status_warn_bg)
    private val dangerColor = Color.parseColor("#D32F2F")
    private val greenColor = Color.parseColor("#2E9E5B")

    private val lanes = mutableMapOf<Long, Int>()
    private val laneCounts = mutableMapOf<Int, Int>()

    fun setData(
        from: Int,
        to: Int,
        newBlocks: List<Block>,
        labels: List<String>,
        numbers: List<String>,
        todayIdx: Int
    ) {
        val safeFrom = from.coerceIn(0, 22)
        val safeTo = to.coerceIn(safeFrom + 1, 24)
        val sizeChanged = hourFrom != safeFrom || hourTo != safeTo
        hourFrom = safeFrom
        hourTo = safeTo
        blocks = newBlocks
        dayLabels = labels
        dayNumbers = numbers
        todayIndex = todayIdx
        recomputeLanes()
        if (sizeChanged) requestLayout()
        invalidate()
    }

    private fun recomputeLanes() {
        lanes.clear()
        laneCounts.clear()
        for (d in 0..6) {
            val dayBlocks = blocks.filter { it.dayIndex == d }.sortedBy { it.startMin }
            val active = mutableListOf<Block>()
            var maxLane = 0
            dayBlocks.forEach { b ->
                active.removeAll { it.endMin <= b.startMin }
                val used = active.mapNotNull { lanes[it.lessonId] }.toSet()
                var lane = 0
                while (used.contains(lane)) lane++
                lanes[b.lessonId] = lane
                active.add(b)
                maxLane = max(maxLane, lane + 1)
            }
            laneCounts[d] = max(maxLane, 1)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val hours = (hourTo - hourFrom).coerceAtLeast(1)
        val h = (headerH + hours * hourHeight).toInt()
        setMeasuredDimension(w, h)
    }

    private fun colWidth(): Float =
        if (width > timeColW) (width - timeColW) / 7f else 1f

    private fun yOf(minutes: Int): Float =
        headerH + (minutes - hourFrom * 60) / 60f * hourHeight

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return
        val cw = colWidth()
        val totalH = headerH + (hourTo - hourFrom) * hourHeight

        if (todayIndex in 0..6) {
            canvas.drawRect(
                timeColW + todayIndex * cw, headerH,
                timeColW + (todayIndex + 1) * cw, totalH, pTodayBg
            )
        }

        for (d in 0..6) {
            val cx = timeColW + d * cw + cw / 2
            pDayText.color = if (d == todayIndex) accent else textHint
            canvas.drawText(dayLabels.getOrElse(d) { "" }, cx, dp(16f), pDayText)
            pDayNum.color = if (d == todayIndex) accent else textMain
            canvas.drawText(dayNumbers.getOrElse(d) { "" }, cx, dp(34f), pDayNum)
        }
        canvas.drawLine(0f, headerH, width.toFloat(), headerH, pGrid)

        for (h in hourFrom..hourTo) {
            val y = headerH + (h - hourFrom) * hourHeight
            canvas.drawLine(timeColW, y, width.toFloat(), y, pGrid)
            if (h < hourTo) {
                canvas.drawText(
                    String.format("%02d:00", h),
                    timeColW - dp(6f), y + dp(12f), pHourText
                )
            }
        }
        for (d in 0..7) {
            val x = timeColW + d * cw
            canvas.drawLine(x, headerH, x, totalH, pGrid)
        }

        blocks.forEach { b ->
            val lane = lanes[b.lessonId] ?: 0
            val lanesTotal = laneCounts[b.dayIndex] ?: 1
            val blockW = (cw - dp(4f)) / lanesTotal
            if (blockW <= dp(6f)) return@forEach

            val left = timeColW + b.dayIndex * cw + dp(2f) + lane * blockW
            val right = left + blockW - dp(2f)
            val top = yOf(b.startMin).coerceAtLeast(headerH + dp(1f))
            val bottom = yOf(b.endMin).coerceAtMost(totalH - dp(1f))
            if (bottom <= top || right <= left) return@forEach

            val rect = RectF(left, top, right, bottom)
            val fill: Int
            val stroke: Int
            val txtColor: Int
            when {
                b.conflict -> { fill = warnBg; stroke = dangerColor; txtColor = dangerColor }
                b.status == 1 || b.status == 3 -> { fill = surface; stroke = greenColor; txtColor = greenColor }
                b.status == 2 -> { fill = surface; stroke = textHint; txtColor = textHint }
                b.isGroup -> { fill = groupBg; stroke = groupAccent; txtColor = groupAccent }
                else -> { fill = surface; stroke = accent; txtColor = accent }
            }
            pFill.color = fill
            canvas.drawRoundRect(rect, dp(8f), dp(8f), pFill)
            pStroke.color = stroke
            canvas.drawRoundRect(rect, dp(8f), dp(8f), pStroke)

            pFill.color = stroke
            canvas.drawRoundRect(RectF(left, top, left + dp(3f), bottom), dp(2f), dp(2f), pFill)

            val textLeft = left + dp(7f)
            val availW = right - textLeft - dp(3f)
            if (availW <= dp(4f)) return@forEach
            pBlockTitle.color = txtColor
            pBlockTime.color = textHint

            val bh = bottom - top
            if (bh > dp(30f)) {
                canvas.drawText(ellipsize(b.time, availW, pBlockTime), textLeft, top + dp(14f), pBlockTime)
                canvas.drawText(ellipsize(b.title, availW, pBlockTitle), textLeft, top + dp(28f), pBlockTitle)
                if (b.conflict && bh > dp(44f)) {
                    pBlockTime.color = dangerColor
                    canvas.drawText("!", textLeft, top + dp(41f), pBlockTime)
                }
            } else if (bh > dp(12f)) {
                canvas.drawText(
                    ellipsize("${b.time} ${b.title}", availW, pBlockTitle),
                    textLeft, top + dp(13f), pBlockTitle
                )
            }
        }

        if (todayIndex in 0..6) {
            val now = java.util.Calendar.getInstance()
            val nowMin = now.get(java.util.Calendar.HOUR_OF_DAY) * 60 +
                    now.get(java.util.Calendar.MINUTE)
            if (nowMin in (hourFrom * 60)..(hourTo * 60)) {
                val y = yOf(nowMin)
                val x1 = timeColW + todayIndex * cw
                canvas.drawLine(x1, y, x1 + cw, y, pNow)
                canvas.drawCircle(x1 + dp(3f), y, dp(3f), pNow)
            }
        }
    }

    private fun ellipsize(text: String, maxW: Float, paint: Paint): String {
        if (maxW <= 0f) return ""
        if (paint.measureText(text) <= maxW) return text
        var t = text
        while (t.isNotEmpty() && paint.measureText("$t…") > maxW) t = t.dropLast(1)
        return if (t.isEmpty()) "" else "$t…"
    }

    private val gestureDetector = GestureDetector(context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                handleTap(e.x, e.y, false)
                return true
            }
            override fun onLongPress(e: MotionEvent) {
                handleTap(e.x, e.y, true)
            }
            override fun onDown(e: MotionEvent): Boolean = true
        })

    private val scaleDetector = ScaleGestureDetector(context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val newH = (hourHeight * d.scaleFactor).coerceIn(dp(30f), dp(140f))
                if (newH != hourHeight) {
                    hourHeight = newH
                    post { requestLayout(); invalidate() }
                }
                return true
            }
        })

    private fun handleTap(x: Float, y: Float, long: Boolean) {
        if (y < headerH || x < timeColW || width == 0) return
        val cw = colWidth()
        val day = ((x - timeColW) / cw).toInt().coerceIn(0, 6)
        val minutes = hourFrom * 60 + ((y - headerH) / hourHeight * 60).toInt()

        val lanesTotal = laneCounts[day] ?: 1
        val blockW = (cw - dp(4f)) / lanesTotal
        if (blockW <= 0f) return
        val relX = x - (timeColW + day * cw + dp(2f))
        val tappedLane = (relX / blockW).toInt().coerceIn(0, lanesTotal - 1)

        val hit = blocks.firstOrNull { b ->
            b.dayIndex == day && minutes >= b.startMin && minutes < b.endMin &&
                    (lanes[b.lessonId] ?: 0) == tappedLane
        }
        if (hit != null) {
            if (long) onBlockLongClick?.invoke(hit.lessonId)
            else onBlockClick?.invoke(hit.lessonId)
        } else if (!long) {
            onEmptyClick?.invoke(day, (minutes / 15) * 15)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        return true
    }
}