package com.heyclaude.agent.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val ClaudeColorScheme = lightColorScheme(
    primary = ClaudeCoral,
    onPrimary = Color.White,
    primaryContainer = ClaudeCreamDeep,
    onPrimaryContainer = ClaudeInk,
    secondary = ClaudeInk,
    onSecondary = Color.White,
    background = ClaudeCream,
    onBackground = ClaudeInk,
    surface = ClaudeCream,
    onSurface = ClaudeInk,
    surfaceVariant = ClaudeCreamDeep,
    onSurfaceVariant = ClaudeInkSoft,
    outline = ClaudeOutline,
    error = ClaudeCoralDark
)

@Composable
fun HeyClaudeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ClaudeColorScheme, content = content)
}
