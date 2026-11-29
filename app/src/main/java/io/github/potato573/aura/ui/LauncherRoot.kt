package io.github.potato573.aura.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import io.github.potato573.aura.util.dp
import kotlin.math.abs

/**
 * Top-level container. It owns the vertical gestures of the launcher:
 *  - swipe up on home: the drawer follows the finger,
 *  - swipe down in the drawer (when its list is at the top): the drawer follows back down,
 *  - swipe down on home: opens search.
 * Horizontal gestures are left to the [Workspace] pager. Taps and long presses go to the
 * icons as usual because nothing is intercepted until the finger clearly moves vertically.
 */
class LauncherRoot(context: Context) : FrameLayout(context) {

    interface Host {
        /** 0 = home, 1 = drawer fully open. */
        val drawerProgress: Float
        fun isGestureBlocked(): Boolean
        fun isDrawerAtTop(): Boolean
        fun onDrawerDragStart()
        fun onDrawerDrag(progress: Float)
        /** [velocity] in progress units per second (positive = towards open). */
        fun onDrawerDragEnd(velocity: Float)
        fun onSwipeDown()
        /** False when swipe up is set to something other than the drawer. */
        val swipeUpOpensDrawer: Boolean
        fun onSwipeUp()
        fun onPinch()
        /** True when a touch at root ([x], [y]) lands on a widget, which may scroll itself. */
        fun isOnWidget(x: Float, y: Float): Boolean
    }

    var host: Host? = null

    /** Sees every event before the view tree (used by drag and drop). True = consumed. */
    var touchInterceptor: ((MotionEvent) -> Boolean)? = null
    private var childrenCancelled = false

    /** Last touch position in this view's coordinates. */
    var lastTouchX = 0f
        private set
    var lastTouchY = 0f
        private set

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        lastTouchX = ev.x
        lastTouchY = ev.y
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) childrenCancelled = false
        val interceptor = touchInterceptor
        if (interceptor != null && interceptor(ev)) {
            if (!childrenCancelled) {
                // The view that received the press (an icon) must let go of the gesture.
                childrenCancelled = true
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
            }
            return true
        }
        if (childrenCancelled) return true
        return super.dispatchTouchEvent(ev)
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity.toFloat()
    private var downX = 0f
    private var downY = 0f
    private var startProgress = 0f
    private var mode = Mode.NONE
    private var velocityTracker: VelocityTracker? = null

    private enum class Mode { NONE, DRAWER, SWIPE_DOWN, SWIPE_UP, PINCH }

    private var startSpan = 0f
    private var lastSpan = 0f
    private var inSystemZone = false

    private fun span(ev: MotionEvent): Float {
        if (ev.pointerCount < 2) return 0f
        return kotlin.math.hypot(ev.getX(0) - ev.getX(1), ev.getY(0) - ev.getY(1))
    }

    private var onWidget = false

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        val h = host ?: return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                mode = Mode.NONE
                onWidget = h.isOnWidget(ev.x, ev.y)
                // The system's own back/home zone: never fight a system gesture.
                inSystemZone = android.os.Build.VERSION.SDK_INT >= 29 && rootWindowInsets?.let {
                    ev.y > height - it.systemGestureInsets.bottom
                } == true
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().also { it.addMovement(ev) }
                // Catch a drawer that is still animating: the finger takes over immediately.
                val p = h.drawerProgress
                if (p > 0.001f && p < 0.999f && !h.isGestureBlocked()) {
                    beginDrawerDrag(ev)
                    return true
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (ev.pointerCount == 2 && h.drawerProgress < 0.01f && !h.isGestureBlocked()) {
                    mode = Mode.PINCH
                    startSpan = span(ev)
                    lastSpan = startSpan
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(ev)
                if (h.isGestureBlocked() || onWidget || inSystemZone) return false
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (abs(dy) < slop || abs(dy) < abs(dx)) return false
                val p = h.drawerProgress
                if (p < 0.5f) {
                    if (dy < 0) {
                        if (h.swipeUpOpensDrawer) beginDrawerDrag(ev) else {
                            mode = Mode.SWIPE_UP
                            downY = ev.y
                        }
                        return true
                    } else {
                        mode = Mode.SWIPE_DOWN
                        return true
                    }
                } else if (dy > 0 && h.isDrawerAtTop()) {
                    beginDrawerDrag(ev)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocityTracker?.recycle()
                velocityTracker = null
            }
        }
        return false
    }

    private fun beginDrawerDrag(ev: MotionEvent) {
        mode = Mode.DRAWER
        downY = ev.y
        startProgress = host?.drawerProgress ?: 0f
        host?.onDrawerDragStart()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val h = host ?: return false
        if (mode == Mode.NONE) return ev.actionMasked == MotionEvent.ACTION_DOWN
        if (mode == Mode.PINCH) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> if (ev.pointerCount >= 2) lastSpan = span(ev)
                MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val pinched = ev.actionMasked != MotionEvent.ACTION_CANCEL && startSpan > 0f && lastSpan / startSpan < 0.72f
                    mode = Mode.NONE
                    if (pinched) h.onPinch()
                }
            }
            return true
        }
        if (velocityTracker == null) velocityTracker = VelocityTracker.obtain()
        velocityTracker?.addMovement(ev)
        val travel = height.coerceAtLeast(1).toFloat()
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (mode == Mode.DRAWER) {
                val p = (startProgress + (downY - ev.y) / travel).coerceIn(0f, 1f)
                h.onDrawerDrag(p)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val vt = velocityTracker
                vt?.computeCurrentVelocity(1000)
                val vy = vt?.yVelocity ?: 0f
                vt?.recycle()
                velocityTracker = null
                val cancelled = ev.actionMasked == MotionEvent.ACTION_CANCEL
                when (mode) {
                    Mode.DRAWER -> h.onDrawerDragEnd(if (cancelled) 0f else -vy / travel)
                    Mode.SWIPE_DOWN -> {
                        val dy = ev.y - downY
                        if (!cancelled && (dy > dp(56) || vy > minFling * 6)) h.onSwipeDown()
                    }
                    Mode.SWIPE_UP -> {
                        val dy = downY - ev.y
                        if (!cancelled && (dy > dp(56) || -vy > minFling * 6)) h.onSwipeUp()
                    }
                    Mode.PINCH -> Unit
                    Mode.NONE -> Unit
                }
                mode = Mode.NONE
            }
        }
        return true
    }
}
