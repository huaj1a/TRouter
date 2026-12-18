package com.huaj1a.trouter.route

import android.app.Activity
import android.content.Context
import android.graphics.Point
import androidx.activity.ComponentActivity
import com.huaj1a.trouter.TROUTER_PROCESSOR_PACKAGE_NAME
import com.huaj1a.trouter.model.RouteRegistry
import com.huaj1a.trouter.route.ext.checkPermission
import com.huaj1a.trouter.ui.BaseModalDialog
import com.huaj1a.trouter.utils.ClassUtils
import com.huaj1a.trouter.utils.Logger
import com.huaj1a.trouter.window.ModalType
import com.huaj1a.trouter.window.WindowsManager
import java.lang.ref.WeakReference

/**
 * Description: TRouter entrance
 *
 * @Author: huaj1a
 * @Date: 2025/7/24
 */
class TRouter private constructor() {
    
    /**
     * must be activity context, create dialog need to this
     */
    internal var context: WeakReference<Activity>? = null
    internal var builder: TRouterBuilder? = null
    
    private var lifecycleObserver: TRouterLifecycleObserver? = null
    private val windowsManager = WindowsManager()
    
    /**
     * If your activity does not have a lifecycle, 
     * please call release() in activity.onDestroy(), 
     * otherwise it will cause memory leaks
     * 
     * @param activity
     */
    fun init(activity: Activity) {
        context = WeakReference(activity)
        windowsManager.init(activity)
        if (activity is ComponentActivity) {
            lifecycleObserver = TRouterLifecycleObserver()
            activity.lifecycle.addObserver(lifecycleObserver!!)
        }
        val classMap = ClassUtils.getFileNameByPackageName(activity, TROUTER_PROCESSOR_PACKAGE_NAME)
        if (classMap.isEmpty()) {
            logger?.w("trouter init: route map is null")
        } else {
            logger?.w("trouter init: route size 【${classMap.size}】")
            classMap.forEach {
                Class.forName(it).newInstance()
            }
        }
        logger?.i("trouter init finish")
    }

    fun build(path: String): TRouter {
        builder = TRouterBuilder(
            path = path
        )
        return this
    }

    fun build(builder: TRouterBuilder): TRouter {
        this.builder = builder
        return this
    }

    fun checkBuild() {
        if (builder == null)
            throw RuntimeException("TRouter error: must build first")
    }

    fun withPosition(position: Point): TRouter {
        checkBuild()
        builder?.position = position
        return this
    }

    fun withBundle(key: String, value: Any): TRouter {
        checkBuild()
        if (builder?.bundle == null)
            builder?.bundle = TRouterBundle()
        builder?.bundle?.put(key, value)
        return this
    }

    fun withModalType(modalType: ModalType): TRouter {
        checkBuild()
        builder?.modalType = modalType
        return this
    }

    fun withDragEnable(enable: Boolean): TRouter {
        checkBuild()
        builder?.dragEnable = enable
        return this
    }

    fun withDoubleClick(enable: Boolean): TRouter {
        checkBuild()
        builder?.doubleDismiss = enable
        return this
    }

    fun withAnimation(animation: Int): TRouter {
        checkBuild()
        builder?.animation = animation
        return this
    }

    fun permissionListener(permissionListener: TRouterPermissionListener): TRouter {
        checkBuild()
        builder?.permissionListener = permissionListener
        return this
    }
    
    fun navigation() {
        checkBuild()
        if (context == null || context?.get() == null) {
            logger?.e("navigation: context is null")
            return
        }
        if (builder?.path == null) {
            logger?.e("navigation: route path is null")
            return
        }
        
        if (windowsManager.checkOpen(builder!!.path!!)) {
            logger?.i("navigation: [${builder!!.path}] already open, bring to front")
            windowsManager.bringToFront(builder!!.path!!)
            builder = null
            return
        }
        
        val routeMeta = RouteRegistry.getInstance().get(builder!!.path!!)
        if (routeMeta == null) {
            logger?.e("navigation: [${builder!!.path}] route meta is null")
            return
        } else if (!checkPermission(routeMeta.getPermissions())) {
            logger?.w("navigation: [${builder!!.path}] permission check failed")
            return
        }
        
        val className = routeMeta.className
        val packageName = routeMeta.packageName
        try {
            val _class = Class.forName("${packageName}.${className}")
            val constructor = builder?.bundle?.let {
                _class.getConstructor(Context::class.java, TRouterBundle::class.java)
            } ?: _class.getConstructor(Context::class.java)
            val dialog = builder?.bundle?.let {
                constructor.newInstance(context!!.get(), it)
            } ?: constructor.newInstance(context!!.get())

            if (dialog !is BaseModalDialog) {
                logger?.e("navigation: dialog is error type")
                return
            }
            dialog.height =
                if (routeMeta.height <= 1f) {
                    (windowsManager.screenHeight * routeMeta.height).toInt()
                } else {
                    (windowsManager.density * routeMeta.height).toInt()
                }
            dialog.width =
                if (routeMeta.width <= 1f) {
                    (windowsManager.screenWidth * routeMeta.width).toInt()
                } else {
                    (windowsManager.density * routeMeta.width).toInt()
                }
            dialog.position = builder!!.position
            windowsManager.openWindow(builder!!, dialog)
        } catch (e: Exception) {
            logger?.e(e.stackTraceToString())
        } finally {
            builder = null
        }
    }

    fun globalAnimation(animation: Int) {
        windowsManager.anim = animation
    }
    
    fun removeWindow(className: String) {
        windowsManager.remove(className)
    }

    internal fun isTopWindow(dialog: BaseModalDialog): Boolean {
        return windowsManager.isTop(dialog)
    }

    internal fun getWindowStackRevision(): Long {
        return windowsManager.getStackRevision()
    }

    internal fun bringToFront(dialog: BaseModalDialog) {
        windowsManager.bringToFront(dialog)
    }

    internal fun updateDragGhost(dialog: BaseModalDialog, x: Int, y: Int) {
        windowsManager.updateDragGhost(dialog, x, y)
    }

    internal fun finishTouchBringToFront(dialog: BaseModalDialog, touchDownRevision: Long) {
        windowsManager.finishTouchBringToFront(dialog, touchDownRevision)
    }

    internal fun clearGhost(dialog: BaseModalDialog) {
        windowsManager.clearGhost(dialog)
    }
    
    fun release() {
        windowsManager.release()
        lifecycleObserver?.let { observer ->
            (context?.get() as? ComponentActivity)
                ?.lifecycle
                ?.removeObserver(observer)
        }
        context = null
    }
    
    companion object {
        private var instance: TRouter? = null
        internal var logger: Logger? = null
        
        fun getInstance(): TRouter {
            return instance ?: synchronized(this) {
                instance ?: TRouter().also { 
                    instance = it
                }
            }
        }
        
        fun release() {
            instance?.release()
            instance = null
            logger = null
        }
        
        fun openLog() {
            logger = Logger()
        }
        
        fun openLogStackTrace() {
            logger?.isShowStackTrace = true
        }
    }
}