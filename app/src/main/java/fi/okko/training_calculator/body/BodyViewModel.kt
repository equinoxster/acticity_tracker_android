package fi.okko.training_calculator.body

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fi.okko.training_calculator.data.BloodPressureEntry
import fi.okko.training_calculator.data.BloodPressureRepository
import fi.okko.training_calculator.data.BodyGirthEntry
import fi.okko.training_calculator.data.BodyGirthRepository
import fi.okko.training_calculator.data.BodyWeightEntry
import fi.okko.training_calculator.data.BodyWeightRepository
import fi.okko.training_calculator.data.DateKeys
import fi.okko.training_calculator.data.ProfileRepository
import fi.okko.training_calculator.settings.DisplayPrefs
import fi.okko.training_calculator.ui.common.GirthUnits
import fi.okko.training_calculator.ui.common.HeightUnits
import fi.okko.training_calculator.ui.common.WeightUnits
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class BodyUiState(
    // Weight (moved from Stats)
    val bodyWeights: List<BodyWeightEntry> = emptyList(),
    val useKg: Boolean = true,
    val weightInput: String = "",
    val weightInputError: String? = null,
    val weightDateKey: String = DateKeys.today(),
    // Height
    val heightCm: Int? = null,
    val useCm: Boolean = true,
    val heightCmInput: String = "",
    val heightFeetInput: String = "",
    val heightInchesInput: String = "",
    val heightError: String? = null,
    // Blood pressure
    val bloodPressures: List<BloodPressureEntry> = emptyList(),
    val bpDateKey: String = DateKeys.today(),
    val bpSlot: String = defaultSlot(),
    val bpSystolicInput: String = "",
    val bpDiastolicInput: String = "",
    val bpPulseInput: String = "",
    val bpError: String? = null,
    // Circumference
    val bodyGirths: List<BodyGirthEntry> = emptyList(),
    val girthDateKey: String = DateKeys.today(),
    val girthWaistInput: String = "",
    val girthChestInput: String = "",
    val girthError: String? = null,
    // Analytics (computed on refresh)
    val weightRollingKg: List<Pair<String, Double>> = emptyList(),
    val weightSlopeKgPerWeek: Double? = null,
    val indexedWeightWaist: Pair<List<Pair<String, Double>>, List<Pair<String, Double>>>? = null,
    val bpWeekly: List<BpWeek> = emptyList(),
    val bpNormalSharePct: Int? = null,
    val bmiTrend: List<Pair<String, Double>> = emptyList()
) {
    val latestWeightGrams: Long? get() = bodyWeights.lastOrNull()?.grams
}

internal fun defaultSlot(): String =
    if (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < 12) {
        BloodPressureRepository.SLOT_MORNING
    } else {
        BloodPressureRepository.SLOT_EVENING
    }

