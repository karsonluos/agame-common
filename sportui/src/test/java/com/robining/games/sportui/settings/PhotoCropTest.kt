package com.robining.games.sportui.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoCropTest {
    @Test fun avatarPanAndZoomAreBounded() {
        val centered = PhotoCrop(0, 0, 1600, 900).move(1600, 900, 1f, 1f)
        assertEquals(PhotoCrop(350, 0, 900, 900), centered)
        assertEquals(PhotoCrop(1150, 0, 450, 450), centered.move(1600, 900, 1f, 2f, -9f, 9f))
    }
    @Test fun wideCoverOnPortraitPhotoUsesMeasuredRatio() {
        val frame = PhotoCrop(0, 0, 1080, 1920).move(1080, 1920, 360f / 240, 1f)
        assertEquals(PhotoCrop(0, 600, 1080, 720), frame)
        assertEquals(PhotoCrop(0, 1200, 1080, 720), frame.move(1080, 1920, 1.5f, 1f, 0f, -2f))
    }
}
