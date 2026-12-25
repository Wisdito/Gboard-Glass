package com.wisdito.gboardglass.hook

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.inputmethodservice.InputMethodService
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import com.wisdito.gboardglass.config.Contract
import com.wisdito.gboardglass.config.GlassConfig
import com.wisdito.gboardglass.config.Profile
import com.wisdito.gboardglass.config.withPercent
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.lang.ref.WeakReference
import java.util.function.Consumer
import kotlin.concurrent.thread

/** Reports zero size so it never changes the IME window height; it is laid out by hand. */
private class GlassLayer(context: Context) : View(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), 0)
    }
}

object ImeController : SensorEventListener {
    private const val TAG = "GboardGlass"
    private const val CACHE = "gboard_glass_cache"

    private val handler = Handler(Looper.getMainLooper())
    private var serviceRef = WeakReference<InputMethodService>(null)
    private var inputRef = WeakReference<View>(null)
    private var observedRef = WeakReference<View>(null)
    private var config = GlassConfig.defaults()
    private var version = 0
    private var receiver: BroadcastReceiver? = null
    private var blurListener: Consumer<Boolean>? = null
    private var blurEnabled = true
    private var layer: GlassLayer? = null
    private var glass: GlassDrawable? = null
    private var viewBlur = false
    private var layerStamp = ""
    private var windowStamp = ""
    private var visibleTop = -1
    private var shown = false
    private var styled = false
    private var pending = false
    private var sensorOn = false
    private var tiltX = 0f
    private var tiltY = 0f
    private val insetHooked = HashSet<Class<*>>()

