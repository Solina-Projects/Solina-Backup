package com.machiav3lli.backup.ui.compose.theme

import androidx.compose.ui.unit.dp

/**
 * Solina layout tokens.
 *
 * The scale is a 4dp grid; use the named step instead of a literal `.dp` so a
 * screen reads as "large card padding" rather than "16". New screens should
 * never introduce a spacing value that is not in this file.
 */
object Spacing {
    /** 4dp — inside a chip, between a label and its helper text. */
    val xs = 4.dp

    /** 8dp — icon ↔ text, stacked text lines, list item inner gap. */
    val sm = 8.dp

    /** 12dp — between rows inside a card, image ↔ text. */
    val md = 12.dp

    /** 16dp — card padding, screen side padding, section gaps. */
    val lg = 16.dp

    /** 24dp — between sections, sheet padding. */
    val xl = 24.dp

    /** 32dp — above a hero block, empty-state breathing room. */
    val xxl = 32.dp
}

/** Fixed sizes that several screens share. */
object Sizes {
    val iconSmall = 16.dp
    val icon = 20.dp
    val iconLarge = 28.dp
    val iconXLarge = 40.dp

    /** Height of a screen's single primary action. */
    val primaryButton = 56.dp

    /** Long text and forms stop growing here instead of spanning a tablet. */
    val contentMaxWidth = 560.dp
}
