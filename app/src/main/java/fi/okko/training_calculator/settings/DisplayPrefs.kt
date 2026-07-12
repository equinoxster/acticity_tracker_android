package fi.okko.training_calculator.settings

import android.content.Context
import android.content.SharedPreferences

/** Non-secret, per-device display preferences (plain SharedPreferences). */
class DisplayPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("display_prefs", Context.MODE_PRIVATE)

    fun useKg(): Boolean = prefs.getBoolean(KEY_WEIGHT_UNIT_KG, true)

    fun setUseKg(useKg: Boolean) {
        prefs.edit().putBoolean(KEY_WEIGHT_UNIT_KG, useKg).apply()
    }

    companion object {
        private const val KEY_WEIGHT_UNIT_KG = "weight_unit_kg"
    }
}
