package jab.gitlife

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import kotlin.math.min

class LilacLoaderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val strokePx = 3.5f * density
    private val rect = RectF()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokePx
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#EAE2FA")
    }

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokePx
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#9B72FF")
    }

    private var rotationAngle = 0f
    private var sweepAngle = 60f
    private var sweepOffset = 0f
    private var progressMode = false
    private var determinateProgress = 0f

    private var rotAnim: ValueAnimator? = null
    private var sweepAnim: ValueAnimator? = null
    private var detAnim: ValueAnimator? = null

    fun setTheme(oled: Boolean) {
        trackPaint.color = if (oled) Color.parseColor("#241C36") else Color.parseColor("#E9DFFB")
        arcPaint.color = if (oled) Color.parseColor("#C2A0FF") else Color.parseColor("#8D63FF")
        invalidate()
    }

    fun setDeterminate(progress: Int) {
        val target = progress.coerceIn(0, 100).toFloat()
        if (!progressMode) {
            progressMode = true
            stopIndeterminate()
        }
        detAnim?.cancel()
        detAnim = ValueAnimator.ofFloat(determinateProgress, target).apply {
            duration = 220L
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                determinateProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun setIndeterminateMode() {
        if (progressMode) {
            detAnim?.cancel()
            progressMode = false
            startIndeterminate()
        }
    }

    private fun startIndeterminate() {
        if (rotAnim?.isRunning == true) return
        rotAnim = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 1350L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                rotationAngle = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        sweepAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1100L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                val f = it.animatedValue as Float
                sweepAngle = 28f + f * 240f
                sweepOffset = f * 120f
            }
            start()
        }
    }

    private fun stopIndeterminate() {
        rotAnim?.cancel()
        sweepAnim?.cancel()
        rotAnim = null
        sweepAnim = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (visibility == VISIBLE && !progressMode) startIndeterminate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopIndeterminate()
        detAnim?.cancel()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isAttachedToWindow && !progressMode) {
            startIndeterminate()
        } else {
            stopIndeterminate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        val pad = strokePx * 0.8f
        val left = (width - size) * 0.5f + pad
        val top = (height - size) * 0.5f + pad
        rect.set(left, top, left + size - pad * 2f, top + size - pad * 2f)
        canvas.drawOval(rect, trackPaint)
        if (progressMode) {
            val sweep = (determinateProgress / 100f) * 360f
            canvas.drawArc(rect, -90f, sweep.coerceAtLeast(4f), false, arcPaint)
        } else {
            canvas.drawArc(rect, rotationAngle + sweepOffset, sweepAngle, false, arcPaint)
        }
    }
}

class LilacLinearLoaderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EAE2FA")
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8D63FF")
    }
    private var phase = 0f
    private var anim: ValueAnimator? = null

    fun setTheme(oled: Boolean) {
        trackPaint.color = if (oled) Color.parseColor("#1C152B") else Color.parseColor("#E9DFFB")
        barPaint.color = if (oled) Color.parseColor("#C2A0FF") else Color.parseColor("#8D63FF")
        invalidate()
    }

    private fun startAnim() {
        if (anim?.isRunning == true) return
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1400L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopAnim() {
        anim?.cancel()
        anim = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (visibility == VISIBLE) startAnim()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopAnim()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isAttachedToWindow) startAnim() else stopAnim()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = h * 0.5f
        canvas.drawRoundRect(0f, 0f, w, h, r, r, trackPaint)

        val p1 = phase
        val s1 = ((p1 - 0.15f) * 1.35f).coerceIn(0f, 1f)
        val e1 = (p1 * 1.45f).coerceIn(0f, 1f)
        if (e1 > s1) {
            canvas.drawRoundRect(s1 * w, 0f, e1 * w, h, r, r, barPaint)
        }

        val p2 = (phase + 0.5f) % 1f
        val s2 = ((p2 - 0.08f) * 1.25f).coerceIn(0f, 1f)
        val e2 = (p2 * 1.35f).coerceIn(0f, 1f)
        if (e2 > s2) {
            canvas.drawRoundRect(s2 * w, 0f, e2 * w, h, r, r, barPaint)
        }
    }
}
