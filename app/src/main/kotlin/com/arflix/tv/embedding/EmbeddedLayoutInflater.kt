package com.arflix.tv.embedding

import android.content.Context
import android.util.AttributeSet
import android.view.InflateException
import android.view.LayoutInflater
import android.view.View

/**
 * A fresh inflater, without the native activity's factories. Qualified custom
 * views are constructed directly with the Hub loader: Android's global
 * constructor cache otherwise accepts a parent's identically named Media3 class.
 */
internal class EmbeddedLayoutInflater(context: Context) : LayoutInflater(context) {
    init {
        factory2 = object : Factory2 {
            override fun onCreateView(parent: View?, name: String, context: Context, attrs: AttributeSet): View? =
                createHubView(name, context, attrs)

            override fun onCreateView(name: String, context: Context, attrs: AttributeSet): View? =
                createHubView(name, context, attrs)
        }
    }

    private fun createHubView(name: String, context: Context, attrs: AttributeSet): View? {
        if (!name.contains('.') || name.startsWith("android.")) return null
        try {
            return context.classLoader.loadClass(name).asSubclass(View::class.java)
                .getConstructor(Context::class.java, AttributeSet::class.java)
                .newInstance(context, attrs)
        } catch (error: ReflectiveOperationException) {
            throw InflateException("Cannot inflate embedded Hub view $name", error)
        }
    }

    override fun cloneInContext(newContext: Context): LayoutInflater = EmbeddedLayoutInflater(newContext)

    override fun onCreateView(name: String, attrs: AttributeSet): View {
        for (prefix in arrayOf("android.widget.", "android.webkit.")) {
            try {
                return createView(name, prefix, attrs)
            } catch (_: ClassNotFoundException) {
                // Framework view classes are safe to share with the native host.
            }
        }
        return super.onCreateView(name, attrs)
    }
}
