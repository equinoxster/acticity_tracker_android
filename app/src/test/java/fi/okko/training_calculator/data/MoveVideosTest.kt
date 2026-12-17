package fi.okko.training_calculator.data

import org.junit.Assert.*
import org.junit.Test

class MoveVideosTest {
    @Test fun defaultsAndOverrides() {
        val move = MoveItem(1, " Barbell Bench Press ", true, false)
        assertEquals("CayG6UYqL8g", youtubeId(move.videoLink))
        assertEquals("", move.copy(youtubeUrl = "").videoLink)
        assertEquals("", defaultVideo("my own exercise"))
        assertEquals(89, moveVideos.size)
        moveVideos.forEach { (name, id) -> assertEquals(id, youtubeId(defaultVideo(name))) }
    }

    @Test fun onlyYouTubeVideos() {
        val id = "CayG6UYqL8g"
        assertEquals(id, youtubeId("https://youtu.be/$id?si=abc"))
        assertEquals(id, youtubeId("https://m.youtube.com/shorts/$id"))
        assertEquals(id, youtubeId("https://www.youtube.com/watch?t=5&v=$id"))
        assertNull(youtubeId("https://youtube.com.example.org/watch?v=$id"))
        assertNull(youtubeId("https://youtu.be/$id/other"))
        assertNull(youtubeId("javascript:alert(1)"))
    }
}
