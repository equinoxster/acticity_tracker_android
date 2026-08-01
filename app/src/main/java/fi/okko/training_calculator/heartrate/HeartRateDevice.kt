package fi.okko.training_calculator.heartrate

data class HeartRateDevice(
    val address: String,
    val name: String?,
    val isPaired: Boolean
)
