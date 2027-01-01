package app.noskel.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.noskel.R

val Ground = Color(0xFF0E0E0F)
val Surface = Color(0xFF1B1B1D)
val Raised = Color(0xFF242427)
val Line = Color(0xFF2E2E32)
val Ink = Color(0xFFEDEDEE)
val Glyph = Color(0xFFDCDCDE)
val Dim = Color(0xFF919196)
val White = Color(0xFFF2F2F3)

@OptIn(ExperimentalTextApi::class)
private fun family(file: Int) = FontFamily(listOf(400, 500, 600).map { Font(file, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })
val Geist = family(R.font.geist)
val Mono = family(R.font.geist_mono)

fun type(size: TextUnit, line: TextUnit, weight: Int = 400, color: Color = Ink) =
    TextStyle(fontFamily = Geist, fontSize = size, lineHeight = line, fontWeight = FontWeight(weight), color = color, letterSpacing = (-.005f * size.value).sp)

val Title = type(30.sp, 36.sp, 500)
val Heading = type(20.sp, 26.sp, 500)
val Body = type(17.sp, 27.sp)
val Small = type(15.sp, 21.sp)

@Composable
fun NoskelTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = White, onPrimary = Ground, background = Ground, onBackground = Ink, surface = Surface, onSurface = Ink,
        surfaceContainerLow = Surface, surfaceContainerHigh = Surface, surfaceContainerHighest = Raised, onSurfaceVariant = Dim, outline = Line, outlineVariant = Line, secondaryContainer = Raised,
    ),
    content = content,
)

@Composable
fun T(text: String, modifier: Modifier = Modifier, style: TextStyle = Body, color: Color = style.color, lines: Int = Int.MAX_VALUE, align: TextAlign? = null) =
    Text(text, modifier, color = color, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align)

// ---- icons, drawn on a 24-unit grid with one stroke

private fun glyph(name: String, path: String, weight: Float = 1.7f) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
    PathParser().parsePathString(path).toNodes(), stroke = SolidColor(Color.White), strokeLineWidth = weight, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
).build()

object Icons {
    val Menu = glyph("menu", "M4 8.5h16M4 15.5h10")
    val Wave = glyph("wave", "M4 10v4M8 6.5v11M12 3.500v17M16 7.500v9M20 10v4")
    val More = glyph("more", "M12 5h.01M12 12h.01M12 19h.01", 3.2f)
    val Copy = glyph("copy", "M11 8.500h6.500A2.5 2.5 0 0 1 20 11v6.500A2.5 2.5 0 0 1 17.5 20H11a2.5 2.5 0 0 1-2.5-2.500V11A2.5 2.5 0 0 1 11 8.500zM15.5 8.500V6A2.5 2.5 0 0 0 13 3.500H6.500A2.5 2.5 0 0 0 4 6v6.500A2.5 2.5 0 0 0 6.5 15h2")
    val Redo = glyph("redo", "M19.5 12a7.5 7.5 0 1 1-2.300-5.400L19.5 9M19.5 4v5h-5")
    val Say = glyph("say", "M4 9.500v5h3.500L12 18.500v-13L7.5 9.500zM15.5 9a4.200 4.200 0 0 1 0 6M18 6.500a7.8 7.8 0 0 1 0 11")
    val Share = glyph("share", "M12 15V4M8 7.500L12 3.500l4 4M5 12v5.500A2.5 2.5 0 0 0 7.5 20h9a2.5 2.5 0 0 0 2.5-2.500V12")
    val Plus = glyph("plus", "M12 4.500v15M4.5 12h15")
    val Mic = glyph("mic", "M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3zM5.5 11.500a6.5 6.5 0 0 0 13 0M12 18v3")
    val Send = glyph("send", "M12 19.500V5M5.5 11.500L12 5l6.5 6.5", 2f)
    val Stop = glyph("stop", "M8.5 8.500h7v7h-7z", 3f)
    val Close = glyph("close", "M6 6l12 12M18 6L6 18")
    val Check = glyph("check", "M5 12.500l4.5 4.500L19 7.5", 2f)
    val Down = glyph("down", "M6 9.500l6 6 6-6")
    val Back = glyph("back", "M19 12H5M11 5.500L4.5 12l6.5 6.5")
    val Trash = glyph("trash", "M4.5 6.500h15M9.5 6.500V4h5v2.500M6.5 6.500l1 13.500h9l1-13.500M10.5 10.500v6M13.5 10.500v6")
    val Picture = glyph("picture", "M6.5 4h11A2.5 2.5 0 0 1 20 6.500v11a2.5 2.5 0 0 1-2.5 2.500h-11A2.5 2.5 0 0 1 4 17.500v-11A2.5 2.5 0 0 1 6.5 4zM4.5 17l5-5 4 4 2.5-2.5 3.5 3.500M15 9h.01")
    val Camera = glyph("camera", "M6.5 7.500H8L9.5 5h5L16 7.500h1.500A2.5 2.5 0 0 1 20 10v6.500a2.5 2.5 0 0 1-2.5 2.500h-11A2.5 2.5 0 0 1 4 16.500V10a2.5 2.5 0 0 1 2.5-2.500zM12 10a3 3 0 1 1 0 6a3 3 0 0 1 0-6z")
    val New = glyph("new", "M12 4H7.500A3.5 3.5 0 0 0 4 7.500v9A3.5 3.5 0 0 0 7.5 20h9a3.5 3.5 0 0 0 3.5-3.500V12M18.5 3.500l2 2L13 13l-2.8.8.8-2.800z")
    val Settings = glyph("settings", "M4 8h9M17 8h3M4 16h3M11 16h9M15 6a2 2 0 1 1 0 4a2 2 0 0 1 0-4zM9 14a2 2 0 1 1 0 4a2 2 0 0 1 0-4z")
    val Box = glyph("box", "M12 3.500l7.5 4.200v8.600L12 20.500l-7.5-4.200V7.700zM4.5 7.700L12 12l7.5-4.300M12 12v8.5")
    val Search = glyph("search", "M10.5 4a6.5 6.5 0 1 1 0 13a6.5 6.5 0 0 1 0-13zM15.5 15.500L20 20")
    val Edit = glyph("edit", "M15 5.500l3.5 3.500M4.5 19.500l.8-4L16 4.800a1.8 1.8 0 0 1 2.5 0l.7.700a1.8 1.8 0 0 1 0 2.500L8.5 18.700z")
}

