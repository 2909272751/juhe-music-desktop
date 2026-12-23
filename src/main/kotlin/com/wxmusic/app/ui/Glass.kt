package com.wxmusic.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asComposeImageBitmap

/**
 * 「液态玻璃 / 毛玻璃」（Liquid Glass）设计令牌与组件（v2.0.0，桌面端与 Android 同款视觉）：
 * - 桌面端没有 Android Haze 的实时 backdrop blur：浮动层用深色玻璃渐变 + 顶部高光 + 噪点 + 高光描边（Android 的静态玻璃回退同款）；
 * - 播放页背景的封面模糊用 Skia 高斯模糊（Modifier.blur）实现。
 */
object GlassTokens {
    val panelTop = Color.White.copy(alpha = 0.115f)
    val panelBottom = Color.White.copy(alpha = 0.035f)
    val borderTop = Color.White.copy(alpha = 0.32f)
    val borderBottom = Color.White.copy(alpha = 0.08f)
    val highlight = Color.White.copy(alpha = 0.46f)
    val innerShadow = Color.Black.copy(alpha = 0.16f)
    val corner = 24.dp
    val cornerLarge = 28.dp
    val panelBrush: Brush get() = Brush.verticalGradient(listOf(panelTop, panelBottom))
    val borderBrush: Brush get() = Brush.verticalGradient(listOf(borderTop, borderBottom))
    const val NOISE_ALPHA = 0.028f

    fun darkGlass(base: Color = Color(0xFF0E0E14), baseAlpha: Float = 0.62f): Brush = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = 0.14f).over(base.copy(alpha = baseAlpha)),
            Color.White.copy(alpha = 0.04f).over(base.copy(alpha = baseAlpha))
        )
    )

    fun tintGlass(tint: Color): Brush = Brush.verticalGradient(
        listOf(
            tint.copy(alpha = 0.66f).over(Color(0xFF0E0E14).copy(alpha = 0.42f)),
            Color.White.copy(alpha = 0.07f).over(Color(0xFF141218).copy(alpha = 0.55f)),
            Color(0xFF141218).copy(alpha = 0.62f)
        )
    )
}

fun Color.over(bg: Color): Color {
    val a = alpha + bg.alpha * (1f - alpha)
    if (a <= 0f) return Color.Transparent
    return Color(
        red = (this.red * alpha + bg.red * bg.alpha * (1f - alpha)) / a,
        green = (this.green * alpha + bg.green * bg.alpha * (1f - alpha)) / a,
        blue = (this.blue * alpha + bg.blue * bg.alpha * (1f - alpha)) / a,
        alpha = a
    )
}

/** 4% 细噪点（64×64 小位图平铺，全局缓存一张；用 Skia 生成） */
private object GlassNoise {
    val brush: ShaderBrush by lazy {
        val n = 64
        val px = IntArray(n * n)
        var seed = 0x2545F491L
        for (i in px.indices) {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val v = ((seed ushr 33) and 0xFF).toInt()
            px[i] = (v shl 24) or 0xFFFFFF
        }
        // 打包为小端 ARGB 字节（N32 = BGRA）→ Skia Bitmap → ImageBitmap
        val bytes = ByteArray(n * n * 4)
        for (i in px.indices) {
            val p = px[i]
            bytes[i * 4] = (p and 0xFF).toByte()
            bytes[i * 4 + 1] = ((p shr 8) and 0xFF).toByte()
            bytes[i * 4 + 2] = ((p shr 16) and 0xFF).toByte()
            bytes[i * 4 + 3] = ((p shr 24) and 0xFF).toByte()
        }
        val info = org.jetbrains.skia.ImageInfo.makeN32Premul(n, n)
        val skBitmap = org.jetbrains.skia.Bitmap().apply { installPixels(info, bytes, n * 4) }
        val img: ImageBitmap = skBitmap.asComposeImageBitmap()
        ShaderBrush(ImageShader(img, TileMode.Repeated, TileMode.Repeated))
    }
}

/** 玻璃面板：低不透明渐变 + 折射光斑 + 顶部高光 + 底部内阴影 + 细噪点 + 高光描边 */
@Composable
fun Modifier.glassSurface(
    shape: Shape = RoundedCornerShape(GlassTokens.corner),
    tint: Color? = null,
    brand: Color = Palette.Accent,
    noise: Boolean = true
): Modifier {
    val bg = if (tint == null) GlassTokens.panelBrush else GlassTokens.tintGlass(tint)
    return this
        .clip(shape)
        .background(bg)
        .drawWithContent {
            drawContent()
            val w = size.width; val h = size.height
            val r1 = w * 0.42f
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.15f), Color.Transparent), center = Offset(0f, 0f), radius = r1), radius = r1, center = Offset(0f, 0f))
            val r2 = w * 0.38f
            drawCircle(Brush.radialGradient(listOf(brand.copy(alpha = 0.07f), Color.Transparent), center = Offset(w, h), radius = r2), radius = r2, center = Offset(w, h))
            val sh = 9.dp.toPx()
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, GlassTokens.innerShadow), startY = h - sh * 2.2f, endY = h), topLeft = Offset(0f, h - sh * 2.2f), size = Size(w, sh * 2.2f))
            if (noise) drawRect(brush = GlassNoise.brush, alpha = GlassTokens.NOISE_ALPHA)
            drawRect(Brush.horizontalGradient(listOf(GlassTokens.highlight, Color.Transparent), startX = 0f, endX = w * 0.45f), topLeft = Offset(0f, 0f), size = Size(w * 0.45f, 1.5.dp.toPx()))
        }
        .border(1.2.dp, GlassTokens.borderBrush, shape)
}

