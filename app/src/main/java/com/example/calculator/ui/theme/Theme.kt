package com.example.calculator.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val CalculatorColorScheme = darkColorScheme(
    primary          = CalcAccent,
    secondary        = CalcAccentAlt,
    tertiary         = CalcDanger,
    background       = CalcBackground,
    surface          = CalcSurface,
    onPrimary        = Color.White,
    onSecondary      = Color.White,
    onBackground     = CalcText,
    onSurface        = CalcText,
)

@Composable
fun CalculatorTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = CalculatorColorScheme,
        typography  = Typography,
        content     = content
    )
}