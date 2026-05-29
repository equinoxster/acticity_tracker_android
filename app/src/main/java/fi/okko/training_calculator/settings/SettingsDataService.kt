package fi.okko.training_calculator.settings

import android.content.Context
import fi.okko.training_calculator.data.TrainingDbHelper

class SettingsDataService(context: Context) {

    private val dbHelper = TrainingDbHelper(context.applicationContext)

    fun clearTrainingData(): Result<Unit> = runCatching {
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("PRAGMA foreign_keys=OFF")
            TABLES_DELETE_ORDER.forEach { table ->
                db.delete(table, null, null)
            }
            db.execSQL("PRAGMA foreign_keys=ON")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            db.execSQL("PRAGMA foreign_keys=ON")
        }
    }

    companion object {
        private val TABLES_DELETE_ORDER = listOf(
            "workout_entries",
            "workout_sets",
            "workouts",
            "workout_template_entries",
            "workout_templates",
            "moves"
        )
    }
}

