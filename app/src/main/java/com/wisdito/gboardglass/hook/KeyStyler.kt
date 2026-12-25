package com.wisdito.gboardglass.hook

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import com.wisdito.gboardglass.config.Profile
import com.wisdito.gboardglass.config.TOOLBAR_DEFAULT
import com.wisdito.gboardglass.config.lerpColor
import com.wisdito.gboardglass.config.withPercent
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/** Colours and sizes resolved once per pass. */
class Style(val profile: Profile, night: Boolean, context: Context, val stamp: String) {
    val density = context.resources.displayMetrics.density
    val text = profile.color("textColor")
    val accent = if (profile.bool("materialYou")) {
        context.getColor(if (night) android.R.color.system_accent1_200 else android.R.color.system_accent1_600)
    } else {
        profile.color("accentColor")
    }
    val onAccent = if (Color.luminance(accent) > 0.4f) Color.parseColor("#062E6F") else Color.WHITE
    val key = profile.color("keyColor").withPercent(profile.int("keyAlpha"))
    val function = profile.color("funcColor").withPercent(profile.int("funcAlpha"))
    val space = profile.color("keyColor").withPercent(profile.int("spaceAlpha"))
    val border = Color.WHITE.withPercent(profile.int("borderAlpha"))

    fun dp(value: Float) = (value * density).roundToInt()
}

enum class Kind { NORMAL, FUNCTION, SYMBOLS, SPACE, ACTION }

private class Key(val view: View, val left: Int, val top: Int, val label: String, val inTopArea: Boolean)

object KeyStyler {
    private val keyClasses = HashMap<Class<*>, Boolean>()
    private val backgrounds = WeakHashMap<View, Drawable?>()
    private val foregrounds = WeakHashMap<View, Drawable?>()
    private val applied = WeakHashMap<View, Pair<String, Drawable?>>()
    private val textSizes = WeakHashMap<TextView, FloatArray>()
    private val paddings = WeakHashMap<View, IntArray>()
    private val heights = WeakHashMap<View, IntArray>()
    private val moved = WeakHashMap<View, Boolean>()
    private val dimmed = WeakHashMap<View, Float>()

    var lastKeyCount = 0
        private set
    var lastToolbar = emptyList<String>()
        private set

    private val toolbarWords = listOf(
        "clipboard" to listOf("portapapeles", "clipboard"),
        "translate" to listOf("traduc", "translat"),
        "textedit" to listOf("edición de texto", "editar texto", "text editing"),
        "floating" to listOf("flotante", "floating"),
        "onehand" to listOf("una mano", "one-handed", "one handed"),
        "settings" to listOf("ajustes", "configuración", "settings"),
        "theme" to listOf("tema", "theme"),
        "voice" to listOf("voz", "voice", "micróf", "dictad"),
        "stickers" to listOf("sticker"),
        "gif" to listOf("gif"),
        "emoji" to listOf("emoji"),
        "menu" to listOf("menú", "menu", "funciones", "features"),
    )

    fun isKey(view: View): Boolean = keyClasses.getOrPut(view.javaClass) {
        generateSequence<Class<*>>(view.javaClass) { it.superclass }.any { it.simpleName.endsWith("SoftKeyView") }
    }

    fun apply(decor: ViewGroup, skip: View?, inputView: View?, keyboardTop: Int, style: Style) {
        val found = ArrayList<Key>()
        val toolbar = ArrayList<Pair<View, String>>()
        visit(decor, decor, skip, keyboardTop, style, found, toolbar)
        styleToolbar(toolbar, style)

        // Stickers, GIFs and emoji reuse the key view class: leave them as Gboard draws them.
        val (media, rest) = found.partition { isMedia(it) }
        media.forEach { release(it.view) }
        // In the top area only a row of letters or digits is a key row; anything else is the suggestion strip.
        val keyRows = rest.filter { it.inTopArea && it.label.length == 1 }
            .groupBy { it.top }.filterValues { it.size >= 5 }.keys
        val (keys, strip) = rest.partition { !it.inTopArea || it.top in keyRows }
        strip.forEach {
            release(it.view)
            tint(it.view, style.text, null)
        }
        lastKeyCount = keys.size
        if (inputView != null) margins(inputView, style)
        if (keys.isEmpty()) return

        val median = keys.map { it.view.width }.sorted()[keys.size / 2]
        val bottom = keys.maxOf { it.top }
        val bottomRow = keys.filter { abs(it.top - bottom) < style.dp(16f) }
        val hasSpace = bottomRow.any { it.view.width > median * 2.5f }
        val rightmost = if (hasSpace) bottomRow.maxByOrNull { it.left }?.view else null
        for (key in keys) {
            styleKey(key, classify(key, median, key.view === rightmost), style)
        }
        scaleHeight(decor, keys, style)
    }

