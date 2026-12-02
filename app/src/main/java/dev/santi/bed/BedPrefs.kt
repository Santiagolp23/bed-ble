package dev.santi.bed

import android.content.Context
import androidx.core.content.edit

/** Remembers the chosen bed (its Bluetooth address). */
class BedPrefs(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("bed", Context.MODE_PRIVATE)

    var address: String?
        get() = prefs.getString("address", null)
        set(value) = prefs.edit { putString("address", value) }
}
