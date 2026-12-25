package com.wisdito.gboardglass.config

import android.graphics.Color
import org.json.JSONObject
import kotlin.math.roundToInt

object Contract {
    const val MODULE_PACKAGE = "com.wisdito.gboardglass"
    const val GBOARD = "com.google.android.inputmethod.latin"
    const val PERMISSION = "$MODULE_PACKAGE.permission.CONFIG"
    const val CONFIG_URI = "content://$MODULE_PACKAGE.config/config"
    const val ACTION_CONFIG = "$MODULE_PACKAGE.CONFIG"
    const val ACTION_DIAG = "$MODULE_PACKAGE.DIAGNOSE"
    const val ACTION_DIAG_RESULT = "$MODULE_PACKAGE.DIAGNOSE_RESULT"
    const val EXTRA_JSON = "json"
}

fun lerpColor(from: Int, to: Int, t: Float): Int {
    fun mix(a: Int, b: Int) = (a + (b - a) * t).roundToInt().coerceIn(0, 255)
    return Color.argb(
        mix(Color.alpha(from), Color.alpha(to)),
        mix(Color.red(from), Color.red(to)),
        mix(Color.green(from), Color.green(to)),
        mix(Color.blue(from), Color.blue(to)),
    )
}

fun Int.withPercent(percent: Int): Int = Color.argb(
    (percent * 2.55f).roundToInt().coerceIn(0, 255),
    Color.red(this), Color.green(this), Color.blue(this),
)

/** One entry drives the default value, the validation and the settings UI. */
sealed class Spec(val key: String, val label: String)
class Header(label: String) : Spec("", label)
class Range(key: String, label: String, val min: Int, val max: Int, val def: Int) : Spec(key, label)
class Toggle(key: String, label: String, val def: Boolean) : Spec(key, label)
class Tint(key: String, label: String, val def: String) : Spec(key, label)
class Choice(key: String, label: String, val options: List<Pair<String, String>>, val def: String) :
    Spec(key, label)
class Words(key: String, label: String, val def: String) : Spec(key, label)

val TOOLBAR_DEFAULT =
    "menu,stickers,gif,clipboard,settings,theme,voice,translate,textedit,emoji,floating,onehand"

val SCHEMA: List<Spec> = listOf(
    Header("Fondo de cristal"),
    Range("blur", "Desenfoque (px)", 0, 120, 80),
    Tint("tintColor", "Color del tinte", "#16181C"),
    Range("tintAlpha", "Opacidad del tinte %", 0, 100, 42),
    Range("saturation", "Saturación del tinte %", 0, 200, 100),
    Range("specular", "Brillo especular %", 0, 100, 6),
    Range("bgRadius", "Radio superior del fondo (dp)", 0, 40, 22),
    Toggle("topHighlight", "Borde superior iluminado", true),
    Toggle("grain", "Grano esmerilado", true),
    Toggle("parallax", "Parallax con giroscopio (requiere brillo)", false),
    Toggle("blurBehind", "Desenfocar TODA la pantalla (incluye la app)", false),
    Header("Teclas"),
    Tint("keyColor", "Color de teclas", "#3C4043"),
    Range("keyAlpha", "Opacidad de teclas %", 0, 100, 62),
    Tint("funcColor", "Color de teclas de función", "#55585C"),
    Range("funcAlpha", "Opacidad de función %", 0, 100, 70),
    Range("spaceAlpha", "Opacidad de la barra espaciadora %", 0, 100, 62),
    Tint("textColor", "Color del texto", "#FFFFFF"),
    Toggle("materialYou", "Acento Material You", true),
    Tint("accentColor", "Color de acento", "#A8C7FA"),
    Range("keyRadius", "Radio de teclas (dp)", 0, 30, 9),
    Range("borderWidth", "Grosor del borde (décimas de dp)", 0, 20, 6),
    Range("borderAlpha", "Opacidad del borde %", 0, 100, 16),
    Range("gapH", "Separación horizontal (dp)", 0, 8, 3),
    Range("gapV", "Separación vertical (dp)", 0, 12, 5),
    Range("textScale", "Tamaño del texto %", 70, 140, 100),
    Choice("textWeight", "Grosor del texto", listOf("400" to "Normal", "500" to "Medio", "700" to "Negrita"), "500"),
    Toggle("popups", "Burbujas de tecla con cristal", true),
    Header("Tamaño"),
    Range("height", "Altura del teclado % (experimental)", 80, 130, 100),
    Range("sideMargin", "Margen lateral (dp)", 0, 24, 0),
    Range("bottomMargin", "Margen inferior extra (dp)", 0, 48, 0),
    Header("Extras"),
    Toggle("superscripts", "Números 1-0 en la fila QWERTY", true),
    Choice("spaceGlyph", "Barra espaciadora", listOf("gboard" to "Gboard", "heart" to "♥", "empty" to "Vacía", "text" to "Texto"), "heart"),
    Words("spaceText", "Texto propio de la barra", ""),
    Toggle("actionCircle", "Enter en cápsula de acento", true),
    Toggle("pressAnim", "Rebote elástico al pulsar", true),
    Toggle("openSpring", "Apertura con muelle", true),
    Toggle("haptics", "Vibración extra (desactiva la de Gboard)", false),
    Words("toolbarOrder", "", TOOLBAR_DEFAULT),
    Words("toolbarHidden", "", ""),
)

