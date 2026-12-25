package com.wisdito.gboardglass.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.wisdito.gboardglass.config.Choice
import com.wisdito.gboardglass.config.ConfigStore
import com.wisdito.gboardglass.config.Contract
import com.wisdito.gboardglass.config.GlassConfig
import com.wisdito.gboardglass.config.Header
import com.wisdito.gboardglass.config.Profile
import com.wisdito.gboardglass.config.Range
import com.wisdito.gboardglass.config.SCHEMA
import com.wisdito.gboardglass.config.TOOLBAR_DEFAULT
import com.wisdito.gboardglass.config.Tint
import com.wisdito.gboardglass.config.Toggle
import com.wisdito.gboardglass.config.Words

private val TOOLBAR_NAMES = mapOf(
    "menu" to "Menú", "stickers" to "Stickers", "gif" to "GIF", "clipboard" to "Portapapeles",
    "settings" to "Ajustes", "theme" to "Temas", "voice" to "Voz", "translate" to "Traductor",
    "textedit" to "Edición de texto", "emoji" to "Emoji", "floating" to "Flotante", "onehand" to "Una mano",
)

private val PALETTE = listOf(
    "#000000", "#16181C", "#3C4043", "#FFFFFF", "#A8C7FA", "#1A73E8", "#D0BCFF", "#C4EED0", "#FFD8A8", "#F2B8B5",
)

class MainActivity : Activity() {
    private lateinit var config: GlassConfig
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var testField: EditText
    private var editNight = true
    private var showReport = false
    private val handler = Handler(Looper.getMainLooper())
    private val saveTask = Runnable { ConfigStore.save(this, config) }
    private val noReply = Runnable {
        status.text = "Sin respuesta de Gboard. Abre el teclado parcheado y pulsa Diagnóstico."
        showReport = false
    }

