package com.huaj1a.trouter.ui

import android.content.Context
import android.graphics.Point
import android.view.MotionEvent
import androidx.activity.ComponentDialog
import com.huaj1a.trouter.route.TRouter
import com.huaj1a.trouter.route.TRouterBundle

/**
 * Description: base modal dialog
 *
 * @Author: huaj1a
 * @Date: 2025/7/24
 */
abstract class BaseModalDialog(
    context: Context, 
    bundleParam: TRouterBundle ?= null
) : ComponentDialog(context) {
    
    var height: Int = 0
    var width: Int = 0
    var position: Point? = null
    var bundle: TRouterBundle? = bundleParam

    internal var savedWindowAnimations: Int = 0
    internal var isBringingToFront: Boolean = false
    internal var pendingBringToFront: Boolean = false
    internal var touchDownStackRevision: Long = -1L

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            val router = TRouter.getInstance()
            pendingBringToFront = !router.isTopWindow(this)
            touchDownStackRevision = if (pendingBringToFront) router.getWindowStackRevision() else -1L
        }
        val handled = super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (pendingBringToFront) {
                pendingBringToFront = false
                val revision = touchDownStackRevision
                touchDownStackRevision = -1L
                TRouter.getInstance().finishTouchBringToFront(this, revision)
            }
        }
        return handled
    }

    override fun dismiss() {
        pendingBringToFront = false
        touchDownStackRevision = -1L
        TRouter.getInstance().clearGhost(this)
        if (savedWindowAnimations != 0) {
            window?.let { win ->
                if (win.attributes.windowAnimations == 0) {
                    win.attributes = win.attributes.apply {
                        windowAnimations = savedWindowAnimations
                    }
                }
            }
        }
        super.dismiss()
        TRouter.getInstance().removeWindow(javaClass.simpleName)
    }
}