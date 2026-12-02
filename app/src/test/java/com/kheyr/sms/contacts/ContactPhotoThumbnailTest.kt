package com.kheyr.sms.contacts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactPhotoThumbnailTest {
    @Test fun smallImagesRemainIntactAndLargeOrPanoramicImagesFitTheDisplayBudget() {
        assertEquals(1, ContactPhotoThumbnail.sampleSize(120, 110, 64))
        assertEquals(32, ContactPhotoThumbnail.sampleSize(4096, 3072, 64))
        assertEquals(128, ContactPhotoThumbnail.sampleSize(1, 12000, 64))
        assertEquals(128, ContactPhotoThumbnail.sampleSize(12000, 1, 64))
        val sample = ContactPhotoThumbnail.sampleSize(Int.MAX_VALUE, Int.MAX_VALUE, 0)
        assertTrue(sample > 0 && Int.MAX_VALUE.toLong() <= sample.toLong() * 2)
    }
}
