package com.jsos.phone.core

import com.jsos.core.openclaw.ImageAttachment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoStageTest {
    @Test
    fun photoDescriptionRequiresAnImageAndPreservesAnExplicitQuestion() {
        val question = "Was steht auf dem Schild?"
        val photo = listOf(StagedPhoto(ImageAttachment("AAAA", "aufnahme.jpg")))
        assertEquals(DEFAULT_PHOTO_PROMPT, photo.photoMessageText(""))
        assertEquals(question, photo.photoMessageText(question))
        assertEquals("", emptyList<StagedPhoto>().photoMessageText(""))
        assertEquals("Dateiinhalt", emptyList<StagedPhoto>().photoMessageText("Dateiinhalt"))
    }

    private fun photo(id: Int) = StagedPhoto(ImageAttachment("P$id", "glasses-photo.jpg"), preview = "T$id")

    @Test
    fun `up to four photos, removed one by one, taken together, put back in front`() {
        val stage = PhotoStage()
        (1..4).forEach { assertTrue(stage.stage(photo(it))) }
        assertFalse(stage.stage(photo(5)))
        assertEquals(4, stage.photos.value.size)

        stage.removeAt(1)
        assertEquals(listOf("P1", "P3", "P4"), stage.photos.value.map { it.image.base64 })

        val taken = stage.takeAll()
        assertEquals(3, taken.size)
        assertTrue(stage.photos.value.isEmpty())

        stage.stage(photo(9))
        stage.restore(taken)
        assertEquals(listOf("P1", "P3", "P4", "P9"), stage.photos.value.map { it.image.base64 })

        stage.clear()
        assertTrue(stage.photos.value.isEmpty())
    }
}
