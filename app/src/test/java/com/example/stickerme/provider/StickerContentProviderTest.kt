package com.example.stickerme.provider

import org.junit.Assert.*
import org.junit.Test

class StickerContentProviderTest {

    @Test
    fun testConstants() {
        assertEquals("com.example.stickerme.stickercontentprovider", AUTHORITY)
        assertEquals("sticker_pack_identifier", COLUMN_PACK_ID)
        assertEquals("sticker_file_name", COLUMN_STICKER_FILE_NAME)
    }
}