    private val diagReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val report = intent.getStringExtra(Contract.EXTRA_JSON) ?: return
            handler.removeCallbacks(noReply)
            status.text = "Módulo activo ✔  " + report.lineSequence().first()
            if (showReport) {
                showReport = false
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Diagnóstico")
                    .setMessage(report)
                    .setPositiveButton("Copiar") { _, _ -> copy(report) }
                    .setNegativeButton("Cerrar", null)
                    .show()
            }
        }
    }

    private val profile: Profile get() = config.profile(editNight)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        config = ConfigStore.read(this)

        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(32))
        }
        status = text("Comprobando módulo…", 13f, "#B8C0CC")
        testField = EditText(this).apply {
            hint = "Escribe aquí para probar el teclado"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
        }
        val scroll = ScrollView(this).apply { addView(list) }
        // A colourful backdrop makes the keyboard blur easy to judge.
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#0F1115"), Color.parseColor("#24365E"), Color.parseColor("#6B4A8E"), Color.parseColor("#C98B4B")),
            )
            addView(testField, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), dp(8), dp(16), 0) })
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        setContentView(root)

        val filter = IntentFilter(Contract.ACTION_DIAG_RESULT)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(diagReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(diagReceiver, filter)
        }
        render()
    }

    override fun onResume() {
        super.onResume()
        ConfigStore.save(this, config)
        handler.postDelayed({ requestDiagnostics(false) }, 300)
    }

    override fun onPause() {
        handler.removeCallbacks(saveTask)
        ConfigStore.save(this, config)
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        unregisterReceiver(diagReceiver)
        super.onDestroy()
    }

    private fun changed() {
        handler.removeCallbacks(saveTask)
        handler.postDelayed(saveTask, 60)
    }

    private fun requestDiagnostics(report: Boolean) {
        showReport = report
        ConfigStore.targets(this).forEach {
            ConfigStore.grant(this, it)
            sendBroadcast(Intent(Contract.ACTION_DIAG).setPackage(it))
        }
        handler.removeCallbacks(noReply)
        handler.postDelayed(noReply, 2000)
    }

    private fun showKeyboard() {
        testField.requestFocus()
        getSystemService(InputMethodManager::class.java)?.showSoftInput(testField, 0)
    }

    private fun render() {
        list.removeAllViews()
        list.addView(text("Gboard Glass", 26f, "#FFFFFF"))
        (status.parent as? ViewGroup)?.removeView(status)
        list.addView(status)
        list.addView(row(
            button("Probar teclado") { showKeyboard() },
            button("Diagnóstico") {
                showKeyboard()
                handler.postDelayed({ requestDiagnostics(true) }, 900)
            },
        ))
        list.addView(switch("Activar estilo", config.enabled) { config.enabled = it })
        list.addView(switch("Tema automático Día / Noche", config.autoDayNight) { config.autoDayNight = it })
        list.addView(row(
            button("Noche (principal)", editNight) { editNight = true; render() },
            button("Día", !editNight) { editNight = false; render() },
        ))
        list.addView(header("Presets"))
        list.addView(row(
            button("Classic Blur") { preset("classic") },
            button("Frosted Glass") { preset("frosted") },
            button("Liquid Glass") { preset("liquid") },
        ))

        SCHEMA.forEach { spec ->
            when (spec) {
                is Header -> list.addView(header(spec.label))
                is Range -> addSlider(spec)
                is Toggle -> list.addView(switch(spec.label, profile.bool(spec.key)) { profile.put(spec.key, it) })
                is Tint -> addColor(spec)
                is Choice -> {
                    list.addView(text(spec.label, 14f, "#FFFFFF"))
                    val buttons = spec.options.map { (value, label) ->
                        button(label, profile.str(spec.key) == value) {
                            profile.put(spec.key, value)
                            changed()
                            render()
                        }
                    }
                    list.addView(row(*buttons.toTypedArray()))
                }
                is Words -> if (spec.label.isNotEmpty()) addWords(spec)
            }
        }
        addToolbarEditor()

        list.addView(header("Configuración"))
        list.addView(row(
            button("Exportar JSON") { copy(config.toJson()) },
            button("Importar JSON") { importConfig() },
        ))
        list.addView(button("Restablecer todo") {
            config = GlassConfig.defaults()
            changed()
            render()
        })
    }

    private fun preset(name: String) {
        profile.preset(name, !editNight)
        changed()
        render()
    }

    private fun addSlider(spec: Range) {
        val label = text("${spec.label}: ${profile.int(spec.key)}", 14f, "#FFFFFF")
        val bar = SeekBar(this).apply {
            max = spec.max - spec.min
            progress = profile.int(spec.key) - spec.min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    profile.put(spec.key, spec.min + value)
                    label.text = "${spec.label}: ${spec.min + value}"
                    changed()
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        list.addView(label)
        list.addView(bar)
    }

    private fun addColor(spec: Tint) {
        list.addView(text(spec.label, 14f, "#FFFFFF"))
        val swatches = LinearLayout(this)
        PALETTE.forEach { hex ->
            swatches.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor(hex))
                    setStroke(dp(if (hex.equals(profile.str(spec.key), true)) 3 else 1), Color.WHITE)
                }
                contentDescription = hex
                setOnClickListener { setColor(spec, hex) }
            }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(8) })
        }
        list.addView(HorizontalScrollView(this).apply { addView(swatches) })
        list.addView(field(profile.str(spec.key), "#RRGGBB") { value ->
            if (runCatching { Color.parseColor(value) }.isSuccess) setColor(spec, value)
            else toast("Código hex no válido")
        })
    }

    private fun setColor(spec: Tint, hex: String) {
        profile.put(spec.key, hex)
        if (spec.key == "accentColor") profile.put("materialYou", false)
        changed()
        render()
    }

    private fun addWords(spec: Words) {
        list.addView(text(spec.label, 14f, "#FFFFFF"))
        list.addView(field(profile.str(spec.key), "Pulsa Intro para aplicar") {
            profile.put(spec.key, it.take(24))
            changed()
        })
    }

    private fun addToolbarEditor() {
        list.addView(header("Barra superior"))
        list.addView(text("Oculta o cambia el orden de los iconos que ya estén en tu barra.", 12f, "#B8C0CC"))
        val order = (profile.str("toolbarOrder") + "," + TOOLBAR_DEFAULT).split(",")
            .distinct().filter { it in TOOLBAR_NAMES }.toMutableList()
        val hidden = profile.str("toolbarHidden").split(",").filter { it.isNotEmpty() }.toMutableSet()
        order.forEachIndexed { index, id ->
            val toggle = switch(TOOLBAR_NAMES.getValue(id), id !in hidden) { visible ->
                if (visible) hidden.remove(id) else hidden.add(id)
                profile.put("toolbarHidden", hidden.joinToString(","))
            }
            val up = button("▲") {
                if (index > 0) {
                    order.add(index - 1, order.removeAt(index))
                    profile.put("toolbarOrder", order.joinToString(","))
                    changed()
                    render()
                }
            }
            list.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(toggle, LinearLayout.LayoutParams(0, -2, 1f))
                addView(up, LinearLayout.LayoutParams(dp(56), -2))
            })
        }
    }

    private fun importConfig() {
        val clip = getSystemService(ClipboardManager::class.java)?.primaryClip
        val json = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text?.toString() else null
        val parsed = GlassConfig.parseOrNull(json)
        if (parsed == null) {
            toast("El portapapeles no contiene una configuración válida")
            return
        }
        config = parsed
        changed()
        render()
    }

    private fun copy(value: String) {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Gboard Glass", value))
        toast("Copiado")
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun text(value: String, size: Float, color: String) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(Color.parseColor(color))
        setPadding(0, dp(6), 0, dp(4))
    }

    private fun header(value: String) = text(value, 18f, "#A8C7FA").apply { setPadding(0, dp(20), 0, dp(6)) }

    private fun button(label: String, selected: Boolean = false, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(if (selected) Color.parseColor("#062E6F") else Color.WHITE)
        backgroundTintList = ColorStateList.valueOf(Color.parseColor(if (selected) "#A8C7FA" else "#33FFFFFF"))
        setOnClickListener { action() }
    }

    private fun row(vararg children: View) = LinearLayout(this).apply {
        children.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
    }

    private fun switch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) = Switch(this).apply {
        text = label
        setTextColor(Color.WHITE)
        isChecked = checked
        setPadding(0, dp(8), 0, dp(8))
        setOnCheckedChangeListener { _, value ->
            onChange(value)
            changed()
        }
    }

    private fun field(value: String, hintText: String, onDone: (String) -> Unit) = EditText(this).apply {
        setText(value)
        hint = hintText
        isSingleLine = true
        imeOptions = EditorInfo.IME_ACTION_DONE
        setTextColor(Color.WHITE)
        setHintTextColor(Color.LTGRAY)
        setOnEditorActionListener { view, _, _ ->
            onDone(view.text.toString().trim())
            false
        }
    }
}