/** 只叠加顶部高光 + 噪点（已有自定义背景的容器用，例如迷你条/弹层） */
@Composable
fun Modifier.glassHighlight(shape: Shape = RoundedCornerShape(GlassTokens.corner), noise: Boolean = true): Modifier =
    this.drawWithContent {
        drawContent()
        val w = size.width
        val r1 = w * 0.5f
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent), center = Offset(0f, 0f), radius = r1), radius = r1, center = Offset(0f, 0f))
        if (noise) drawRect(brush = GlassNoise.brush, alpha = GlassTokens.NOISE_ALPHA * 0.8f)
        drawRect(Brush.horizontalGradient(listOf(GlassTokens.highlight, Color.Transparent), startX = 0f, endX = w * 0.48f), topLeft = Offset(0f, 0f), size = Size(w * 0.48f, 1.5.dp.toPx()))
    }

/** 深色玻璃条（桌面端静态玻璃：深色 0.62 渐变 + 顶部高光 + 描边 + 细噪点） */
@Composable
fun Modifier.glassBar(
    shape: RoundedCornerShape = RoundedCornerShape(GlassTokens.corner),
    tint: Color = Color.Unspecified
): Modifier {
    val bg = if (tint == Color.Unspecified) GlassTokens.darkGlass() else {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.14f).over(tint.copy(alpha = 0.30f)).over(Color(0xFF0E0E14).copy(alpha = 0.50f)), Color.White.copy(alpha = 0.04f).over(Color(0xFF0E0E14).copy(alpha = 0.55f))))
    }
    return this.clip(shape)
        .background(bg)
        .drawWithContent {
            drawContent()
            val w = size.width; val h = size.height
            val r1 = w * 0.42f
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent), center = Offset(0f, 0f), radius = r1), radius = r1, center = Offset(0f, 0f))
            if (tint != Color.Unspecified) {
                val r2 = w * 0.36f
                drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.14f), Color.Transparent), center = Offset(w, h), radius = r2), radius = r2, center = Offset(w, h))
            }
            drawRect(brush = GlassNoise.brush, alpha = GlassTokens.NOISE_ALPHA * 0.8f)
            val sh = 8.dp.toPx()
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.12f)), startY = h - sh * 2f, endY = h), topLeft = Offset(0f, h - sh * 2f), size = Size(w, sh * 2f))
            drawRect(Brush.horizontalGradient(listOf(GlassTokens.highlight, Color.Transparent), startX = 0f, endX = w * 0.48f), topLeft = Offset(0f, 0f), size = Size(w * 0.48f, 1.5.dp.toPx()))
        }
        .border(1.2.dp, GlassTokens.borderBrush, shape)
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(GlassTokens.cornerLarge),
    brand: Color = Palette.Accent,
    content: @Composable () -> Unit
) {
    Box(modifier.glassSurface(shape, brand = brand)) { content() }
}

@Composable
fun GlassHairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Brush.horizontalGradient(listOf(GlassTokens.borderTop, Color.Transparent))))
}

@Composable
fun EnvBackdrop(modifier: Modifier = Modifier, tint: Color, tint2: Color) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        drawRect(Brush.verticalGradient(listOf(Color(0xFF0B0B12), Palette.Bg, Palette.BgDeep)))
        val r = w * 1.05f
        drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.22f), tint.copy(alpha = 0.06f), Color.Transparent), center = Offset(w * 0.88f, h * 0.02f), radius = r), radius = r, center = Offset(w * 0.88f, h * 0.02f))
        val r2 = w * 0.95f
        drawCircle(Brush.radialGradient(listOf(tint2.copy(alpha = 0.14f), Color.Transparent), center = Offset(w * 0.06f, h * 0.62f), radius = r2), radius = r2, center = Offset(w * 0.06f, h * 0.62f))
        val r3 = w * 0.8f
        drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.09f), Color.Transparent), center = Offset(w * 0.5f, h * 0.98f), radius = r3), radius = r3, center = Offset(w * 0.5f, h * 0.98f))
    }
}