    private fun visit(
        view: View, decor: ViewGroup, skip: View?, keyboardTop: Int, style: Style,
        keys: MutableList<Key>, toolbar: MutableList<Pair<View, String>>,
    ) {
        if (view === skip || view.visibility == View.GONE) return
        val location = IntArray(2)
        view.getLocationInWindow(location)
        val relativeTop = location[1] - keyboardTop

        if (relativeTop >= -style.dp(8f) && relativeTop < style.dp(48f) &&
            view.height in 1..style.dp(64f) && view.width in 1..style.dp(88f)
        ) {
            val id = toolbarId(view.contentDescription)
            if (id != null && labelOf(view).isEmpty()) {
                toolbar.add(view to id)
                tint(view, style.text, null)
                return
            }
        }
        if (isKey(view)) {
            if (view.width <= 0 || !view.isShown) return
            keys.add(Key(view, location[0], location[1], labelOf(view), relativeTop < style.dp(40f)))
            return
        }
        if (view !== decor) {
            val name = view.javaClass.simpleName
            // Only small bubbles: a full-size popup container must never be painted over the keys.
            if (name.contains("Popup") && view.background != null &&
                view.width < decor.width * 0.7f && view.height in 1 until style.dp(200f)
            ) {
                if (style.profile.bool("popups")) stylePopup(view, style)
                return
            }
            val margin = style.dp(style.profile.int("sideMargin").toFloat())
            val fullWidth = view.width >= (decor.width - 2 * margin) * 0.97f
            if (fullWidth && view.background != null) swap(view, null)
            if (fullWidth && view is ImageView && view.height > style.dp(100f)) dim(view)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                visit(view.getChildAt(i), decor, skip, keyboardTop, style, keys, toolbar)
            }
        }
    }

    private fun toolbarId(description: CharSequence?): String? {
        val text = description?.toString()?.lowercase() ?: return null
        if (text.length > 60) return null
        return toolbarWords.firstOrNull { (_, words) -> words.any { text.contains(it) } }?.first
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
        }
    }

    private fun labelOf(view: View): String = descendants(view).filterIsInstance<TextView>()
        .filter { it.visibility == View.VISIBLE && !it.text.isNullOrBlank() }
        .maxByOrNull { it.textSize }?.text?.toString()?.trim().orEmpty()

    private fun isMedia(key: Key): Boolean {
        val label = key.label
        if (label.isNotEmpty() && (label.codePointAt(0) >= 0x1F000 || label.contains('\uFE0F'))) return true
        val metrics = key.view.resources.displayMetrics
        if (key.view.width > metrics.widthPixels * 0.35f) return false
        val limit = 40 * metrics.density
        return descendants(key.view).any {
            it is ImageView && it.visibility == View.VISIBLE &&
                (it.drawable?.intrinsicWidth ?: 0) > limit && (it.drawable?.intrinsicHeight ?: 0) > limit
        }
    }

    private fun classify(key: Key, median: Int, rightmostBottom: Boolean): Kind {
        val label = key.label
        val width = key.view.width
        return when {
            label.length == 1 && label[0].isLetterOrDigit() -> Kind.NORMAL
            width > median * 2.5f -> Kind.SPACE
            rightmostBottom -> Kind.ACTION
            label.contains("123") || label == "ABC" -> Kind.SYMBOLS
            label.isEmpty() || label.length > 1 || label == "," || label == "." -> Kind.FUNCTION
            else -> Kind.NORMAL
        }
    }

    private fun styleKey(key: Key, kind: Kind, style: Style) {
        val view = key.view
        val profile = style.profile
        val signature = "${style.stamp}|$kind|${view.width}x${view.height}|${key.label}"
        val gapH = style.dp(profile.int("gapH").toFloat())
        val gapV = style.dp(profile.int("gapV").toFloat())
        val textColor = if (kind == Kind.ACTION && profile.bool("actionCircle")) style.onAccent else style.text

        val previous = applied[view]
        val changed = previous == null || previous.first != signature || previous.second !== view.background
        if (changed) {
            val fill = when (kind) {
                Kind.ACTION -> if (profile.bool("actionCircle")) style.accent else style.function
                Kind.FUNCTION, Kind.SYMBOLS -> style.function
                Kind.SPACE -> style.space
                else -> style.key
            }
            val pill = kind == Kind.SYMBOLS || (kind == Kind.ACTION && profile.bool("actionCircle"))
            val radius = if (pill) view.height / 2f else profile.int("keyRadius") * style.density
            swap(view, keyShape(fill, radius, gapH, gapV, style))
            applied[view] = signature to view.background
        }

        // The theme may paint the key shape on a child, which would cover ours.
        descendants(view).drop(1).forEach { if (it.background != null) swap(it, null) }
        tint(view, textColor, style)

        val letter = key.label.lowercase()
        val index = if (letter.length == 1) "qwertyuiop".indexOf(letter) else -1
        val glyph = profile.str("spaceGlyph")
        val customSpace = kind == Kind.SPACE && glyph != "gboard"
        // Gboard recycles key views between layouts, so hidden children must come back.
        descendants(view).drop(1).forEach {
            if (customSpace && (it is TextView || it is ImageView)) dim(it) else undim(it)
        }
        if (!changed) return
        val labels = descendants(view).count { it is TextView && it.visibility == View.VISIBLE && !it.text.isNullOrBlank() }
        overlay(view, when {
            customSpace && glyph == "heart" -> SpaceDrawable(null, style.text, style.density)
            customSpace && glyph == "text" -> SpaceDrawable(profile.str("spaceText"), style.text, style.density)
            !customSpace && profile.bool("superscripts") && index >= 0 && labels == 1 ->
                HintDrawable("${(index + 1) % 10}", style.text.withPercent(80), style.density, gapH, gapV)
            else -> null
        })
    }

    private fun keyShape(fill: Int, radius: Float, gapH: Int, gapV: Int, style: Style): Drawable {
        val width = (style.profile.int("borderWidth") / 10f * style.density).roundToInt()
        fun shape(color: Int) = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(lerpColor(color, Color.argb(Color.alpha(color), 255, 255, 255), 0.07f), color),
        ).apply {
            cornerRadius = radius
            if (width > 0) setStroke(width, style.border)
        }
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(lerpColor(fill, style.accent, 0.45f)))
            addState(intArrayOf(), shape(fill))
        }
        return InsetDrawable(states, gapH, gapV, gapH, gapV)
    }

    /** Recolours text and icons, and applies size and weight when a style is given. */
    private fun tint(root: View, color: Int, style: Style?) {
        descendants(root).forEach { view ->
            if (view is TextView) {
                if (view.currentTextColor != color) view.setTextColor(color)
                if (style != null) typography(view, style)
            } else if (view is ImageView) {
                // Icons only: larger drawables are pictures and keep their colours.
                val width = view.drawable?.intrinsicWidth ?: 0
                if (width > 40 * view.resources.displayMetrics.density) return@forEach
                if (view.colorFilter != null) view.clearColorFilter()
                if (view.imageTintList?.defaultColor != color) view.imageTintList = ColorStateList.valueOf(color)
            }
        }
    }

    private fun typography(view: TextView, style: Style) {
        val entry = textSizes[view]
        val original = if (entry != null && abs(view.textSize - entry[1]) < 0.5f) entry[0] else view.textSize
        val target = original * style.profile.int("textScale") / 100f
        if (abs(view.textSize - target) > 0.5f) view.setTextSize(TypedValue.COMPLEX_UNIT_PX, target)
        textSizes[view] = floatArrayOf(original, target)
        val weight = style.profile.str("textWeight").toIntOrNull() ?: 500
        if (view.typeface?.weight != weight) view.typeface = Typeface.create(view.typeface, weight, false)
    }

    /** Hides or reorders recognised toolbar icons. Translation also moves their touch area. */
    private fun styleToolbar(items: List<Pair<View, String>>, style: Style) {
        lastToolbar = items.map { it.second }
        val hidden = style.profile.str("toolbarHidden").split(",").toSet()
        val order = (style.profile.str("toolbarOrder") + "," + TOOLBAR_DEFAULT).split(",").distinct()
        items.groupBy { it.first.parent }.values.forEach { group ->
            val slots = group.map { it.first.left }.sorted()
            group.forEach { (view, id) ->
                val visibility = if (id in hidden) View.INVISIBLE else View.VISIBLE
                if (id in hidden || moved[view] == true) {
                    if (view.visibility != visibility) view.visibility = visibility
                    moved[view] = true
                }
            }
            group.filter { it.second !in hidden }.sortedBy { order.indexOf(it.second) }
                .forEachIndexed { slot, (view, _) ->
                    val shift = (slots[slot] - view.left).toFloat()
                    if (view.translationX != shift) {
                        view.translationX = shift
                        moved[view] = true
                    }
                }
        }
    }

    fun stylePopup(view: View, style: Style) {
        val metrics = view.resources.displayMetrics
        if (view.width !in 1..(metrics.widthPixels * 0.9f).toInt() || view.height > metrics.heightPixels * 0.4f) return
        val previous = applied[view]
        if (previous == null || previous.first != style.stamp || previous.second !== view.background) {
            val fill = lerpColor(style.profile.color("tintColor"), style.accent, 0.2f).withPercent(95)
            swap(view, GradientDrawable().apply {
                setColor(fill)
                cornerRadius = (style.profile.int("keyRadius") + 4) * style.density
                setStroke(style.density.roundToInt().coerceAtLeast(1), style.border)
            })
            applied[view] = style.stamp to view.background
        }
        tint(view, style.text, null)
    }

    private fun swap(view: View, drawable: Drawable?) {
        if (!backgrounds.containsKey(view)) backgrounds[view] = view.background
        val l = view.paddingLeft
        val t = view.paddingTop
        val r = view.paddingRight
        val b = view.paddingBottom
        view.background = drawable
        view.setPadding(l, t, r, b)
    }

    private fun undim(view: View) {
        if (dimmed.containsKey(view)) view.alpha = dimmed.remove(view) ?: 1f
    }

    /** Draws over a view, remembering its own foreground; null puts that one back. */
    private fun overlay(view: View, drawable: Drawable?) {
        if (drawable == null) {
            if (foregrounds.containsKey(view)) view.foreground = foregrounds.remove(view)
            return
        }
        if (!foregrounds.containsKey(view)) foregrounds[view] = view.foreground
        view.foreground = drawable
    }

    /** Gives a recycled view its own look back. */
    private fun release(view: View) {
        descendants(view).forEach {
            if (backgrounds.containsKey(it)) {
                swap(it, backgrounds[it])
                backgrounds.remove(it)
            }
            overlay(it, null)
            undim(it)
        }
        applied.remove(view)
    }

    private fun dim(view: View) {
        if (view.alpha == 0f) return
        dimmed[view] = view.alpha
        view.alpha = 0f
    }

    private fun margins(view: View, style: Style) {
        val side = style.dp(style.profile.int("sideMargin").toFloat())
        val extra = style.dp(style.profile.int("bottomMargin").toFloat())
        val saved = paddings[view]
            ?: intArrayOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
                .also { paddings[view] = it }
        val left = saved[0] + side
        val right = saved[2] + side
        val bottom = saved[3] + extra
        if (view.paddingLeft != left || view.paddingRight != right || view.paddingBottom != bottom) {
            view.setPadding(left, saved[1], right, bottom)
        }
    }

    /** Experimental: resizes the closest view that contains every key. */
    private fun scaleHeight(decor: View, keys: List<Key>, style: Style) {
        val scale = style.profile.int("height")
        var body = keys.first().view.parent as? View ?: return
        while (!keys.all { key -> generateSequence(key.view.parent) { it.parent }.any { it === body } }) {
            body = body.parent as? View ?: return
        }
        if (body === decor) return
        val params = body.layoutParams ?: return
        val saved = heights[body] ?: if (scale != 100 && body.height > 0) {
            intArrayOf(params.height, body.height).also { heights[body] = it }
        } else {
            return
        }
        val target = if (scale == 100) saved[0] else saved[1] * scale / 100
        if (params.height != target) {
            params.height = target
            body.layoutParams = params
        }
    }

    fun restore() {
        backgrounds.forEach { (view, drawable) -> view.background = drawable }
        foregrounds.forEach { (view, drawable) -> view.foreground = drawable }
        textSizes.forEach { (view, size) -> view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size[0]) }
        paddings.forEach { (view, p) -> view.setPadding(p[0], p[1], p[2], p[3]) }
        heights.forEach { (view, size) ->
            view.layoutParams?.let {
                it.height = size[0]
                view.layoutParams = it
            }
        }
        moved.keys.forEach {
            it.translationX = 0f
            it.visibility = View.VISIBLE
        }
        dimmed.forEach { (view, alpha) -> view.alpha = alpha }
        backgrounds.clear()
        foregrounds.clear()
        applied.clear()
        textSizes.clear()
        paddings.clear()
        heights.clear()
        moved.clear()
        dimmed.clear()
    }
}
