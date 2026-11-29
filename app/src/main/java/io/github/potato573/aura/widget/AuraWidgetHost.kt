package io.github.potato573.aura.widget

import android.annotation.SuppressLint
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.hypot

/**
 * AURA's widget host. Every widget view it creates watches for a long press itself, because
 * the widget's own buttons and lists would otherwise swallow the touch.
 */
class AuraWidgetHost(context: Context) : AppWidgetHost(context.applicationContext, HOST_ID) {

    var onProvidersChanged: (() -> Unit)? = null

    override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
        LauncherWidgetView(context)

    override fun onProvidersChanged() {
        onProvidersChanged?.invoke()
    }

    /** Some systems throw here (e.g. too many widgets for the binder); the home must survive it. */
    fun startSafely() = guard { startListening() }

    fun stopSafely() = guard { stopListening() }

    fun deleteSafely(id: Int) = guard { deleteAppWidgetId(id) }

    private inline fun guard(block: () -> Unit) {
        try {
            block()
        } catch (e: RuntimeException) {
            Log.w("AuraWidgets", "Widget host call failed", e)
        }
    }

    companion object {
        const val HOST_ID = 0x4155
    }
}

/** A widget on the home screen. A long press anywhere on it opens the edit frame. */
@SuppressLint("ViewConstructor")
class LauncherWidgetView(context: Context) : AppWidgetHostView(context) {

    var onLongPress: ((LauncherWidgetView) -> Unit)? = null

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var fired = false
    private val longPress = Runnable {
        fired = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onLongPress?.invoke(this)
    }

    init {
        isLongClickable = true
        // TalkBack's "long press" action ends up here.
        setOnLongClickListener {
            onLongPress?.invoke(this)
            true
        }
    }

    private fun track(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                fired = false
                downX = ev.x
                downY = ev.y
                removeCallbacks(longPress)
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (hypot(ev.x - downX, ev.y - downY) > slop) removeCallbacks(longPress)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        track(ev)
        // After a long press the rest of the gesture belongs to the launcher, not the widget.
        return fired
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked != MotionEvent.ACTION_DOWN) track(ev)
        return true
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(longPress)
    }
}
