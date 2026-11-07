package com.qingledger.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

internal val CatInk = Color(0xFF50321F)
internal val CatPaper = Color(0xFFFFF1DE)
internal val CatCream = Color(0xFFFFF6E9)
internal val CatOlive = Color(0xFF566938)
internal val CatSage = Color(0xFF91A574)
internal val CatGold = Color(0xFFB46928)
internal val CatOutline = Color(0xFFE5C39E)
internal val CatCaramel = Color(0xFFB58150)
internal val CatPaw = Color(0xFFF1CD9E)
internal val LocalCatDark = staticCompositionLocalOf { false }
internal val CatGutter = 18.dp
internal val CatFieldShape = RoundedCornerShape(18.dp)

@Composable
internal fun catFieldColors(): TextFieldColors {
    val scheme = MaterialTheme.colorScheme
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = scheme.surface, unfocusedContainerColor = scheme.surface,
        errorContainerColor = scheme.surface, unfocusedBorderColor = scheme.outline,
        focusedBorderColor = scheme.primary, unfocusedPlaceholderColor = scheme.onSurfaceVariant,
    )
}

internal fun catColorScheme(dark: Boolean) = if (dark) darkColorScheme(
    primary = Color(0xFFC2D29F), onPrimary = Color(0xFF242F17),
    primaryContainer = Color(0xFF374429), onPrimaryContainer = Color(0xFFE2ECCA),
    secondary = Color(0xFFF2BD84), secondaryContainer = Color(0xFF333A26),
    onSecondaryContainer = Color(0xFFE5EDC9),
    background = Color(0xFF251E18), onBackground = Color(0xFFF7E5CE),
    surface = Color(0xFF332820), onSurface = Color(0xFFF7E5CE),
    surfaceVariant = Color(0xFF493A2E), onSurfaceVariant = Color(0xFFDCC5AD),
    surfaceContainer = Color(0xFF30251D), surfaceContainerHigh = Color(0xFF3E3025),
    outline = Color(0xFFA88970), outlineVariant = Color(0xFF614C3C),
) else lightColorScheme(
    primary = CatOlive, onPrimary = Color.White,
    primaryContainer = Color(0xFFE8EBCF), onPrimaryContainer = CatInk,
    secondary = CatGold, secondaryContainer = Color(0xFFE9EBD0), onSecondaryContainer = Color(0xFF464B2D),
    background = CatPaper, onBackground = CatInk, surface = CatCream, onSurface = CatInk,
    surfaceVariant = Color(0xFFF5E3CF), onSurfaceVariant = Color(0xFF785740),
    surfaceContainer = Color(0xFFFFEDDA), surfaceContainerHigh = Color(0xFFFFF5E8),
    outline = Color(0xFF9C785A), outlineVariant = CatOutline, surfaceTint = CatCaramel,
)

@Composable
internal fun CatArt(id: Int, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Fit, alpha: Float = 1f) {
    Image(painterResource(id), contentDescription = null, modifier = modifier, contentScale = scale, alpha = alpha)
}

@Composable
internal fun CatCard(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surface,
    edge: Color = MaterialTheme.colorScheme.outlineVariant,
    radius: Int = 24,
    elevation: Int = 2,
    click: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(radius.dp)
    if (click == null) {
        Surface(modifier = modifier.fillMaxWidth(), shape = shape, color = color, border = BorderStroke(1.15.dp, edge), shadowElevation = elevation.dp, content = content)
    } else {
        Surface(onClick = click, modifier = modifier.fillMaxWidth(), shape = shape, color = color, border = BorderStroke(1.15.dp, edge), shadowElevation = elevation.dp, content = content)
    }
}

