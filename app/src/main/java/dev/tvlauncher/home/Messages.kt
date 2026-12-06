package dev.tvlauncher.home

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import android.widget.Toast

/** A large toast in the middle of the screen; it shows over other apps and games too. */
fun showBigMessage(context: Context, text: String) {
    val density = context.resources.displayMetrics.density
    val view = TextView(context).apply {
        this.text = text
        setTextColor(android.graphics.Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        setLineSpacing(0f, 1.15f)
        gravity = Gravity.CENTER
        runCatching { typeface = context.resources.getFont(R.font.tajawal_medium) }
        val h = (32 * density).toInt()
        val v = (20 * density).toInt()
        setPadding(h, v, h, v)
        background = GradientDrawable().apply {
            cornerRadius = 22 * density
            setColor(0xE6141414.toInt())
        }
    }
    @Suppress("DEPRECATION")
    Toast(context).apply {
        setView(view)
        duration = Toast.LENGTH_LONG
        setGravity(Gravity.CENTER, 0, 0)
    }.show()
}
