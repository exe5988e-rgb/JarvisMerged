package com.jarvismini.ui.theme

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Type-size tokens. Use these instead of inline `.sp` values.
 *
 * Rules:
 * - [Meta] (11sp) is only for monospaced or secondary HUD metadata such as
 *   timestamps, counts, sender tags and status lines, drawn in a colour with
 *   contrast >= 4.5:1 on JarvisBackground.
 * - Anything the user taps or reads as a label is at least [Label] (12sp).
 * - Tappable text sits inside a target of at least [MinTouchTarget].
 */
object JarvisType {
    val Meta = 11.sp
    val Label = 12.sp
    val Body = 14.sp

    val MinTouchTarget = 48.dp
}
