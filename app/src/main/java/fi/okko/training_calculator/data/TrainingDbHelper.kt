package fi.okko.training_calculator.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class TrainingDbHelper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        createAllTables(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Clean-slate version: rebuild schema instead of migrating old data.
        dropAllTables(db)
        createAllTables(db)
    }

    private fun createAllTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE moves (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL COLLATE NOCASE UNIQUE,
                is_enabled INTEGER NOT NULL DEFAULT 1,
                movement_height TEXT NOT NULL DEFAULT 'LOWER',
                movement_group TEXT NOT NULL DEFAULT 'LEGS'
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE workouts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                started_at INTEGER NOT NULL,
                ended_at INTEGER,
                duration_seconds INTEGER
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE workout_sets (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                workout_id INTEGER NOT NULL,
                move_id INTEGER NOT NULL,
                move_index INTEGER NOT NULL,
                FOREIGN KEY(workout_id) REFERENCES workouts(id) ON DELETE CASCADE,
                FOREIGN KEY(move_id) REFERENCES moves(id) ON DELETE RESTRICT
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE workout_entries (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                workout_set_id INTEGER NOT NULL,
                set_no INTEGER NOT NULL,
                reps INTEGER NOT NULL,
                weight REAL NOT NULL,
                performed_at INTEGER NOT NULL,
                FOREIGN KEY(workout_set_id) REFERENCES workout_sets(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE workout_templates (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL COLLATE NOCASE UNIQUE,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE workout_template_entries (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                template_id INTEGER NOT NULL,
                move_index INTEGER NOT NULL,
                set_no INTEGER NOT NULL,
                move_id INTEGER NOT NULL,
                reps INTEGER NOT NULL,
                weight REAL NOT NULL,
                FOREIGN KEY(template_id) REFERENCES workout_templates(id) ON DELETE CASCADE,
                FOREIGN KEY(move_id) REFERENCES moves(id) ON DELETE RESTRICT
            )
            """.trimIndent()
        )

        db.execSQL("CREATE INDEX idx_workout_sets_workout_id ON workout_sets(workout_id)")
        db.execSQL("CREATE INDEX idx_workout_entries_set_id ON workout_entries(workout_set_id)")
        db.execSQL("CREATE INDEX idx_workout_sets_move_id ON workout_sets(move_id)")
        db.execSQL("CREATE INDEX idx_workout_template_entries_template_id ON workout_template_entries(template_id)")
    }

    private fun dropAllTables(db: SQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS workout_entries")
        db.execSQL("DROP TABLE IF EXISTS workout_sets")
        db.execSQL("DROP TABLE IF EXISTS workouts")
        db.execSQL("DROP TABLE IF EXISTS workout_template_entries")
        db.execSQL("DROP TABLE IF EXISTS workout_templates")
        db.execSQL("DROP TABLE IF EXISTS moves")
    }

    companion object {
        private const val DB_NAME = "training_tracker.db"
        private const val DB_VERSION = 4
    }
}

