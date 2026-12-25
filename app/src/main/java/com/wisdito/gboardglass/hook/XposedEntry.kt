package com.wisdito.gboardglass.hook

import android.inputmethodservice.InputMethodService
import android.view.View
import android.widget.PopupWindow
import com.wisdito.gboardglass.config.Contract
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage
import org.lsposed.hiddenapibypass.HiddenApiBypass

/** Hooks framework classes only, so no obfuscated Gboard names are involved. */
class XposedEntry : IXposedHookLoadPackage {
    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (!lpparam.packageName.startsWith(Contract.GBOARD) || installed) return
        installed = true
        runCatching {
            HiddenApiBypass.addHiddenApiExemptions("Landroid/view/", "Lcom/android/internal/")
        }.onFailure { XposedBridge.log("GboardGlass hidden API: $it") }

        val ime = InputMethodService::class.java
        after(ime, "onCreate") { ImeController.onCreate(it.thisObject as InputMethodService) }
        after(ime, "onDestroy") { ImeController.onDestroy(it.thisObject as InputMethodService) }
        after(ime, "setInputView") { ImeController.onInputView(it.args[0] as View) }
        after(ime, "showWindow") { ImeController.onShown() }
        after(ime, "hideWindow") { ImeController.onHidden() }
        after(ime, "onConfigurationChanged") { ImeController.onConfigurationChanged() }
        after(View::class.java, "setPressed") {
            ImeController.onPressed(it.thisObject as View, it.args[0] as Boolean)
        }
        val popup: (XC_MethodHook.MethodHookParam) -> Unit = { param ->
            (param.thisObject as PopupWindow).contentView?.let { ImeController.onPopup(it) }
        }
        after(PopupWindow::class.java, "showAtLocation", popup)
        after(PopupWindow::class.java, "showAsDropDown", popup)
    }

    private fun after(type: Class<*>, method: String, block: (XC_MethodHook.MethodHookParam) -> Unit) {
        XposedBridge.hookAllMethods(type, method, object : XC_MethodHook() {
            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                runCatching { block(param) }.onFailure { XposedBridge.log("GboardGlass $method: $it") }
            }
        })
    }

    private companion object {
        var installed = false
    }
}