class BodyViewModel(
    private val bodyWeightRepository: BodyWeightRepository,
    private val profileRepository: ProfileRepository,
    private val bloodPressureRepository: BloodPressureRepository,
    private val bodyGirthRepository: BodyGirthRepository,
    private val displayPrefs: DisplayPrefs
) : ViewModel() {

    var uiState by mutableStateOf(BodyUiState())
        private set

    fun refresh() {
        viewModelScope.launch {
            val (weights, profile, pressures) = withContext(Dispatchers.IO) {
                Triple(
                    bodyWeightRepository.list(),
                    profileRepository.getProfile(),
                    bloodPressureRepository.list()
                )
            }
            val girths = withContext(Dispatchers.IO) { bodyGirthRepository.list() }
            val now = System.currentTimeMillis()
            val rolling = BodyInsights.rollingWeightKg(weights)
            val slope = BodyInsights.weightSlopeKgPerWeek(weights, now)
            val indexed = BodyInsights.indexedWeightWaist(weights, girths)
            val bpWeeklyList = BodyInsights.bpWeekly(pressures)
            val bpShare = BodyInsights.bpNormalSharePct(pressures)
            val bmi = BodyInsights.bmiTrend(weights, profile?.heightCm)
            val heightCm = profile?.heightCm
            val (feet, inches) = heightCm?.let { HeightUnits.cmToFeetInches(it) } ?: (null to null)
            uiState = uiState.copy(
                bodyWeights = weights,
                useKg = displayPrefs.useKg(),
                useCm = displayPrefs.useCm(),
                heightCm = heightCm,
                heightCmInput = heightCm?.toString() ?: "",
                heightFeetInput = feet?.toString() ?: "",
                heightInchesInput = inches?.toString() ?: "",
                bloodPressures = pressures,
                bodyGirths = girths,
                weightRollingKg = rolling,
                weightSlopeKgPerWeek = slope,
                indexedWeightWaist = indexed,
                bpWeekly = bpWeeklyList,
                bpNormalSharePct = bpShare,
                bmiTrend = bmi
            )
        }
    }

    // ── Weight (moved from StatsViewModel) ──────────────────────────────────

    fun onWeightInputChanged(value: String) {
        uiState = uiState.copy(weightInput = value, weightInputError = null)
    }

    fun onWeightDateSelected(utcMillis: Long) {
        uiState = uiState.copy(weightDateKey = DateKeys.fromUtcMillis(utcMillis))
    }

    fun saveBodyWeight() {
        val grams = WeightUnits.parseToGrams(uiState.weightInput, uiState.useKg)
        if (grams == null) {
            uiState = uiState.copy(weightInputError = "Enter a weight like 84.6")
            return
        }
        val dateKey = uiState.weightDateKey
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) {
                bodyWeightRepository.upsert(dateKey, grams)
                bodyWeightRepository.list()
            }
            uiState = uiState.copy(
                bodyWeights = entries,
                weightInput = "",
                weightDateKey = DateKeys.today()
            )
        }
    }

    fun deleteBodyWeight(dateKey: String) {
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) {
                bodyWeightRepository.delete(dateKey)
                bodyWeightRepository.list()
            }
            uiState = uiState.copy(bodyWeights = entries)
        }
    }

    // ── Height ──────────────────────────────────────────────────────────────

    fun onHeightCmChanged(value: String) {
        uiState = uiState.copy(heightCmInput = value, heightError = null)
    }

    fun onHeightFeetChanged(value: String) {
        uiState = uiState.copy(heightFeetInput = value, heightError = null)
    }

    fun onHeightInchesChanged(value: String) {
        uiState = uiState.copy(heightInchesInput = value, heightError = null)
    }

    fun saveHeight() {
        val cm: Int? = if (uiState.useCm) {
            val raw = uiState.heightCmInput.trim()
            if (raw.isEmpty()) {
                null // blank clears the stored height
            } else {
                val parsed = raw.toIntOrNull()
                if (parsed == null || parsed !in 50..272) {
                    uiState = uiState.copy(heightError = "Enter height in cm (50–272)")
                    return
                }
                parsed
            }
        } else {
            val feetRaw = uiState.heightFeetInput.trim()
            val inchesRaw = uiState.heightInchesInput.trim()
            if (feetRaw.isEmpty() && inchesRaw.isEmpty()) {
                null
            } else {
                val feet = feetRaw.toIntOrNull()
                val inches = inchesRaw.ifEmpty { "0" }.toIntOrNull()
                if (feet == null || feet !in 1..8 || inches == null || inches !in 0..11) {
                    uiState = uiState.copy(heightError = "Enter height like 5 ft 10 in")
                    return
                }
                HeightUnits.feetInchesToCm(feet, inches)
            }
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { profileRepository.setHeightCm(cm) }
            val (feet, inches) = cm?.let { HeightUnits.cmToFeetInches(it) } ?: (null to null)
            uiState = uiState.copy(
                heightCm = cm,
                heightCmInput = cm?.toString() ?: "",
                heightFeetInput = feet?.toString() ?: "",
                heightInchesInput = inches?.toString() ?: "",
                heightError = null
            )
        }
    }

    // ── Blood pressure ──────────────────────────────────────────────────────

    fun onBpDateSelected(utcMillis: Long) {
        uiState = uiState.copy(bpDateKey = DateKeys.fromUtcMillis(utcMillis))
    }

    fun onBpSlotChanged(slot: String) {
        uiState = uiState.copy(bpSlot = slot)
    }

    fun onBpSystolicChanged(value: String) {
        uiState = uiState.copy(bpSystolicInput = value, bpError = null)
    }

    fun onBpDiastolicChanged(value: String) {
        uiState = uiState.copy(bpDiastolicInput = value, bpError = null)
    }

    fun onBpPulseChanged(value: String) {
        uiState = uiState.copy(bpPulseInput = value, bpError = null)
    }

    fun saveBloodPressure() {
        val systolic = uiState.bpSystolicInput.trim().toIntOrNull()
        val diastolic = uiState.bpDiastolicInput.trim().toIntOrNull()
        val pulseRaw = uiState.bpPulseInput.trim()
        val pulse = if (pulseRaw.isEmpty()) null else pulseRaw.toIntOrNull()
        if (systolic == null || diastolic == null || (pulseRaw.isNotEmpty() && pulse == null)) {
            uiState = uiState.copy(bpError = "Enter systolic and diastolic (e.g. 128 / 82)")
            return
        }
        val dateKey = uiState.bpDateKey
        val slot = uiState.bpSlot
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                bloodPressureRepository.upsert(dateKey, slot, systolic, diastolic, pulse)
            }
            if (!saved) {
                uiState = uiState.copy(bpError = "Enter systolic and diastolic (e.g. 128 / 82)")
                return@launch
            }
            val entries = withContext(Dispatchers.IO) { bloodPressureRepository.list() }
            uiState = uiState.copy(
                bloodPressures = entries,
                bpDateKey = DateKeys.today(),
                bpSlot = defaultSlot(),
                bpSystolicInput = "",
                bpDiastolicInput = "",
                bpPulseInput = "",
                bpError = null
            )
        }
    }

    // ── Circumference ───────────────────────────────────────────────────────

    fun onGirthDateSelected(utcMillis: Long) {
        uiState = uiState.copy(girthDateKey = DateKeys.fromUtcMillis(utcMillis))
    }

    fun onGirthWaistChanged(value: String) {
        uiState = uiState.copy(girthWaistInput = value, girthError = null)
    }

    fun onGirthChestChanged(value: String) {
        uiState = uiState.copy(girthChestInput = value, girthError = null)
    }

    fun saveGirths() {
        val waistRaw = uiState.girthWaistInput.trim()
        val chestRaw = uiState.girthChestInput.trim()
        if (waistRaw.isEmpty() && chestRaw.isEmpty()) {
            uiState = uiState.copy(girthError = "Enter waist or chest")
            return
        }
        val unitHint = if (uiState.useCm) "like 94.5" else "like 37.2"
        val waistMm = if (waistRaw.isEmpty()) null else GirthUnits.parseToMm(waistRaw, uiState.useCm)
            ?: run { uiState = uiState.copy(girthError = "Enter waist $unitHint"); return }
        val chestMm = if (chestRaw.isEmpty()) null else GirthUnits.parseToMm(chestRaw, uiState.useCm)
            ?: run { uiState = uiState.copy(girthError = "Enter chest $unitHint"); return }
        val dateKey = uiState.girthDateKey
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) {
                waistMm?.let { bodyGirthRepository.upsert(dateKey, BodyGirthRepository.KIND_WAIST, it) }
                chestMm?.let { bodyGirthRepository.upsert(dateKey, BodyGirthRepository.KIND_CHEST, it) }
                bodyGirthRepository.list()
            }
            uiState = uiState.copy(
                bodyGirths = entries,
                girthDateKey = DateKeys.today(),
                girthWaistInput = "",
                girthChestInput = "",
                girthError = null
            )
        }
    }

    fun deleteGirth(dateKey: String, kind: String) {
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) {
                bodyGirthRepository.delete(dateKey, kind)
                bodyGirthRepository.list()
            }
            uiState = uiState.copy(bodyGirths = entries)
        }
    }

    fun deleteBloodPressure(dateKey: String, slot: String) {
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) {
                bloodPressureRepository.delete(dateKey, slot)
                bloodPressureRepository.list()
            }
            uiState = uiState.copy(bloodPressures = entries)
        }
    }
}
