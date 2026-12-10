package com.denisallvz.mangamanager.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Mesma paleta "tinta e papel" do app desktop 3.0 (modo escuro). */
object Ink {
    val bg = Color(0xFF0E0F13)
    val surface = Color(0xFF16171D)
    val raised = Color(0xFF1D1F27)
    val text = Color(0xFFECEAF0)
    val muted = Color(0xFF8E8C99)
    val faint = Color(0xFF5D5B68)
    val border = Color(0xFF262833)
    val accent = Color(0xFFFF6B4A)
    val accentSoft = Color(0xFF3A1F1A)
    val onAccent = Color(0xFF160A07)
    val success = Color(0xFF3CCF91)
    val warning = Color(0xFFF0B44C)
    val danger = Color(0xFFFF6B7A)
}

@Composable
fun MangaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Ink.accent, onPrimary = Ink.onAccent,
            primaryContainer = Ink.accentSoft, onPrimaryContainer = Ink.accent,
            secondary = Ink.accent, onSecondary = Ink.onAccent,
            secondaryContainer = Ink.accentSoft, onSecondaryContainer = Ink.accent,
            background = Ink.bg, onBackground = Ink.text,
            surface = Ink.bg, onSurface = Ink.text,
            surfaceVariant = Ink.raised, onSurfaceVariant = Ink.muted,
            surfaceContainer = Ink.surface, surfaceContainerHigh = Ink.raised,
            surfaceContainerHighest = Ink.raised, surfaceContainerLow = Ink.surface,
            surfaceContainerLowest = Ink.bg,
            outline = Ink.border, outlineVariant = Ink.border,
            error = Ink.danger,
        ),
    ) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Ink.text, content = content)
    }
}
