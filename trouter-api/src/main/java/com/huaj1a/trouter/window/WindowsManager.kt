package com.huaj1a.trouter.window

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Choreographer
import android.view.Gravity
import android.view.PixelCopy
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import android.widget.ImageView
import com.huaj1a.trouter.R
import com.huaj1a.trouter.route.TRouter
import com.huaj1a.trouter.route.TRouterBuilder
import com.huaj1a.trouter.ui.BaseModalDialog
import java.lang.ref.WeakReference

/**
 * Description: window manager
 *
 * @Author: huaj1a
 * @Date: 2025/7/24
 */
internal class WindowsManager {

    private class GhostOverlay(
        val windowManager: WindowManager,
        val view: ImageView,
        val params: WindowManager.LayoutParams,
        var hasDrawnFirstFrame: Boolean = false,
        var isSwapping: Boolean = false,
        var timeoutRunnable: Runnable? = null
    )
    
    var screenHeight = 0
    var screenWidth = 0
    var density = 0f
    var anim: Int = R.style.TRouter_Anim_Fade
    
    private val mainHandler = Handler(Looper.getMainLooper())
    private val dialogStack = LinkedHashMap<String, BaseModalDialog>(15)
    private var stackRevision: Long = 0L
    private val activeGhosts = HashMap<BaseModalDialog, GhostOverlay>()
    private val pendingDragDialogs = HashSet<BaseModalDialog>()

