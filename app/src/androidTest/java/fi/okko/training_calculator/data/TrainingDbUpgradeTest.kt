package fi.okko.training_calculator.data

import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TrainingDbUpgradeTest {
    @Test
    fun upgradeFromBeforeHiitKeepsUnsyncedWorkout() {
        val helper = TrainingDbHelper(ApplicationProvider.getApplicationContext())
        SQLiteDatabase.create(null).use { db ->
            helper.onConfigure(db)
            // Minimal version 4 tables touched by later migrations.
            db.execSQL("CREATE TABLE moves (id INTEGER PRIMARY KEY, name TEXT)")
            db.execSQL("CREATE TABLE workouts (id INTEGER PRIMARY KEY, started_at INTEGER)")
            db.execSQL("CREATE TABLE workout_entries (id INTEGER PRIMARY KEY, reps INTEGER)")
            db.execSQL("CREATE TABLE workout_templates (id INTEGER PRIMARY KEY, name TEXT)")
            db.execSQL("CREATE TABLE workout_template_entries (id INTEGER PRIMARY KEY)")
            db.execSQL("INSERT INTO moves VALUES (1, 'Squat')")
            db.execSQL("INSERT INTO workouts VALUES (2, 123456)")
            db.execSQL("INSERT INTO workout_entries VALUES (3, 12)")
            db.execSQL("INSERT INTO workout_templates VALUES (4, 'Legs')")

            helper.onUpgrade(db, 4, TrainingDbHelper.SCHEMA_VERSION)

            fun value(sql: String) = db.compileStatement(sql).use { it.simpleQueryForString() }
            assertEquals("Squat", value("SELECT name FROM moves WHERE id = 1 AND uuid IS NOT NULL AND youtube_url IS NULL"))
            assertEquals("123456", value("SELECT started_at FROM workouts WHERE id = 2"))
            assertEquals("12", value("SELECT reps FROM workout_entries WHERE id = 3"))
            assertEquals("Legs", value("SELECT name FROM workout_templates WHERE id = 4"))
        }
    }
}
