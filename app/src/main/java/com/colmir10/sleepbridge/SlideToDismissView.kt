package com.colmir10.sleepbridge

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator

/**
 * v8: 밀어서 기상 완료 — 오터치 방지용 커스텀 슬라이드 (외부 라이브러리 없이 순수 Android View).
 *
 *  - 왼쪽 원형 핸들을 트랙 너비의 [THRESHOLD] (80%) 이상 오른쪽으로 밀면 짧은 진동과 함께
 *    [onDismissed] 가 불린다.
 *  - 80% 에 도달하기 전에 손을 떼면 [ValueAnimator] + OvershootInterpolator 로 왼쪽 탄성 복귀.
 *  - 드래그 진행도에 따라 안내 문구(`밀어서 기상 완료 >>>`)가 서서히 사라진다.
 *  - 접근성: contentDescription·ACTION_CLICK 지원 (화면 낭독 사용자는 한 번에 기상 완료).
 */
class SlideToDismissView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /** 80% 이상 밀어 끝까지 닿았을 때 호출 */
    var onDismissed: (() -> Unit)? = null

    var label: CharSequence = "밀어서 기상 완료 >>>"
        set(value) {
            field = value
            contentDescription = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val inset = 5f * density
    private val borderWidth = 1.5f * density

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF16202C")
        style = Paint.Style.FILL
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC1F6B2B")
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF3C5068")
        style = Paint.Style.STROKE
        strokeWidth = borderWidth
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFF2F6FA")
        style = Paint.Style.FILL
    }
    private val thumbRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF2E9E45")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }
    private val thumbArrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF1B5E20")
        textAlign = Paint.Align.CENTER
        textSize = 24f * density
        typeface = Typeface.DEFAULT_BOLD
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 17f * density
        typeface = Typeface.DEFAULT_BOLD
    }

    private val trackRect = RectF()
    private var leftCenterX = 0f
    private var rightCenterX = 0f
    private var maxTravel = 0f
    private var thumbRadius = 0f
    private var thumbCenterX = 0f

    /** 0.0(왼쪽 끝) .. 1.0(오른쪽 끝) */
    var progress: Float = 0f
        private set

    private var dragging = false
    private var completed = false
    private var crossedThreshold = false
    private var downX = 0f
    private var downThumbX = 0f
    private var animator: ValueAnimator? = null

    init {
        isFocusable = true
        isClickable = true
        contentDescription = label
    }

    val isCompleted: Boolean get() = completed

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val defaultHeight = (76f * density).toInt()
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val h = when (hMode) {
            MeasureSpec.EXACTLY -> MeasureSpec.getSize(heightMeasureSpec)
            MeasureSpec.AT_MOST -> minOf(defaultHeight, MeasureSpec.getSize(heightMeasureSpec))
            else -> defaultHeight
        }
        setMeasuredDimension(w, maxOf(h, defaultHeight))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        trackRect.set(0f, 0f, w.toFloat(), h.toFloat())
        thumbRadius = (h - 2f * inset) / 2f
        leftCenterX = inset + thumbRadius
        rightCenterX = w - inset - thumbRadius
        maxTravel = (rightCenterX - leftCenterX).coerceAtLeast(1f)
        thumbCenterX = leftCenterX + progress * maxTravel
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val h = height.toFloat()
        val w = width.toFloat()
        val radius = h / 2f

        // 트랙
        canvas.drawRoundRect(trackRect, radius, radius, trackPaint)

        // 채워진 진행 영역 (핸들 뒤까지)
        if (progress > 0f) {
            val fillRight = (thumbCenterX + thumbRadius).coerceAtMost(w)
            canvas.save()
            canvas.clipRect(0f, 0f, fillRight, h)
            canvas.drawRoundRect(trackRect, radius, radius, fillPaint)
            canvas.restore()
        }

        // 테두리
        canvas.drawRoundRect(trackRect, radius, radius, borderPaint)

        // 안내 문구 (진행도에 따라 페이드 아웃)
        val alpha = (1f - progress * 1.25f).coerceIn(0f, 1f)
        if (alpha > 0.02f) {
            labelPaint.alpha = (255f * alpha).toInt()
            val baseline = h / 2f - (labelPaint.descent() + labelPaint.ascent()) / 2f
            val textWidth = labelPaint.measureText(label.toString())
            val textLeft = w / 2f - textWidth / 2f
            // 핸들과 겹치면 핸들 오른쪽부터 그리도록 클리핑
            val clipLeft = maxOf(textLeft, thumbCenterX + thumbRadius + 4f * density)
            if (clipLeft < textLeft + textWidth) {
                canvas.save()
                canvas.clipRect(clipLeft, 0f, w, h)
                canvas.drawText(label.toString(), w / 2f, baseline, labelPaint)
                canvas.restore()
            }
        }

        // 원형 핸들
        canvas.drawCircle(thumbCenterX, h / 2f, thumbRadius, thumbPaint)
        canvas.drawCircle(thumbCenterX, h / 2f, thumbRadius - thumbRingPaint.strokeWidth / 2f, thumbRingPaint)
        val arrow = if (completed) "✓" else "→"
        val arrowBaseline = h / 2f - (thumbArrowPaint.descent() + thumbArrowPaint.ascent()) / 2f
        canvas.drawText(arrow, thumbCenterX, arrowBaseline, thumbArrowPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (completed) return true
                animator?.cancel()
                dragging = true
                downX = event.x
                downThumbX = thumbCenterX
                isPressed = true
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!dragging || completed) return true
                val dx = event.x - downX
                setThumbX(downThumbX + dx)
                if (progress >= THRESHOLD && !crossedThreshold) {
                    crossedThreshold = true
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                } else if (progress < THRESHOLD && crossedThreshold) {
                    crossedThreshold = false
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (!dragging) return true
                dragging = false
                isPressed = false
                parent?.requestDisallowInterceptTouchEvent(false)
                if (completed) return true
                if (progress >= THRESHOLD) {
                    complete()
                } else {
                    springBack()
                }
                performClick()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return true
                dragging = false
                isPressed = false
                parent?.requestDisallowInterceptTouchEvent(false)
                if (!completed) springBack()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun setThumbX(x: Float) {
        val clamped = x.coerceIn(leftCenterX, rightCenterX)
        thumbCenterX = clamped
        progress = ((thumbCenterX - leftCenterX) / maxTravel).coerceIn(0f, 1f)
        invalidate()
    }

    private fun springBack() {
        animateProgress(progress, 0f, 280L, OvershootInterpolator(1.3f)) {
            thumbCenterX = leftCenterX
            progress = 0f
            crossedThreshold = false
            invalidate()
        }
    }

    /** 80% 이상 밀었을 때: 끝까지 채우고 진동 → onDismissed */
    private fun complete() {
        if (completed) return
        completed = true
        crossedThreshold = true
        animateProgress(progress, 1f, 120L, DecelerateInterpolator()) {
            thumbCenterX = rightCenterX
            progress = 1f
            invalidate()
            vibrate()
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            onDismissed?.invoke()
        }
    }

    private fun animateProgress(from: Float, to: Float, duration: Long, interpolator: android.animation.TimeInterpolator, end: () -> Unit) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(from, to).apply {
            this.duration = duration
            this.interpolator = interpolator
            addUpdateListener { anim ->
                val p = (anim.animatedValue as Float).coerceIn(0f, 1f)
                progress = p
                thumbCenterX = leftCenterX + maxTravel * p
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    end()
                }
            })
            start()
        }
    }

    private fun vibrate() {
        try {
            val vib = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(70L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(70L)
            }
        } catch (_: Exception) {
        }
    }

    /** 테스트 화면 등에서 다시 밀 수 있게 초기화 */
    fun reset() {
        animator?.cancel()
        animator = null
        dragging = false
        completed = false
        crossedThreshold = false
        progress = 0f
        thumbCenterX = leftCenterX
        invalidate()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.Button"
        info.contentDescription = label
        info.isClickable = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (action == AccessibilityNodeInfo.ACTION_CLICK) {
            if (!completed) complete()
            return true
        }
        return super.performAccessibilityAction(action, arguments)
    }

    companion object {
        /** 기상 완료로 인정하는 최소 진행도 (트랙의 80%) */
        const val THRESHOLD: Float = 0.8f
    }
}