class Profile(val json: JSONObject) {
    private fun spec(key: String) = SCHEMA.first { it.key == key }

    fun int(key: String): Int {
        val s = spec(key) as Range
        return json.optInt(key, s.def).coerceIn(s.min, s.max)
    }

    fun bool(key: String): Boolean = json.optBoolean(key, (spec(key) as Toggle).def)

    fun str(key: String): String {
        val def = when (val s = spec(key)) {
            is Tint -> s.def
            is Choice -> s.def
            is Words -> s.def
            else -> ""
        }
        return json.optString(key, def).take(200)
    }

    fun color(key: String): Int = runCatching { Color.parseColor(str(key)) }
        .getOrElse { Color.parseColor((spec(key) as Tint).def) }

    fun put(key: String, value: Any) {
        json.put(key, value)
    }

    fun preset(name: String, day: Boolean) {
        val values: Map<String, Any> = when (name) {
            "classic" -> mapOf(
                "blur" to 40, "tintAlpha" to 60, "keyAlpha" to 88, "funcAlpha" to 90, "spaceAlpha" to 88,
                "borderWidth" to 0, "grain" to false, "specular" to 0, "parallax" to false,
                "topHighlight" to false, "saturation" to 100,
            )
            "liquid" -> mapOf(
                "blur" to 55, "tintAlpha" to 26, "keyAlpha" to 14, "funcAlpha" to 22, "spaceAlpha" to 14,
                "borderWidth" to 10, "borderAlpha" to 45, "grain" to false, "specular" to 35,
                "parallax" to true, "topHighlight" to true, "saturation" to 150, "keyRadius" to 13,
            )
            else -> mapOf(
                "blur" to 80, "tintAlpha" to 42, "keyAlpha" to 62, "funcAlpha" to 70, "spaceAlpha" to 62,
                "borderWidth" to 6, "borderAlpha" to 16, "grain" to true, "specular" to 6,
                "parallax" to false, "topHighlight" to true, "saturation" to 100, "keyRadius" to 9,
            )
        }
        values.forEach { (k, v) -> json.put(k, v) }
        val glassy = name == "liquid"
        json.put("tintColor", if (day) "#F2F4F8" else "#16181C")
        json.put("keyColor", if (day || glassy) "#FFFFFF" else "#3C4043")
        json.put("funcColor", if (day) "#D3D8E2" else if (glassy) "#FFFFFF" else "#55585C")
        json.put("textColor", if (day) "#1B1C1E" else "#FFFFFF")
    }
}

class GlassConfig(val root: JSONObject) {
    var enabled: Boolean
        get() = root.optBoolean("enabled", true)
        set(v) { root.put("enabled", v) }
    var autoDayNight: Boolean
        get() = root.optBoolean("autoDayNight", false)
        set(v) { root.put("autoDayNight", v) }

    fun profile(night: Boolean): Profile = Profile(root.getJSONObject(if (night) "night" else "day"))

    /** With automatic switching off, the night profile is the main one. */
    fun active(systemNight: Boolean): Profile = profile(!autoDayNight || systemNight)

    fun toJson(): String = root.toString()

    companion object {
        fun defaults(): GlassConfig {
            val day = Profile(JSONObject()).apply { preset("frosted", true) }
            return GlassConfig(JSONObject().put("day", day.json).put("night", JSONObject()))
        }

        fun parseOrNull(json: String?): GlassConfig? {
            if (json.isNullOrBlank() || json.length > 65_536) return null
            return runCatching {
                val root = JSONObject(json)
                root.getJSONObject("day")
                root.getJSONObject("night")
                GlassConfig(root)
            }.getOrNull()
        }
    }
}