@Composable
fun Glyphed(icon: ImageVector, label: String, modifier: Modifier = Modifier, size: Dp = 23.dp, box: Dp = 48.dp, color: Color = Glyph, fill: Color = Color.Transparent, enabled: Boolean = true, onClick: () -> Unit) =
    Box(modifier.size(box).clip(CircleShape).background(fill).clickable(enabled, label, onClick = onClick), Alignment.Center) {
        Icon(icon, label, Modifier.size(size), tint = color)
    }

// ---- the logo: seven tiles in a ring, each one tucked under the next, like the blades of a camera iris

private fun DrawScope.iris(open: Float, turn: Float, color: Color) {
    val unit = size.minDimension / 20.6f
    val side = 7.4f * unit
    val gap = .5f * unit
    val reach = (6f + 1.1f * open) * unit
    val scale = 1f - .18f * open
    val paint = Paint()
    fun DrawScope.tile(i: Int, grow: Float, mode: BlendMode) = withTransform({
        rotate(360f * i / 7 - 90 + turn, center)
        translate(reach * scale, 0f)
        rotate(-38f * open, center)
        scale(scale, scale, center)
    }) {
        drawRoundRect(color, center - Offset(side / 2 + grow, side / 2 + grow), Size(side + 2 * grow, side + 2 * grow), CornerRadius(1.4f * unit + grow), blendMode = mode)
    }
    for (i in 0..6) drawIntoCanvas { canvas ->
        canvas.saveLayer(Rect(Offset.Zero, size), paint)
        tile(i, 0f, BlendMode.SrcOver)
        tile(i + 1, gap, BlendMode.Clear)
        canvas.restore()
    }
}

/** [busy] opens and closes the iris while it slowly turns. */
@Composable
fun Logo(size: Dp, modifier: Modifier = Modifier, busy: Boolean = false, color: Color = White) {
    if (!busy) return Canvas(modifier.size(size)) { iris(0f, 0f, color) }
    val loop = rememberInfiniteTransition(label = "iris")
    val open by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "open")
    val turn by loop.animateFloat(0f, 360f / 7 * 2, infiniteRepeatable(tween(4400, easing = LinearEasing)), label = "turn")
    Canvas(modifier.size(size)) { iris(open, turn, color) }
}
