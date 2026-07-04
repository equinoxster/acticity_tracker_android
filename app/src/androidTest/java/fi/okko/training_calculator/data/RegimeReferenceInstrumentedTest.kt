package fi.okko.training_calculator.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RegimeReferenceInstrumentedTest {

    private lateinit var dbHelper: TrainingDbHelper

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase(DB_NAME)
        dbHelper = TrainingDbHelper(context)
    }

    @After
    fun tearDown() {
        dbHelper.close()
    }

    private fun columnNames(table: String): Set<String> {
        val cols = mutableSetOf<String>()
        dbHelper.readableDatabase.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val nameIdx = c.getColumnIndexOrThrow("name")
            while (c.moveToNext()) cols += c.getString(nameIdx)
        }
        return cols
    }

    @Test
    fun regime_tables_carry_performed_template_id_columns() {
        assertTrue(columnNames("active_regime").contains("in_progress_template_id"))
        assertTrue(columnNames("regime_log").contains("fulfilled_template_id"))
    }

    companion object {
        private const val DB_NAME = "training_tracker.db"
    }
}
