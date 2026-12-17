package fi.okko.training_calculator.data

import java.net.URI

// Keep the name aliases aligned with the web client's moveVideos.json.
internal val moveVideos = mapOf(
    "barbell bench press" to "CayG6UYqL8g",
    "barbell bulgarian split squat" to "_lQHuVtPe3U",
    "barbell deadlift" to "Z6gcRfPNcZo",
    "barbell incline bench press" to "BjGLs6KGWUc",
    "barbell lunge" to "r8PrRuFd2as",
    "barbell overhead press" to "cGnhixvC8uA",
    "barbell row" to "FWJR5Ve8bnQ",
    "barbell split squat" to "8Elq99nHIHU",
    "barbell squat" to "f-KL4VNN96E",
    "barbell stiff legged deadlift" to "hURqtvoZi3c",
    "bent over dumbbell row" to "HW3e9NEXQRg",
    "calf raises" to "Zep-wKHWkNM",
    "chest supported dumbbell row" to "ro2vfHfD0DQ",
    "dipbar pull up" to "NkP6mMW8J4c",
    "dips" to "3cd1L740bp0",
    "dumbbell arnold press" to "TEzehbTzBD0",
    "dumbbell bench press" to "5Y3VZsLb1Ys",
    "dumbbell bent over row" to "HW3e9NEXQRg",
    "dumbbell bicep curl" to "5x2anx4fgXo",
    "dumbbell bulgarian split squat" to "vLuhN_glFZ8",
    "dumbbell calf raise" to "_iYwv4QVFjM",
    "dumbbell close grib press" to "EvjftwN-nSY",
    "dumbbell deadlift" to "plb5jEO4Unw",
    "dumbbell floor press" to "maCG2yJl34o",
    "dumbbell flyes" to "QENKPHhQVi4",
    "dumbbell frog squat" to "4jnvVB52URk",
    "dumbbell goblet reverse lunge" to "qs3PRbL_9N4",
    "dumbbell goblet squat" to "5fH5RacAZG0",
    "dumbbell hammer curl" to "CFBZ4jN1CMI",
    "dumbbell hamstring curl" to "z6MvXsikOk0",
    "dumbbell hip thrust" to "ETnhBWeWK74",
    "dumbbell incline bench press" to "IP4oeKh1Sd4",
    "dumbbell incline bicep curl" to "uCUaRFlA9vE",
    "dumbbell incline chest flyes" to "xqvQ2_RzW04",
    "dumbbell incline chest-supported row" to "2ByilQ4NaAs",
    "dumbbell lateral raise" to "XPPfnSEATJA",
    "dumbbell lunge" to "qQyCK_rxzN0",
    "dumbbell lying extensions" to "4rI3EBpbA2U",
    "dumbbell military press" to "TacMZ7g6OIw",
    "dumbbell one arm row" to "dFzUjzfih7k",
    "dumbbell one arm seated extensions" to "kZ-ReOdn2qk",
    "dumbbell overhead triceps extension" to "bcCpcDq5XUQ",
    "dumbbell pinwheel curl" to "o3jPrMMOIjk",
    "dumbbell plie squat" to "SdLmwklGQVA",
    "dumbbell pullover" to "oui4lL03D0A",
    "dumbbell rear delt fly" to "9WpNWAM782Y",
    "dumbbell rear lunge" to "RZKXLMxPF_I",
    "dumbbell reverse grib press" to "L6WPAEYfWbg",
    "dumbbell reverse grip dumbbell row" to "Prdsequ4UnU",
    "dumbbell row" to "gfUg6qWohTk",
    "dumbbell seated shoulder press" to "fjQdQNjqS1A",
    "dumbbell seated shrug" to "sgcOZ3wcWmI",
    "dumbbell side bend" to "0kSm6-5m7ek",
    "dumbbell side bends" to "0kSm6-5m7ek",
    "dumbbell shrugs" to "nlouGqRR-G8",
    "dumbbell shoulder press" to "0JfYxMRsUCQ",
    "dumbbell split squat" to "Ca9P1Te6vvA",
    "dumbbell stiff leg deadlift" to "w9_PudlkeLI",
    "dumbbell step up 20 cm" to "Jyzc7eK74Ho",
    "dumbbell stiff legged deadlift" to "w9_PudlkeLI",
    "dumbbell tricep extension" to "ntBjdnckWgo",
    "dumbbell tricep kickback" to "TsNoEJGyUw0",
    "dumbbell triceps kickback" to "TsNoEJGyUw0",
    "dumbbell triceps pullover" to "PHLOpEGIU4Y",
    "dumbbell zottman curl" to "FSGDM9-dZ9w",
    "exercise ball hamstring curl" to "pVq-jWoYS1E",
    "glute bridge" to "wPM8icPu6H8",
    "goblet squat" to "5fH5RacAZG0",
    "hip thrusts" to "U5U6JNIiZ_Q",
    "incline dumbbell bench press" to "IP4oeKh1Sd4",
    "one arm dumbbell row" to "dFzUjzfih7k",
    "one arm dumbbell rows" to "dFzUjzfih7k",
    "overhead dumbbell tricep extension" to "bcCpcDq5XUQ",
    "plank" to "8b13VkLlHeo",
    "pull ups" to "aNUSgyWRJYA",
    "push-ups" to "Sr0nmKRS1zI",
    "reverse grip dumbbell row" to "Prdsequ4UnU",
    "running" to "_kGESn8ArrU",
    "seated calf raises" to "3ZRe_QpvRPg",
    "seated dumbbell calf raise" to "M5Pb5C7PgPc",
    "seated dumbbell shrug" to "sgcOZ3wcWmI",
    "seated dips" to "WVeZDBhZwLA",
    "side plank" to "44ND4bOB-T0",
    "side planks" to "44ND4bOB-T0",
    "single leg calf raise" to "IphGZ8OlfYg",
    "standing dumbbell calf raise" to "_iYwv4QVFjM",
    "standing dumbbell press" to "dmCfxFlHEHw",
    "tripod dumbbell row" to "C7hzD5UfE5Q",
    "weighted crunch" to "UhRf7kzLAmc",
)

fun youtubeId(url: String): String? {
    val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
    if (uri.scheme != "https" || uri.userInfo != null || uri.port != -1) return null
    val path = uri.rawPath.orEmpty().trimEnd('/')
    val id = when (uri.host?.lowercase()) {
        "youtu.be" -> path.removePrefix("/")
        "youtube.com", "www.youtube.com", "m.youtube.com" -> when {
            path == "/watch" -> uri.rawQuery?.split("&")?.firstOrNull { it.startsWith("v=") }?.drop(2)
            path.startsWith("/shorts/") || path.startsWith("/embed/") -> path.drop(1).substringAfter("/")
            else -> null
        }
        else -> null
    }
    return id?.takeIf { it.matches(Regex("[a-zA-Z0-9_-]{11}")) }
}

fun watchUrl(id: String) = "https://www.youtube.com/watch?v=$id"

fun defaultVideo(name: String) = moveVideos[name.trim().lowercase()]?.let(::watchUrl).orEmpty()

val MoveItem.videoLink: String get() = youtubeUrl ?: defaultVideo(name)