    /**
     * init
     * 
     * @param activity
     */
    fun init(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            activity.windowManager.currentWindowMetrics.bounds.apply {
                screenHeight = height()
                screenWidth = width()
            }
            this.density = activity.resources.displayMetrics.density
        } else {
            val displayMetrics = DisplayMetrics()
            activity.windowManager.defaultDisplay.getMetrics(displayMetrics)
            displayMetrics.apply {
                screenHeight = heightPixels
                screenWidth = widthPixels
            }
            this.density = activity.resources.displayMetrics.density
        }
        TRouter.logger?.i("window init, screenHeight[${screenHeight}], screenWidth[${screenWidth}], density[${density}]")
    }

    /**
     * open window
     * 
     * @param builder
     * @param dialog
     */
    fun openWindow(
        builder: TRouterBuilder,
        dialog: BaseModalDialog
    ) {
        val window = dialog.window
        if (window == null) {
            return
        }
        TRouter.logger?.i("${builder.path}: height[${dialog.height}], width[${dialog.width}]")
        val windowAnimationsRes = builder.animation ?: anim
        dialog.savedWindowAnimations = windowAnimationsRes
        window.apply {
            attributes = attributes.apply {
                if (builder.position == null) {
                    gravity = Gravity.CENTER or Gravity.TOP
                    y = (screenHeight - dialog.height) / 2
                } else {
                    gravity = Gravity.START or Gravity.TOP
                    x = builder.position!!.x
                    y = builder.position!!.y
                }
                
                windowAnimations = windowAnimationsRes
            }
            decorView.setOnTouchListener(
                WindowTouchListener(
                    screenHeight = screenHeight,
                    screenWidth = screenWidth,
                    builder = builder, 
                    dialog = WeakReference(dialog)
                )
            )
            
            // modal setting
            if (builder.modalType == ModalType.MODAL) {
                clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                addFlags(
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                )
                setDimAmount(0f)
            }

            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(dialog.width, dialog.height)
        }
        synchronized(dialogStack) {
            val key = builder.path!!
            dialogStack.remove(key)
            dialogStack[key] = dialog
            stackRevision++
        }
        dialog.show()
    }

    fun isTop(dialog: BaseModalDialog): Boolean = synchronized(dialogStack) {
        dialogStack.values.lastOrNull { it.isShowing } === dialog
    }

    fun getStackRevision(): Long = synchronized(dialogStack) {
        stackRevision
    }

    fun bringToFront(key: String) {
        val dialog = synchronized(dialogStack) { dialogStack[key] } ?: return
        bringToFront(dialog)
    }

    fun bringToFront(dialog: BaseModalDialog) = runOnMainThread {
        if (dialog.isBringingToFront || isTop(dialog)) {
            return@runOnMainThread
        }
        val window = dialog.window ?: return@runOnMainThread
        val decorView = window.decorView
        if (!canAttachWindow(dialog, decorView)) {
            return@runOnMainThread
        }

        val expectedRevision = getStackRevision()
        dialog.isBringingToFront = true
        decorView.post {
            if (isTop(dialog) || !canAttachWindow(dialog, decorView) || getStackRevision() != expectedRevision) {
                dialog.isBringingToFront = false
                return@post
            }
            startGhostCapture(dialog, window, decorView, expectedRevision)
        }
    }

    fun updateDragGhost(dialog: BaseModalDialog, x: Int, y: Int) = runOnMainThread {
        if (!dialog.isShowing || isTop(dialog)) {
            return@runOnMainThread
        }
        val overlay = activeGhosts[dialog]
        if (overlay != null) {
            if (overlay.isSwapping) return@runOnMainThread
            overlay.params.x = x
            overlay.params.y = y
            try {
                if (overlay.view.isAttachedToWindow) {
                    overlay.windowManager.updateViewLayout(overlay.view, overlay.params)
                }
            } catch (e: Exception) {
                TRouter.logger?.w("updateDragGhost failed: ${e.message}")
            }
            return@runOnMainThread
        }

        if (dialog.isBringingToFront) {
            return@runOnMainThread
        }
        val window = dialog.window ?: return@runOnMainThread
        val decorView = window.decorView
        if (!canAttachWindow(dialog, decorView)) {
            return@runOnMainThread
        }

        val expectedRevision = getStackRevision()
        pendingDragDialogs.add(dialog)
        dialog.isBringingToFront = true
        startGhostCapture(dialog, window, decorView, expectedRevision)
    }

    fun finishTouchBringToFront(dialog: BaseModalDialog, touchDownRevision: Long) = runOnMainThread {
        pendingDragDialogs.remove(dialog)
        if (touchDownRevision >= 0L && getStackRevision() != touchDownRevision) {
            // Another dialog was opened or brought to front during this touch (e.g. from onClick).
            clearGhost(dialog)
            return@runOnMainThread
        }
        if (isTop(dialog)) {
            clearGhost(dialog)
            return@runOnMainThread
        }
        val window = dialog.window ?: run {
            clearGhost(dialog)
            return@runOnMainThread
        }
        val decorView = window.decorView
        if (!canAttachWindow(dialog, decorView)) {
            clearGhost(dialog)
            return@runOnMainThread
        }

        val overlay = activeGhosts[dialog]
        if (overlay != null) {
            if (overlay.hasDrawnFirstFrame) {
                completeGhostSwap(dialog, window, decorView, overlay)
            } else {
                // Ensure ghost cannot stay stuck if onDraw never fires (e.g. screen off).
                scheduleGhostTimeout(dialog, overlay)
            }
            return@runOnMainThread
        }

        if (dialog.isBringingToFront) {
            // Snapshot capture from drag start is still in flight; its callback will
            // observe !pendingDragDialogs.contains(dialog) and complete the swap.
            return@runOnMainThread
        }

        bringToFront(dialog)
    }

    private fun startGhostCapture(
        dialog: BaseModalDialog,
        window: Window,
        decorView: View,
        expectedRevision: Long
    ) {
        captureSnapshot(window, decorView) { snapshot ->
            if (isTop(dialog) || !canAttachWindow(dialog, decorView) || getStackRevision() != expectedRevision) {
                snapshot?.recycle()
                pendingDragDialogs.remove(dialog)
                dialog.isBringingToFront = false
                return@captureSnapshot
            }
            val wm = window.windowManager
            if (wm == null) {
                snapshot?.recycle()
                pendingDragDialogs.remove(dialog)
                dialog.isBringingToFront = false
                return@captureSnapshot
            }
            if (snapshot == null) {
                if (pendingDragDialogs.contains(dialog)) {
                    // Keep touch stream alive while dragging; swap on finger up.
                    dialog.isBringingToFront = false
                } else {
                    try {
                        swapDecorView(dialog, window, decorView, wm)
                    } catch (e: Exception) {
                        TRouter.logger?.e("bringToFront failed: ${e.stackTraceToString()}")
                    } finally {
                        dialog.isBringingToFront = false
                    }
                }
                return@captureSnapshot
            }

            var addedToWindow = false
            try {
                val ghostView = ImageView(dialog.context).apply {
                    setBackgroundColor(Color.TRANSPARENT)
                    scaleType = ImageView.ScaleType.FIT_XY
                    setImageBitmap(snapshot)
                }
                val wasHardwareAccelerated = decorView.isHardwareAccelerated
                val ghostParams = WindowManager.LayoutParams().apply {
                    copyFrom(window.attributes)
                    width = decorView.width
                    height = decorView.height
                    format = PixelFormat.TRANSLUCENT
                    windowAnimations = 0
                    dimAmount = 0f
                    flags = (flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()) or
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        if (wasHardwareAccelerated) WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED else 0
                }
                wm.addView(ghostView, ghostParams)
                addedToWindow = true

                val overlay = GhostOverlay(wm, ghostView, ghostParams)
                activeGhosts[dialog] = overlay

                if (!pendingDragDialogs.contains(dialog)) {
                    scheduleGhostTimeout(dialog, overlay)
                }

                onAfterFirstFrame(ghostView) {
                    if (activeGhosts[dialog] !== overlay) return@onAfterFirstFrame
                    overlay.hasDrawnFirstFrame = true
                    if (!canAttachWindow(dialog, decorView) || getStackRevision() != expectedRevision) {
                        clearGhostInternal(dialog, expectedOverlay = overlay)
                        return@onAfterFirstFrame
                    }
                    if (!pendingDragDialogs.contains(dialog)) {
                        completeGhostSwap(dialog, window, decorView, overlay)
                    }
                }
            } catch (e: Exception) {
                TRouter.logger?.e("bringToFront ghost failed: ${e.stackTraceToString()}")
                val stillDragging = pendingDragDialogs.contains(dialog)
                clearGhost(dialog)
                if (!addedToWindow && !snapshot.isRecycled) {
                    snapshot.recycle()
                }
                if (!stillDragging && canAttachWindow(dialog, decorView) && getStackRevision() == expectedRevision) {
                    try {
                        swapDecorView(dialog, window, decorView, wm)
                    } catch (swapError: Exception) {
                        TRouter.logger?.e("bringToFront fallback failed: ${swapError.stackTraceToString()}")
                    }
                }
            }
        }
    }

    private fun completeGhostSwap(
        dialog: BaseModalDialog,
        window: Window,
        decorView: View,
        overlay: GhostOverlay
    ) {
        if (overlay.isSwapping) return
        overlay.isSwapping = true
        scheduleGhostTimeout(dialog, overlay)

        decorView.post {
            if (!canAttachWindow(dialog, decorView) || activeGhosts[dialog] !== overlay) {
                clearGhostInternal(dialog, expectedOverlay = overlay)
                return@post
            }
            try {
                swapDecorView(dialog, window, decorView, overlay.windowManager)
                onAfterFirstFrame(decorView) {
                    clearGhostInternal(dialog, expectedOverlay = overlay)
                }
            } catch (e: Exception) {
                TRouter.logger?.e("bringToFront swap failed: ${e.stackTraceToString()}")
                clearGhostInternal(dialog, expectedOverlay = overlay)
            }
        }
    }

    private fun scheduleGhostTimeout(
        dialog: BaseModalDialog,
        overlay: GhostOverlay,
        delayMs: Long = 300L
    ) {
        overlay.timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        val timeoutRunnable = Runnable { clearGhostInternal(dialog, expectedOverlay = overlay) }
        overlay.timeoutRunnable = timeoutRunnable
        mainHandler.postDelayed(timeoutRunnable, delayMs)
    }

    fun clearGhost(dialog: BaseModalDialog) {
        clearGhostInternal(dialog, expectedOverlay = null)
    }

    private fun clearGhostInternal(dialog: BaseModalDialog, expectedOverlay: GhostOverlay?) = runOnMainThread {
        val overlay = if (expectedOverlay != null) {
            if (activeGhosts[dialog] !== expectedOverlay) {
                return@runOnMainThread
            }
            activeGhosts.remove(dialog)
        } else {
            activeGhosts.remove(dialog)
        }
        pendingDragDialogs.remove(dialog)
        if (overlay != null) {
            overlay.timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            overlay.timeoutRunnable = null
            try {
                if (overlay.view.isAttachedToWindow) {
                    overlay.windowManager.removeViewImmediate(overlay.view)
                }
            } catch (e: Exception) {
                TRouter.logger?.w("clearGhost remove failed: ${e.message}")
            }
            // Drop bitmap reference without manual recycle() so RenderThread never reads a recycled bitmap on API 26+.
            overlay.view.setImageDrawable(null)
        }
        dialog.isBringingToFront = false
    }

    private fun swapDecorView(
        dialog: BaseModalDialog,
        window: Window,
        decorView: View,
        wm: WindowManager
    ) {
        if (!canAttachWindow(dialog, decorView)) {
            return
        }
        val wasHardwareAccelerated = decorView.isHardwareAccelerated
        val params = WindowManager.LayoutParams().apply {
            copyFrom(window.attributes)
            windowAnimations = 0
            if (wasHardwareAccelerated) {
                flags = flags or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
            }
        }
        window.attributes = params
        wm.removeViewImmediate(decorView)
        wm.addView(decorView, window.attributes)

        synchronized(dialogStack) {
            val key = dialogStack.entries.firstOrNull { it.value === dialog }?.key
            if (key != null) {
                dialogStack.remove(key)
                dialogStack[key] = dialog
            }
            stackRevision++
        }
    }

    private fun canAttachWindow(dialog: BaseModalDialog, decorView: View): Boolean {
        return dialog.isShowing && decorView.isAttachedToWindow && isHostActivityValid(dialog)
    }

    private fun isHostActivityValid(dialog: BaseModalDialog): Boolean {
        var ctx: Context? = dialog.context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) {
                return !ctx.isFinishing && !ctx.isDestroyed
            }
            ctx = ctx.baseContext
        }
        return true
    }

    private inline fun runOnMainThread(crossinline action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post { action() }
        }
    }

    private fun captureSnapshot(
        window: Window,
        decorView: View,
        onResult: (Bitmap?) -> Unit
    ) {
        val width = decorView.width
        val height = decorView.height
        if (width <= 0 || height <= 0) {
            onResult(null)
            return
        }
        val bitmap = try {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        } catch (e: Throwable) {
            TRouter.logger?.w("captureSnapshot createBitmap failed: ${e.message}")
            onResult(null)
            return
        }
        try {
            PixelCopy.request(
                window,
                bitmap,
                { copyResult ->
                    if (copyResult == PixelCopy.SUCCESS) {
                        onResult(bitmap)
                    } else {
                        onResult(fallbackSoftwareDraw(decorView, bitmap))
                    }
                },
                mainHandler
            )
        } catch (e: Exception) {
            TRouter.logger?.w("PixelCopy failed, fallback to software draw: ${e.message}")
            onResult(fallbackSoftwareDraw(decorView, bitmap))
        }
    }

    private fun fallbackSoftwareDraw(decorView: View, bitmap: Bitmap): Bitmap? {
        return try {
            bitmap.eraseColor(Color.TRANSPARENT)
            val canvas = Canvas(bitmap)
            decorView.draw(canvas)
            bitmap
        } catch (e: Throwable) {
            TRouter.logger?.w("software snapshot failed: ${e.message}")
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
            null
        }
    }

    private fun onAfterFirstFrame(view: View, action: () -> Unit) {
        var fired = false
        val listener = object : ViewTreeObserver.OnDrawListener {
            override fun onDraw() {
                if (fired) return
                fired = true
                view.post {
                    if (view.viewTreeObserver.isAlive) {
                        view.viewTreeObserver.removeOnDrawListener(this)
                    }
                }
                Choreographer.getInstance().postFrameCallback {
                    action()
                }
            }
        }
        if (view.viewTreeObserver.isAlive) {
            view.viewTreeObserver.addOnDrawListener(listener)
            view.invalidate()
        } else {
            Choreographer.getInstance().postFrameCallback { action() }
        }
    }

    /**
     * check dialog open
     * 
     * @param key
     * @return false: not open; true: opening
     */
    fun checkOpen(key: String): Boolean {
        val dialog = synchronized(dialogStack) {
            if (!dialogStack.containsKey(key)) {
                return false
            }
            dialogStack[key]
        }
        if (dialog == null) {
            synchronized(dialogStack) { dialogStack.remove(key) }
            return false
        } 
        if (dialog.isShowing) {
            return true
        }
        dialog.dismiss()
        synchronized(dialogStack) { dialogStack.remove(key) }
        return false
    }
    
    fun remove(className: String) {
        synchronized(dialogStack) {
            dialogStack.entries.removeIf { it.value.javaClass.simpleName == className }
        }
    }
    
    fun release() = runOnMainThread {
        val dialogs = synchronized(dialogStack) {
            val copy = dialogStack.values.toList()
            dialogStack.clear()
            stackRevision++
            copy
        }
        dialogs.forEach {
            clearGhost(it)
            it.dismiss()
        }
        activeGhosts.keys.toList().forEach {
            clearGhost(it)
        }
        pendingDragDialogs.clear()
    }

}