    private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
        positionLayer()
        schedule()
    }

    private fun isNight(context: Context) =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES

    private fun window(): Window? = serviceRef.get()?.window?.window

    fun onCreate(service: InputMethodService) {
        serviceRef = WeakReference(service)
        hookInsets(service.javaClass)
        cache(service).getString("config", null)?.let { GlassConfig.parseOrNull(it) }?.let { config = it }
        register(service)
        fetchConfig(service)
    }

    fun onDestroy(service: InputMethodService) {
        stopSensor()
        receiver?.let { runCatching { service.unregisterReceiver(it) } }
        receiver = null
        blurListener?.let {
            runCatching { service.getSystemService(WindowManager::class.java)?.removeCrossWindowBlurEnabledListener(it) }
        }
        blurListener = null
        observedRef.get()?.viewTreeObserver?.removeOnGlobalLayoutListener(layoutListener)
        observedRef.clear()
        layer = null
        styled = false
        windowStamp = ""
        layerStamp = ""
    }

    fun onInputView(view: View) {
        inputRef = WeakReference(view)
        schedule()
    }

    fun onShown() {
        val service = serviceRef.get() ?: return
        val decor = window()?.decorView ?: return
        val first = !shown
        shown = true
        if (observedRef.get() !== decor) {
            decor.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
            observedRef = WeakReference(decor)
        }
        if (blurListener == null) {
            val listener = Consumer<Boolean> {
                blurEnabled = it
                version++
                schedule()
            }
            blurListener = listener
            runCatching {
                service.getSystemService(WindowManager::class.java)
                    ?.addCrossWindowBlurEnabledListener(service.mainExecutor, listener)
            }
        }
        if (first) {
            fetchConfig(service)
            val profile = config.active(isNight(service))
            if (config.enabled && profile.bool("openSpring")) {
                inputRef.get()?.let {
                    it.translationY = 56f * it.resources.displayMetrics.density
                    it.animate().translationY(0f).setDuration(420).setInterpolator(SpringInterpolator()).start()
                }
            }
            updateSensor(profile)
        }
        schedule()
    }

    fun onHidden() {
        shown = false
        stopSensor()
    }

    fun onConfigurationChanged() {
        version++
        visibleTop = -1
        schedule()
    }

    fun onPressed(view: View, pressed: Boolean) {
        if (!shown || !config.enabled || !KeyStyler.isKey(view)) return
        val profile = config.active(isNight(view.context))
        if (profile.bool("pressAnim")) {
            if (pressed) {
                view.animate().scaleX(0.92f).scaleY(0.92f).setInterpolator(null).setDuration(40).start()
            } else {
                view.animate().scaleX(1f).scaleY(1f).setInterpolator(SpringInterpolator()).setDuration(240).start()
            }
        }
        if (pressed && profile.bool("haptics")) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    fun onPopup(content: View) {
        val service = serviceRef.get() ?: return
        if (!shown || !config.enabled) return
        val night = isNight(service)
        val profile = config.active(night)
        if (!profile.bool("popups")) return
        // Posted so the popup has a size; large panels are skipped.
        content.post { KeyStyler.stylePopup(content, Style(profile, night, service, "popup$version")) }
    }

    private fun schedule() {
        if (pending) return
        pending = true
        handler.post {
            pending = false
            runCatching { apply() }.onFailure { XposedBridge.log("$TAG apply: $it") }
        }
    }

    private fun apply() {
        val service = serviceRef.get() ?: return
        val window = window() ?: return
        val decor = window.decorView as? ViewGroup ?: return
        if (decor.width == 0) return
        if (!config.enabled) {
            // Once only: clearing window flags triggers another layout pass.
            if (styled) disable(window)
            styled = false
            return
        }
        styled = true
        val night = isNight(service)
        val profile = config.active(night)
        val style = Style(profile, night, service, "$version|$night")
        updateLayer(service, decor, profile, style)
        applyWindow(window, profile, style)
        val top = keyboardTop(decor)
        KeyStyler.apply(decor, layer, inputRef.get(), if (top < decor.height) top else 0, style)
    }

    private fun disable(window: Window) {
        layer?.let { (it.parent as? ViewGroup)?.removeView(it) }
        layer = null
        layerStamp = ""
        windowStamp = ""
        window.setBackgroundBlurRadius(0)
        window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        stopSensor()
        KeyStyler.restore()
    }

    private fun keyboardTop(decor: View): Int {
        if (visibleTop >= 0 && visibleTop <= decor.height) return visibleTop
        val input = inputRef.get() ?: return decor.height
        if (input.height > decor.resources.displayMetrics.heightPixels * 0.75f) return decor.height
        val location = IntArray(2)
        input.getLocationInWindow(location)
        return location[1].coerceIn(0, decor.height)
    }

    private fun positionLayer() {
        val view = layer ?: return
        val decor = view.parent as? View ?: return
        val top = keyboardTop(decor)
        if (view.top != top || view.bottom != decor.height || view.width != decor.width) {
            view.layout(0, top, decor.width, decor.height)
        }
    }

    private fun updateLayer(service: InputMethodService, decor: ViewGroup, profile: Profile, style: Style) {
        var view = layer
        if (view == null || view.parent !== decor) {
            (view?.parent as? ViewGroup)?.removeView(view)
            view = GlassLayer(service)
            decor.addView(view, 0, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, 0))
            layer = view
            layerStamp = ""
        }
        positionLayer()
        val stamp = "${style.stamp}|$blurEnabled"
        if (stamp == layerStamp || !view.isAttachedToWindow) return
        layerStamp = stamp

        val radius = profile.int("bgRadius") * style.density
        var tint = profile.color("tintColor")
        val hsv = FloatArray(3)
        Color.colorToHSV(tint, hsv)
        hsv[1] = (hsv[1] * profile.int("saturation") / 100f).coerceIn(0f, 1f)
        tint = Color.HSVToColor(hsv)
        val alpha = if (blurEnabled) profile.int("tintAlpha") else maxOf(profile.int("tintAlpha"), 94)
        val specularColor = if (profile.int("saturation") > 100) {
            com.wisdito.gboardglass.config.lerpColor(Color.WHITE, style.accent, 0.4f)
        } else {
            Color.WHITE
        }
        val drawable = GlassDrawable(
            tint.withPercent(alpha), radius, style.density, profile.bool("topHighlight"),
            profile.int("specular"), specularColor, profile.bool("grain"),
        )
        glass = drawable
        val blur = if (blurEnabled) createViewBlur(view, profile.int("blur"), radius) else null
        viewBlur = blur != null
        view.background = if (blur != null) LayerDrawable(arrayOf(blur, drawable)) else drawable
        updateSensor(profile)
    }

    /** Hidden API: blurs exactly the bounds of one view, even in a full-height IME window. */
    private fun createViewBlur(view: View, radius: Int, corner: Float): Drawable? = runCatching {
        val root = View::class.java.getMethod("getViewRootImpl").invoke(view)!!
        val blur = root.javaClass.getMethod("createBackgroundBlurDrawable").invoke(root) as Drawable
        blur.javaClass.getMethod("setBlurRadius", Int::class.javaPrimitiveType).invoke(blur, radius)
        val float = Float::class.javaPrimitiveType
        blur.javaClass.getMethod("setCornerRadius", float, float, float, float)
            .invoke(blur, corner, corner, 0f, 0f)
        blur
    }.onFailure { XposedBridge.log("$TAG view blur unavailable: $it") }.getOrNull()

    private fun applyWindow(window: Window, profile: Profile, style: Style) {
        val decor = window.decorView
        // Window-wide blur is only safe when the window is essentially the keyboard itself.
        val compact = keyboardTop(decor) < decor.height * 0.1f
        val stamp = "${style.stamp}|$blurEnabled|$viewBlur|$compact|${System.identityHashCode(window)}"
        if (stamp == windowStamp) return
        windowStamp = stamp

        window.setFormat(PixelFormat.TRANSLUCENT)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
        window.isNavigationBarContrastEnforced = false
        runCatching {
            window.javaClass.getDeclaredField("mIsTranslucent").apply { isAccessible = true }.setBoolean(window, true)
        }
        val radius = if (blurEnabled) profile.int("blur") else 0
        window.setBackgroundBlurRadius(if (!viewBlur && compact) radius else 0)
        if (profile.bool("blurBehind") && radius > 0) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { blurBehindRadius = radius }
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        }
    }

    /** Hooks only the outermost override, which sees the final insets. */
    private fun hookInsets(type: Class<*>) {
        var current: Class<*>? = type
        while (current != null && current != Any::class.java) {
            val clazz: Class<*> = current
            val declares = runCatching { clazz.declaredMethods.any { it.name == "onComputeInsets" } }.getOrDefault(false)
            if (!declares) {
                current = clazz.superclass
                continue
            }
            if (insetHooked.add(clazz)) {
                XposedBridge.hookAllMethods(clazz, "onComputeInsets", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                        val insets = param.args[0] as? InputMethodService.Insets ?: return
                        if (visibleTop != insets.visibleTopInsets) {
                            visibleTop = insets.visibleTopInsets
                            handler.post { positionLayer() }
                            schedule()
                        }
                    }
                })
            }
            return
        }
    }

    private fun cache(context: Context) =
        context.createDeviceProtectedStorageContext().getSharedPreferences(CACHE, Context.MODE_PRIVATE)

    private fun accept(context: Context, json: String) {
        val parsed = GlassConfig.parseOrNull(json) ?: return
        if (parsed.toJson() == config.toJson()) return
        config = parsed
        cache(context).edit().putString("config", json).apply()
        version++
        schedule()
    }

    /** Off the main thread: querying may start the settings app process. */
    private fun fetchConfig(context: Context) {
        thread {
            val json = runCatching {
                context.contentResolver.query(Uri.parse(Contract.CONFIG_URI), null, null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull() ?: return@thread
            handler.post { accept(context, json) }
        }
    }

    private fun register(service: InputMethodService) {
        if (receiver != null) return
        val created = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Contract.ACTION_CONFIG -> intent.getStringExtra(Contract.EXTRA_JSON)?.let { accept(service, it) }
                    Contract.ACTION_DIAG -> service.sendBroadcast(
                        Intent(Contract.ACTION_DIAG_RESULT).setPackage(Contract.MODULE_PACKAGE)
                            .putExtra(Contract.EXTRA_JSON, diagnostics(service)),
                    )
                }
            }
        }
        val filter = IntentFilter(Contract.ACTION_CONFIG).apply { addAction(Contract.ACTION_DIAG) }
        // Only holders of our signature permission (the settings app) can send to this receiver.
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                service.registerReceiver(created, filter, Contract.PERMISSION, null, Context.RECEIVER_EXPORTED)
            } else {
                service.registerReceiver(created, filter, Contract.PERMISSION, null)
            }
            receiver = created
        }.onFailure { XposedBridge.log("$TAG receiver: $it") }
    }

    /** Layout structure only: typed text and descriptions are never included. */
    private fun diagnostics(service: InputMethodService): String {
        val decor = window()?.decorView
        val version = runCatching {
            service.packageManager.getPackageInfo(service.packageName, 0).versionName
        }.getOrNull()
        val out = StringBuilder()
        out.appendLine("Gboard ${service.packageName} $version")
        out.appendLine("Android ${Build.VERSION.SDK_INT} ${Build.MANUFACTURER} ${Build.MODEL}")
        out.appendLine("blurEnabled=$blurEnabled viewBlur=$viewBlur visibleTop=$visibleTop shown=$shown")
        out.appendLine("keys=${KeyStyler.lastKeyCount} toolbar=${KeyStyler.lastToolbar}")
        var lines = 0
        fun walk(view: View, depth: Int) {
            if (lines++ > 300 || view.visibility != View.VISIBLE) return
            val id = if (view.id != View.NO_ID) {
                runCatching { view.resources.getResourceEntryName(view.id) }.getOrDefault("?")
            } else {
                ""
            }
            out.appendLine(
                "${" ".repeat(depth)}${view.javaClass.simpleName} $id [${view.left},${view.top} ${view.width}x${view.height}]" +
                    " ${view.background?.javaClass?.simpleName.orEmpty()}",
            )
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i), depth + 1)
        }
        decor?.let { walk(it, 0) }
        return out.toString()
    }

    private fun updateSensor(profile: Profile) {
        val wanted = shown && profile.bool("parallax") && profile.int("specular") > 0
        if (!wanted) {
            stopSensor()
            return
        }
        if (sensorOn) return
        val manager = serviceRef.get()?.getSystemService(SensorManager::class.java) ?: return
        val gyro = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) ?: return
        sensorOn = manager.registerListener(this, gyro, SensorManager.SENSOR_DELAY_UI)
    }

    private fun stopSensor() {
        if (!sensorOn) return
        serviceRef.get()?.getSystemService(SensorManager::class.java)?.unregisterListener(this)
        sensorOn = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        tiltX = (tiltX * 0.92f + event.values[1] * 0.08f).coerceIn(-1f, 1f)
        tiltY = (tiltY * 0.92f + event.values[0] * 0.08f).coerceIn(-1f, 1f)
        glass?.setShift(tiltX, tiltY)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