internal enum class CatGlyph(val lines: String, val fill: Boolean = false) {
    Paw("M5 12 C2 12 1 8 3 7 C5 5 8 8 7 11 Q6 12 5 12 Z M9 8 C6 7 7 2 9 2 C12 1 13 7 11 8 Z M15 8 C12 7 13 2 16 2 C19 2 19 7 17 8 Z M20 12 C17 12 18 8 20 7 C23 5 25 10 22 12 Z M12 11 C15 11 16 14 18 16 C22 20 19 23 15 22 C12 20 11 20 8 22 C4 23 2 19 6 16 C8 14 9 11 12 11 Z", true),
    Wallet("M3 8 V6 Q3 4 5 4 L17 1 L20 6 M4 6 H19 Q21 6 21 9 V10 M21 16 V19 Q21 21 19 21 H5 Q2 21 2 18 V9 Q2 6 5 6 M23 11 V15 Q23 16 22 16 H16 Q13 16 13 13 Q13 10 16 10 H22 Q23 10 23 11 Z M16.5 13 H17"),
    Calendar("M8 3 V7 M16 3 V7 M3 10 H21 M5 5 H19 Q21 5 21 7 V19 Q21 21 19 21 H5 Q3 21 3 19 V7 Q3 5 5 5 Z M7 14 H8 M12 14 H13 M17 14 H18 M7 17 H8 M12 17 H13"),
    Home("M2 11 L12 3 L22 11 M5 10 V20 Q5 21 6 21 H10 V15 H14 V21 H18 Q19 21 19 20 V10"),
    List("M3 5 H3.5 M8 5 H22 M3 12 H3.5 M8 12 H22 M3 19 H3.5 M8 19 H22"),
    Heart("M12 21 C10 19 2 14 2 8 C2 2 9 1 12 6 C15 1 22 2 22 8 C22 14 14 19 12 21 Z"),
    Cat("M3 12 L4 4 Q5 1 9 6 Q12 5 15 6 Q19 1 20 4 L21 12 Q24 20 12 21 Q0 20 3 12 Z M8 12 V13 M16 12 V13 M11 15 L12 16 L13 15"),
    Dining("M4 3 V8 Q4 11 7 11 Q10 11 10 8 V3 M7 3 V21 M17 3 Q13 5 13 12 H17 M17 3 V21"),
    Up("M12 20 V5 M6 11 L12 5 L18 11"),
    Down("M12 4 V19 M6 13 L12 19 L18 13"),
    Spark("M8 9 L11 3 M13 13 L20 10"),
    Pencil("M3 21 L4 15 L16 3 Q17 2 18 3 L21 6 Q22 7 21 8 L9 20 Z M13 6 L18 11 M3 21 H21"),
    Moon("M20 15 C14 16 8 11 9 4 C4 5 2 11 4 15 C6 21 15 23 20 15 Z"),
    Archive("M4 8 V21 H20 V8 M2 3 H22 V8 H2 Z M9 12 H15"),
    Restore("M4 4 V10 H10 M4 10 Q7 3 14 5 C22 7 23 16 17 20 Q13 23 8 20"),
    Export("M12 2 V15 M7 10 L12 15 L17 10 M4 16 V21 H20 V16"),
}

@Composable
internal fun CatChoice(label: String, selected: Boolean, modifier: Modifier = Modifier, click: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(13.dp)
    Box(
        modifier.heightIn(min = 44.dp).clip(shape)
            .background(if (selected) scheme.primaryContainer else scheme.surface)
            .border(1.dp, if (selected) scheme.primary.copy(alpha = .52f) else scheme.outlineVariant, shape)
            .selectable(selected, role = Role.Tab, onClick = click)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
            fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}

@Composable
internal fun CatPrimaryAction(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    paws: Boolean = false,
    click: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Button(onClick = click, enabled = enabled, modifier = modifier.heightIn(min = 53.dp),
        shape = RoundedCornerShape(24.dp), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp)) {
        val detail = (if (LocalCatDark.current) scheme.onPrimary else CatPaper).copy(alpha = .62f)
        if (paws) StoryIcon(CatGlyph.Paw, detail, Modifier.size(17.dp))
        Text(label, Modifier.padding(horizontal = if (paws) 13.dp else 0.dp), fontWeight = FontWeight.Bold, fontSize = 16.sp)
        if (paws) StoryIcon(CatGlyph.Paw, detail, Modifier.size(17.dp))
    }
}

@Composable
internal fun CatFormSystemBars() {
    val view = LocalView.current
    val light = !LocalCatDark.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null) {
            val bars = WindowCompat.getInsetsController(window, view)
            bars.isAppearanceLightStatusBars = light
            bars.isAppearanceLightNavigationBars = light
        }
    }
}

@Composable
internal fun CatPageTitle(label: String, glyph: CatGlyph, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f, fill = false), fontSize = 24.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Spacer(Modifier.width(7.dp))
        StoryIcon(glyph, MaterialTheme.colorScheme.secondary.copy(alpha = .85f), Modifier.size(17.dp))
    }
}

@Composable
internal fun StoryIcon(glyph: CatGlyph, tint: Color, modifier: Modifier = Modifier) {
    val path = remember(glyph) { PathParser().parsePathString(glyph.lines).toPath() }
    Canvas(modifier) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            if (glyph.fill) drawPath(path, tint)
            else drawPath(path, tint, style = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
