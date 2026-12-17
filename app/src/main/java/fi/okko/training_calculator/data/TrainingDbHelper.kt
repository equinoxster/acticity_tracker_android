package fi.okko.training_calculator.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class TrainingDbHelper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, SCHEMA_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        createCoreTables(db)
        createHiitTables(db)
        createRegimeTables(db)
        createSyncTables(db)
        createBodyWeightTable(db)
        createRunTables(db)
        createProgressPhotoTable(db)
        createBodyMeasurementTables(db)
        createBodyGirthTable(db)
        createHeartRateSampleTables(db)
        db.execSQL("CREATE UNIQUE INDEX moves_uuid_idx ON moves(uuid)")
        createRunRecordTable(db)
        createCloneIndexes(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Tables created during this upgrade already include the latest columns.
        if (oldVersion < 5) {
            createHiitTables(db)
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE moves ADD COLUMN weight_note TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 7) {
            db.execSQL("ALTER TABLE moves ADD COLUMN laterality TEXT NOT NULL DEFAULT 'BILATERAL'")
            db.execSQL("ALTER TABLE workout_entries ADD COLUMN side TEXT NOT NULL DEFAULT 'BOTH'")
        }
        if (oldVersion < 8) {
            db.execSQL("ALTER TABLE moves ADD COLUMN tracking_mode TEXT NOT NULL DEFAULT 'WEIGHT'")
            db.execSQL("ALTER TABLE workout_entries ADD COLUMN duration_seconds INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE workout_template_entries ADD COLUMN duration_seconds INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 9) {
            createRegimeTables(db)
        } else if (oldVersion < 10) {
            db.execSQL("ALTER TABLE active_regime ADD COLUMN in_progress_template_id INTEGER")
            db.execSQL("ALTER TABLE regime_log ADD COLUMN fulfilled_template_id INTEGER")
        }
        if (oldVersion < 11) {
            val tables = mutableListOf("moves", "workout_templates", "workouts")
            if (oldVersion >= 5) tables.addAll(listOf("hiit_templates", "hiit_workouts"))
            if (oldVersion >= 9) tables.addAll(listOf("regime_templates", "active_regime"))
            for (table in tables) {
                db.execSQL("ALTER TABLE $table ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0")
            }
            createSyncTables(db)
        }
        if (oldVersion < 12) {
            createBodyWeightTable(db)
        }
        if (oldVersion < 13) {
            createRunTables(db)
        }
        if (oldVersion < 14) {
            createProgressPhotoTable(db)
        }
        if (oldVersion < 15) {
            createBodyMeasurementTables(db)
        }
        if (oldVersion < 16) {
            createBodyGirthTable(db)
        }
        if (oldVersion < 17) {
            db.execSQL("ALTER TABLE moves ADD COLUMN uuid TEXT")
            backfillMoveUuids(db)
            db.execSQL("CREATE UNIQUE INDEX moves_uuid_idx ON moves(uuid)")
        }
        if (oldVersion < 18) {
            createRunRecordTable(db)
        }
        if (oldVersion < 19) {
            db.execSQL("ALTER TABLE workouts ADD COLUMN avg_heart_rate_bpm INTEGER")
            db.execSQL("ALTER TABLE workouts ADD COLUMN max_heart_rate_bpm INTEGER")
            if (oldVersion >= 5) {
                db.execSQL("ALTER TABLE hiit_workouts ADD COLUMN avg_heart_rate_bpm INTEGER")
                db.execSQL("ALTER TABLE hiit_workouts ADD COLUMN max_heart_rate_bpm INTEGER")
            }
            if (oldVersion >= 13) {
                db.execSQL("ALTER TABLE run_workouts ADD COLUMN avg_heart_rate_bpm INTEGER")
                db.execSQL("ALTER TABLE run_workouts ADD COLUMN max_heart_rate_bpm INTEGER")
            }
        }
        if (oldVersion < 20) {
            createHeartRateSampleTables(db)
        }
        if (oldVersion < 21) {
            db.execSQL("ALTER TABLE workout_entries ADD COLUMN is_skipped INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 22) {
            db.execSQL("ALTER TABLE workout_templates ADD COLUMN is_hidden INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE workout_templates ADD COLUMN clone_owner_active_regime_id INTEGER")
            db.execSQL("ALTER TABLE workout_templates ADD COLUMN source_template_id INTEGER")
            if (oldVersion >= 5) {
                db.execSQL("ALTER TABLE hiit_templates ADD COLUMN is_hidden INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE hiit_templates ADD COLUMN clone_owner_active_regime_id INTEGER")
                db.execSQL("ALTER TABLE hiit_templates ADD COLUMN source_template_id INTEGER")
            }
            if (oldVersion >= 9) {
                db.execSQL("ALTER TABLE active_regime_slots ADD COLUMN source_template_id INTEGER")
                db.execSQL("ALTER TABLE active_regime_slots ADD COLUMN source_template_name TEXT")
            }
            db.execSQL(
                """
                CREATE TABLE workout_template_move_flags (
                    template_id INTEGER NOT NULL,
                    move_id INTEGER NOT NULL,
                    needs_weight_update INTEGER NOT NULL DEFAULT 0,
                    PRIMARY KEY (template_id, move_id),
                    FOREIGN KEY(template_id) REFERENCES workout_templates(id) ON DELETE CASCADE,
                    FOREIGN KEY(move_id) REFERENCES moves(id) ON DELETE CASCADE
                )
                """.trimIndent()
            )
            createCloneIndexes(db)
        }
        if (oldVersion < 23) {
            db.execSQL("ALTER TABLE moves ADD COLUMN youtube_url TEXT")
        }
    }

    private fun createHeartRateSampleTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE workout_heart_rate_samples (
                workout_id INTEGER NOT NULL REFERENCES workouts(id) ON DELETE CASCADE,
                seq INTEGER NOT NULL,
                recorded_at INTEGER NOT NULL,
                bpm INTEGER NOT NULL,
                PRIMARY KEY (workout_id, seq)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE hiit_workout_heart_rate_samples (
                workout_id INTEGER NOT NULL REFERENCES hiit_workouts(id) ON DELETE CASCADE,
                seq INTEGER NOT NULL,
                recorded_at INTEGER NOT NULL,
                bpm INTEGER NOT NULL,
                PRIMARY KEY (workout_id, seq)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE run_heart_rate_samples (
                run_id INTEGER NOT NULL REFERENCES run_workouts(id) ON DELETE CASCADE,
                seq INTEGER NOT NULL,
                recorded_at INTEGER NOT NULL,
                bpm INTEGER NOT NULL,
                PRIMARY KEY (run_id, seq)
            )
            """.trimIndent()
        )
    }

    private fun createRunRecordTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE run_records (
                distance_km INTEGER PRIMARY KEY,
                seconds INTEGER NOT NULL,
                run_started_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    /** Deterministic per-name uuids so every device converges without coordination. */
    private fun backfillMoveUuids(db: SQLiteDatabase) {
        val names = mutableListOf<Pair<Long, String>>()
        db.rawQuery("SELECT id, name FROM moves", null).use { cursor ->
            while (cursor.moveToNext()) {
                names += cursor.getLong(0) to cursor.getString(1)
            }
        }
        names.forEach { (id, name) ->
            db.execSQL(
                "UPDATE moves SET uuid = ? WHERE id = ?",
                arrayOf<Any>(MoveUuid.derive(name), id)
            )
        }
    }

    private fun createProgressPhotoTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE progress_photos (
                local_id INTEGER PRIMARY KEY AUTOINCREMENT,
                server_id INTEGER,
                taken_at INTEGER NOT NULL,
                file_name TEXT NOT NULL,
                pending_upload INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    private fun createRunTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE run_workouts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                started_at INTEGER NOT NULL UNIQUE,
                ended_at INTEGER,
                activity_type TEXT NOT NULL DEFAULT 'running',
                route_tag TEXT NOT NULL DEFAULT '',
                distance_m REAL NOT NULL DEFAULT 0,
                duration_s INTEGER NOT NULL DEFAULT 0,
                avg_pace_s_per_km REAL,
                max_speed_mps REAL NOT NULL DEFAULT 0,
                avg_heart_rate_bpm INTEGER,
                max_heart_rate_bpm INTEGER,
                splits_json TEXT NOT NULL DEFAULT '[]',
                updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE run_points (
                run_id INTEGER NOT NULL REFERENCES run_workouts(id) ON DELETE CASCADE,
                seq INTEGER NOT NULL,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                t INTEGER NOT NULL,
                PRIMARY KEY (run_id, seq)
            )
            """.trimIndent()
        )
    }

    private fun createBodyMeasurementTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE user_profile (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                height_cm INTEGER,
                updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE blood_pressures (
                date TEXT NOT NULL,
                slot TEXT NOT NULL CHECK (slot IN ('morning','evening')),
                systolic INTEGER NOT NULL,
                diastolic INTEGER NOT NULL,
                pulse INTEGER,
                updated_at INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (date, slot)
            )
            """.trimIndent()
        )
    }

    private fun createBodyGirthTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE body_girths (
                date TEXT NOT NULL,
                kind TEXT NOT NULL CHECK (kind IN ('waist','chest')),
                mm INTEGER NOT NULL,
                updated_at INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (date, kind)
            )
            """.trimIndent()
        )
    }

    private fun createBodyWeightTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE body_weights (
                date_key TEXT NOT NULL PRIMARY KEY,
                grams INTEGER NOT NULL,
                updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    private fun createSyncTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE sync_tombstones (
                entity TEXT NOT NULL,
                key TEXT NOT NULL,
                deleted_at INTEGER NOT NULL,
                PRIMARY KEY (entity, key)
            )
            """.trimIndent()
        )
    }

    private fun createCoreTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE moves (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL COLLATE NOCASE UNIQUE,
                is_enabled INTEGER NOT NULL DEFAULT 1,
                movement_height TEXT NOT NULL DEFAULT 'LOWER',
                movement_group TEXT NOT NULL DEFAULT 'LEGS',
                youtube_url TEXT,
                weight_note TEXT NOT NULL DEFAULT '',
                laterality TEXT NOT NULL DEFAULT 'BILATERAL',
                tracking_mode TEXT NOT NULL DEFAULT 'WEIGHT',
                updated_at INTEGER NOT NULL DEFAULT 0,
                uuid TEXT
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE workouts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                started_at INTEGER NOT NULL,
                ended_at INTEGER,
                duration_seconds INTEGER,
                avg_heart_rate_bpm INTEGER,
                max_heart_rate_bpm INTEGER,
                updated_at INTEGER NOT NULL DEFAULT 0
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
                side TEXT NOT NULL DEFAULT 'BOTH',
                duration_seconds INTEGER NOT NULL DEFAULT 0,
                is_skipped INTEGER NOT NULL DEFAULT 0,
                FOREIGN KEY(workout_set_id) REFERENCES workout_sets(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE workout_templates (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL COLLATE NOCASE UNIQUE,
                is_hidden INTEGER NOT NULL DEFAULT 0,
                clone_owner_active_regime_id INTEGER,
                source_template_id INTEGER,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL DEFAULT 0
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
                duration_seconds INTEGER NOT NULL DEFAULT 0,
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

    private fun createHiitTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE hiit_templates (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL COLLATE NOCASE UNIQUE,
                is_hidden INTEGER NOT NULL DEFAULT 0,
                clone_owner_active_regime_id INTEGER,
                source_template_id INTEGER,
                warmup_seconds INTEGER NOT NULL DEFAULT 0,
                cooldown_seconds INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE hiit_template_rounds (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                template_id INTEGER NOT NULL,
                round_index INTEGER NOT NULL,
                move_id INTEGER NOT NULL,
                activity_seconds INTEGER NOT NULL,
                rest_seconds INTEGER NOT NULL,
                FOREIGN KEY(template_id) REFERENCES hiit_templates(id) ON DELETE CASCADE,
                FOREIGN KEY(move_id) REFERENCES moves(id) ON DELETE RESTRICT
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE hiit_workouts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                template_id INTEGER NOT NULL,
                started_at INTEGER NOT NULL,
                ended_at INTEGER,
                duration_seconds INTEGER,
                warmup_seconds INTEGER NOT NULL DEFAULT 0,
                cooldown_seconds INTEGER NOT NULL DEFAULT 0,
                round_count INTEGER NOT NULL DEFAULT 0,
                total_activity_seconds INTEGER NOT NULL DEFAULT 0,
                total_rest_seconds INTEGER NOT NULL DEFAULT 0,
                avg_heart_rate_bpm INTEGER,
                max_heart_rate_bpm INTEGER,
                updated_at INTEGER NOT NULL DEFAULT 0,
                FOREIGN KEY(template_id) REFERENCES hiit_templates(id) ON DELETE RESTRICT
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE hiit_workout_phases (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                hiit_workout_id INTEGER NOT NULL,
                phase_index INTEGER NOT NULL,
                phase_type TEXT NOT NULL,
                round_index INTEGER,
                move_id INTEGER,
                duration_seconds INTEGER NOT NULL,
                FOREIGN KEY(hiit_workout_id) REFERENCES hiit_workouts(id) ON DELETE CASCADE,
                FOREIGN KEY(move_id) REFERENCES moves(id) ON DELETE RESTRICT
            )
            """.trimIndent()
        )

        db.execSQL("CREATE INDEX idx_hiit_template_rounds_template_id ON hiit_template_rounds(template_id)")
        db.execSQL("CREATE INDEX idx_hiit_workouts_template_id ON hiit_workouts(template_id)")
        db.execSQL("CREATE INDEX idx_hiit_workout_phases_workout_id ON hiit_workout_phases(hiit_workout_id)")
        db.execSQL("CREATE INDEX idx_hiit_workout_phases_move_id ON hiit_workout_phases(move_id)")
    }

    private fun createRegimeTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE regime_templates (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL COLLATE NOCASE UNIQUE,
                total_loops INTEGER NOT NULL,
                loop_gap_days INTEGER NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE regime_template_slots (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                regime_template_id INTEGER NOT NULL,
                slot_index INTEGER NOT NULL,
                template_kind TEXT NOT NULL,
                template_id INTEGER NOT NULL,
                gap_days INTEGER NOT NULL,
                FOREIGN KEY(regime_template_id) REFERENCES regime_templates(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE active_regime (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                regime_template_id INTEGER,
                name TEXT NOT NULL,
                total_loops INTEGER NOT NULL,
                loop_gap_days INTEGER NOT NULL,
                started_at INTEGER NOT NULL,
                current_loop INTEGER NOT NULL,
                current_slot_index INTEGER NOT NULL,
                current_slot_due_at INTEGER NOT NULL,
                status TEXT NOT NULL,
                in_progress_kind TEXT,
                in_progress_label TEXT,
                in_progress_workout_id INTEGER,
                in_progress_hiit_workout_id INTEGER,
                in_progress_template_id INTEGER,
                updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE active_regime_slots (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                active_regime_id INTEGER NOT NULL,
                slot_index INTEGER NOT NULL,
                template_kind TEXT NOT NULL,
                template_id INTEGER,
                template_name TEXT NOT NULL,
                source_template_id INTEGER,
                source_template_name TEXT,
                gap_days INTEGER NOT NULL,
                FOREIGN KEY(active_regime_id) REFERENCES active_regime(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE regime_log (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                active_regime_id INTEGER NOT NULL,
                loop_no INTEGER NOT NULL,
                slot_index INTEGER NOT NULL,
                fulfilled_kind TEXT NOT NULL,
                workout_id INTEGER,
                hiit_workout_id INTEGER,
                fulfilled_template_id INTEGER,
                label TEXT NOT NULL,
                completed_at INTEGER NOT NULL,
                FOREIGN KEY(active_regime_id) REFERENCES active_regime(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )

        db.execSQL("CREATE INDEX idx_regime_template_slots_template_id ON regime_template_slots(regime_template_id)")
        db.execSQL("CREATE INDEX idx_active_regime_slots_regime_id ON active_regime_slots(active_regime_id)")
        db.execSQL("CREATE INDEX idx_regime_log_regime_id ON regime_log(active_regime_id)")
    }

    private fun createCloneIndexes(db: SQLiteDatabase) {
        db.execSQL("CREATE INDEX idx_workout_templates_clone_owner ON workout_templates(clone_owner_active_regime_id)")
        db.execSQL("CREATE INDEX idx_hiit_templates_clone_owner ON hiit_templates(clone_owner_active_regime_id)")
    }

    companion object {
        private const val DB_NAME = "training_tracker.db"
        const val SCHEMA_VERSION = 23
    }
}
