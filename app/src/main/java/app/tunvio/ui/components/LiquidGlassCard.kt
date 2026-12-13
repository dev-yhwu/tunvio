package app.tunvio.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tunvio.ui.theme.LocalLiquidGlass
import app.tunvio.ui.theme.SquircleShape

/**
 * Tunvio's scrolling-content glass surface.
 *
 * Spotify supplies the familiar card geometry in the v1.23 layouts; this
 * supplies the material. Real backdrop refraction is intentionally not used
 * inside lazy lists (the pager itself is the captured backdrop source, and
 * per-card blur would be expensive on cheap phones). Instead the surface is
 * translucent, dynamically tinted, squircle-cornered, and finished with a
 * diagonal sheen plus a bright edge — the same visual language as the
 * floating dock and player controls, at list-safe cost.
 */
@Composable
fun TunvioGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = SquircleShape(24.dp),
    tintColor: Color = Color.Unspecified,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val glass = LocalLiquidGlass.current
    val scheme = MaterialTheme.colorScheme
    val tint = if (tintColor.isSpecified) tintColor else scheme.primary
    val base = if (glass) {
        scheme.surfaceContainer.copy(alpha = 0.58f)
    } else {
        scheme.surfaceContainer.copy(alpha = 0.92f)
    }
    val clickModifier = if (onClick != null) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        tint.copy(alpha = if (glass) 0.24f else 0.13f),
                        base,
                        scheme.surfaceContainerLowest.copy(alpha = if (glass) 0.42f else 0.78f),
                    ),
                ),
            )
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (glass) 0.13f else 0.05f),
                        Color.Transparent,
                        Color.Black.copy(alpha = if (glass) 0.10f else 0.03f),
                    ),
                ),
            )
            .border(
                BorderStroke(
                    1.dp,
                    Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (glass) 0.34f else 0.14f),
                            tint.copy(alpha = if (glass) 0.28f else 0.12f),
                            Color.White.copy(alpha = if (glass) 0.08f else 0.05f),
                        ),
                    ),
                ),
                shape,
            )
            .then(clickModifier),
        content = content,
    )
}

/**
 * Card-shaped convenience wrapper kept for existing call sites. Content
 * composition stays stable when Liquid Glass is toggled; only the material
 * changes.
 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = SquircleShape(24.dp),
    enabled: Boolean = true,
    tintColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    TunvioGlassSurface(
        modifier = modifier,
        shape = shape,
        tintColor = tintColor,
        onClick = if (enabled) onClick else null,
    ) {
        if (contentColor.isSpecified) {
            CompositionLocalProvider(LocalContentColor provides contentColor) {
                Column(Modifier.padding(contentPadding), content = content)
            }
        } else {
            Column(Modifier.padding(contentPadding), content = content)
        }
    }
}
