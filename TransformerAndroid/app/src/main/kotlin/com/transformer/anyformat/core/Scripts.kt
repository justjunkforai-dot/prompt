package com.transformer.anyformat.core

import android.util.Log
import androidx.javascriptengine.IsolateStartupParameters
import androidx.javascriptengine.JavaScriptSandbox
import java.util.concurrent.TimeUnit

/** Runs the scripts some sites hide their addresses behind. The phone's own browser engine is many times faster than the one that comes with the app, so it goes first. */
object Scripts {
    private var sandbox: JavaScriptSandbox? = null
    private var failures = 0

    @Synchronized private fun browser(): JavaScriptSandbox? {
        if (failures > 2 || !JavaScriptSandbox.isSupported()) return null
        sandbox?.let { return it }
        return JavaScriptSandbox.createConnectedInstanceAsync(App.context).get(8, TimeUnit.SECONDS).also { sandbox = it }
    }

    fun run(code: String): String {
        try {
            val browser = browser()
            if (browser != null && browser.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_EVALUATE_WITHOUT_TRANSACTION_LIMIT)) {
                val limits = IsolateStartupParameters().apply { if (browser.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_ISOLATE_MAX_HEAP_SIZE)) maxHeapSizeBytes = 512L shl 20 }
                browser.createIsolate(limits).use { isolate ->
                    // The answer is the value of the last thing said.
                    val whole = "var __out = []; var console = { log: (...a) => { __out.push(a.join(' ')) } }; console.info = console.warn = console.error = console.debug = () => {};\n$code\n;__out.join('\\n')"
                    return isolate.evaluateJavaScriptAsync(whole).get(60, TimeUnit.SECONDS)
                }
            }
        } catch (e: Exception) {
            // A mistake in the script itself comes again below, with its own words.
            Log.w("Transformer", "The phone's JavaScript didn't work: $e")
            synchronized(this) { failures++; runCatching { sandbox?.close() }; sandbox = null }
        }
        return onBigStack { Native.js(code) }
    }
}
