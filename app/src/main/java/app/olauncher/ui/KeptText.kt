package app.olauncher.ui

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import app.olauncher.helper.TextStore
import app.olauncher.t3.SecretMemory
import app.olauncher.ui.t3ui.SecretBoxes
import app.olauncher.ui.t3ui.SecretField
import java.io.File
import java.util.WeakHashMap
import java.util.concurrent.Executors

object KeptText {

    private const val FILE = "kept-text.json"

    private class Bound(val key: String, val original: String, val lasting: Boolean) {
        var held = false
    }

    private val store = TextStore()
    private val bound = WeakHashMap<EditText, Bound>()
    private val secrets = WeakHashMap<EditText, Boolean>()
    private val disk = Executors.newSingleThreadExecutor()
    private var file: File? = null

    private fun open(context: Context) {
        if (file != null) return
        val f = File(context.applicationContext.noBackupFilesDir, listOfNotNull(process(), FILE).joinToString("-"))
        file = f
        runCatching { if (f.exists()) store.load(f.readText()) }
    }

    private fun process(): String? =
        if (android.os.Build.VERSION.SDK_INT >= 28) Application.getProcessName().substringAfter(':', "").ifEmpty { null } else null

    private fun save() {
        val f = file ?: return
        val json = store.json()
        disk.execute {
            runCatching {
                val temp = File(f.path + ".tmp")
                temp.writeText(json)
                temp.renameTo(f)
            }
        }
    }

    fun remember(context: Context, key: String, text: String, original: String, lasting: Boolean = true) {
        open(context)
        if (store.remember(key, text, original, lasting) && lasting) save()
    }

    fun take(context: Context, key: String): String? {
        open(context)
        return store.take(key)?.also { save() }
    }

    fun forget(context: Context, key: String) {
        open(context)
        if (store.forget(key)) save()
    }

    fun put(box: EditText, text: String) {
        box.setText(text)
        box.setSelection(box.length())
    }

    fun bind(box: EditText, key: String, original: String = "", lasting: Boolean = true) {
        bound[box] = Bound(key, original, lasting)
        box.post { if (box.isAttachedToWindow && bound[box]?.key == key) take(box.context, key)?.let { put(box, it) } }
    }

    private fun attached() = bound.entries.filter { (box, _) -> box.isAttachedToWindow && box.isShown && box.isEnabled }

    fun leaving(staying: Boolean = false) = attached().forEach { (box, b) ->
        remember(box.context, b.key, box.text.toString(), b.original, b.lasting)
        b.held = staying
    }

    fun back() = attached().filter { it.value.held }.forEach { (box, b) ->
        b.held = false
        forget(box.context, b.key)
    }

    fun keepSecret(box: EditText) {
        secrets[box] = true
    }

    fun secret(box: EditText): Boolean {
        if (box is SecretField || box in secrets) return true
        val variation = box.inputType and InputType.TYPE_MASK_VARIATION
        return if (box.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_NUMBER) variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        else variation == InputType.TYPE_TEXT_VARIATION_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
    }

    fun activity(context: Context): Activity? = generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()

    fun place(context: Context): String {
        val activity = activity(context) as? FragmentActivity ?: return activity(context)?.javaClass?.name.orEmpty()
        val pages = ArrayList<Fragment>()
        fun collect(manager: FragmentManager) {
            for (f in manager.fragments) if (f.isResumed) {
                pages += f
                if (f.isAdded) collect(f.childFragmentManager)
            }
        }
        collect(activity.supportFragmentManager)
        val page = pages.lastOrNull() ?: return activity.javaClass.name
        return page.javaClass.name + "?" + words(page.arguments)
    }

    @Suppress("DEPRECATION")
    private fun words(args: Bundle?): String = args?.keySet().orEmpty().sorted()
        .mapNotNull { name -> args?.get(name)?.takeIf { it is String || it is Number || it is Boolean }?.let { "$name=$it" } }.joinToString("&")

    fun words(view: View?): String = when (view) {
        is TextView -> view.text.toString()
        is ViewGroup -> (0 until view.childCount).joinToString("|") { words(view.getChildAt(it)) }
        else -> ""
    }

    fun boxes(view: View?): List<EditText> = when (view) {
        is EditText -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { boxes(view.getChildAt(it)) }
        else -> emptyList()
    }
}

internal class SheetText(private val context: Context, private val boxes: List<EditText>, name: String, private val onExpired: () -> Unit) {

    private class Plain(val box: EditText, val key: String, val original: String)

    private val base = "sheet|$name|" + boxes.joinToString("|") { "${it.hint}#${it.text.toString().hashCode()}" }
    private val plain = boxes.withIndex().filter { !KeptText.secret(it.value) }.map { (i, box) -> Plain(box, "$base|$i", box.text.toString()) }
    private val secret = boxes.withIndex().filter { KeptText.secret(it.value) }.map { (i, box) -> i.toString() to box }
        .takeIf { it.isNotEmpty() }?.let { SecretBoxes(context, base, it) }
    private val activity = KeptText.activity(context)
    private var ended = false
    private var held = false

    private val watch = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStopped(a: Activity) {
            if (a !== activity || ended) return
            remember()
            held = boxes.any { KeptText.secret(it) && it.text.isNotEmpty() }
            secret?.stop()
        }

        override fun onActivityStarted(a: Activity) {
            if (a !== activity || ended) return
            if (held && !SecretMemory.has(base)) return onExpired()
            secret?.start()
        }

        override fun onActivityDestroyed(a: Activity) {
            if (a === activity) unwatch()
        }

        override fun onActivityCreated(a: Activity, state: Bundle?) {}
        override fun onActivityResumed(a: Activity) {}
        override fun onActivityPaused(a: Activity) {}
        override fun onActivitySaveInstanceState(a: Activity, state: Bundle) {}
    }

    init {
        activity?.application?.registerActivityLifecycleCallbacks(watch)
        for (p in plain) KeptText.take(context, p.key)?.let { KeptText.put(p.box, it) }
        secret?.start()
    }

    private fun remember() = plain.forEach { KeptText.remember(context, it.key, it.box.text.toString(), it.original) }

    private fun unwatch() {
        ended = true
        activity?.application?.unregisterActivityLifecycleCallbacks(watch)
    }

    fun end(keep: Boolean) {
        if (ended) return
        unwatch()
        if (keep) {
            remember()
            secret?.stop()
        } else {
            plain.forEach { KeptText.forget(context, it.key) }
            secret?.finish()
        }
    }
}
