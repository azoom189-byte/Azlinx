package com.azlinx.app.vnc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View

/**
 * High-performance desktop renderer supporting:
 * - Phone Trackpad Mode (1-finger move, tap left-click, 2-finger tap right-click)
 * - Direct Touch Mode
 * - USB / Bluetooth Mouse & Keyboard on Phone and Xiaomi Mi TV
 * - Mi TV D-Pad Virtual Cursor Mode
 */
class DesktopCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var currentBitmap: Bitmap? = null
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val cursorFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val cursorStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#10B981")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val destRect = RectF()
    var rfbClient: RfbClient? = null
    var trackpadMode: Boolean = true
    var tvDpadCursorMode: Boolean = false

    private var cursorX: Float = 640f
    private var cursorY: Float = 360f
    private var lastTouchX: Float = 0f
    private var lastTouchY: Float = 0f
    private var downTime: Long = 0L
    private var movedDistance: Float = 0f
    private var maxPointerCount: Int = 1

    fun updateFrame(bmp: Bitmap) {
        currentBitmap = bmp
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)
        val bmp = currentBitmap ?: return

        val vw = width.toFloat()
        val vh = height.toFloat()
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        if (vw <= 0 || vh <= 0 || bw <= 0 || bh <= 0) return

        val scale = minOf(vw / bw, vh / bh)
        val drawW = bw * scale
        val drawH = bh * scale
        val left = (vw - drawW) / 2f
        val top = (vh - drawH) / 2f
        destRect.set(left, top, left + drawW, top + drawH)

        canvas.drawBitmap(bmp, null, destRect, bitmapPaint)

        if (trackpadMode || tvDpadCursorMode) {
            val sx = destRect.left + (cursorX / bw) * destRect.width()
            val sy = destRect.top + (cursorY / bh) * destRect.height()
            canvas.drawCircle(sx, sy, 8f, cursorFill)
            canvas.drawCircle(sx, sy, 9f, cursorStroke)
        }
    }

    private fun screenToFb(sx: Float, sy: Float): Pair<Float, Float> {
        val bmp = currentBitmap ?: return Pair(cursorX, cursorY)
        if (destRect.width() <= 0 || destRect.height() <= 0) return Pair(cursorX, cursorY)
        val fx = ((sx - destRect.left) / destRect.width()) * bmp.width
        val fy = ((sy - destRect.top) / destRect.height()) * bmp.height
        return Pair(
            fx.coerceIn(0f, (bmp.width - 1).toFloat()),
            fy.coerceIn(0f, (bmp.height - 1).toFloat())
        )
    }

    fun triggerRightClickAtCursor() {
        val client = rfbClient ?: return
        client.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 4)
        postDelayed({
            client.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 0)
        }, 60)
    }

    fun triggerLeftClickAtCursor() {
        val client = rfbClient ?: return
        client.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 1)
        postDelayed({
            client.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 0)
        }, 60)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val client = rfbClient ?: return true

        if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            val (fx, fy) = screenToFb(event.x, event.y)
            cursorX = fx
            cursorY = fy
            var mask = 0
            if ((event.buttonState and MotionEvent.BUTTON_PRIMARY) != 0) mask = mask or 1
            if ((event.buttonState and MotionEvent.BUTTON_TERTIARY) != 0) mask = mask or 2
            if ((event.buttonState and MotionEvent.BUTTON_SECONDARY) != 0) mask = mask or 4
            client.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), mask)
            invalidate()
            return true
        }

        if (!trackpadMode) {
            val (fx, fy) = screenToFb(event.x, event.y)
            cursorX = fx
            cursorY = fy
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    client.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 1)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    client.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 0)
                }
            }
            invalidate()
            return true
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                downTime = System.currentTimeMillis()
                movedDistance = 0f
                maxPointerCount = 1
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                maxPointerCount = maxOf(maxPointerCount, event.pointerCount)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastTouchX
                val dy = event.y - lastTouchY
                movedDistance += kotlin.math.abs(dx) + kotlin.math.abs(dy)
                lastTouchX = event.x
                lastTouchY = event.y

                if (event.pointerCount >= 2) {
                    if (kotlin.math.abs(dy) > 14f) {
                        val scrollMask = if (dy > 0) 8 else 16
                        client.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), scrollMask)
                        client.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 0)
                    }
                } else {
                    val bmp = currentBitmap
                    val maxW = (bmp?.width ?: 1280) - 1
                    val maxH = (bmp?.height ?: 720) - 1
                    cursorX = (cursorX + dx * 1.45f).coerceIn(0f, maxW.toFloat())
                    cursorY = (cursorY + dy * 1.45f).coerceIn(0f, maxH.toFloat())
                    client.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 0)
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                val elapsed = System.currentTimeMillis() - downTime
                if (movedDistance < 22f && elapsed < 320L) {
                    if (maxPointerCount >= 2) {
                        triggerRightClickAtCursor()
                    } else {
                        triggerLeftClickAtCursor()
                    }
                }
            }
        }
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val client = rfbClient ?: return super.onGenericMotionEvent(event)
        if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            val (fx, fy) = screenToFb(event.x, event.y)
            cursorX = fx
            cursorY = fy
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_MOVE -> {
                    client.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 0)
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_SCROLL -> {
                    val vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                    val mask = if (vScroll > 0) 8 else 16
                    client.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), mask)
                    client.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 0)
                    return true
                }
            }
        }
        return super.onGenericMotionEvent(event)
    }

    fun handleTvDpadKey(keyCode: Int, event: KeyEvent): Boolean {
        val client = rfbClient ?: return false
        val bmp = currentBitmap ?: return false
        val step = 28f
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                cursorX = (cursorX - step).coerceIn(0f, (bmp.width - 1).toFloat())
                client.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 0)
                invalidate()
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                cursorX = (cursorX + step).coerceIn(0f, (bmp.width - 1).toFloat())
                client.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 0)
                invalidate()
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                cursorY = (cursorY - step).coerceIn(0f, (bmp.height - 1).toFloat())
                client.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 0)
                invalidate()
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                cursorY = (cursorY + step).coerceIn(0f, (bmp.height - 1).toFloat())
                client.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 0)
                invalidate()
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER -> {
                if (event.repeatCount > 3) {
                    triggerRightClickAtCursor()
                } else if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    triggerLeftClickAtCursor()
                }
                return true
            }
            KeyEvent.KEYCODE_MENU -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    triggerRightClickAtCursor()
                }
                return true
            }
        }
        return false
    }
}
