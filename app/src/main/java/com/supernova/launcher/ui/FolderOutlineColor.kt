package com.supernova.launcher.ui

import com.supernova.launcher.data.SettingEnumSerializer

@kotlinx.serialization.Serializable(with = FolderOutlineColor.Names::class)
enum class FolderOutlineColor(val widthDp: Float) {
    ACCENT(2f),
    // Stored name retained for existing settings; shown as "Subtle".
    LIGHT_GRAY(1f);

    fun color(accent: Int): Int = when (this) {
        ACCENT -> accent
        LIGHT_GRAY -> SUBTLE_COLOR
    }

    object Names : SettingEnumSerializer<FolderOutlineColor>("FolderOutlineColor", entries, ACCENT)

    companion object {
        // The reference's cool tint at 13% opacity, lifted slightly so the
        // thin edge remains visible against the plate.
        private const val SUBTLE_COLOR = 0x21A8B5BC
    }
}
