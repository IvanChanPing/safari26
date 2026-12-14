package com.ivanchanping.safari26

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** iosShadow — the drop shadow iOS 26 Safari draws under its search/address bar, taken from MobileSafari itself.
 *
 * Source (REA, iOS 24B156, retained session rea-glass): -[SFUnifiedBarItemView _setUsesShadowView:] and
 * -[SFShadowView initWithFrame:] do not set a CALayer shadow; they load a pre-rendered image from
 * MobileSafari.framework/Assets.car ([UIImage imageNamed:] in the ___shadowImage_block_invoke blocks at 0x1872c8140 and
 * 0x1873247c4) and stretch it as a resizable image. The two images were extracted with `ipsw car` and fitted as
 * "black shape, Gaussian blur, y offset, cut out under the shape" (rms error 0.003 and 0.012 of full alpha):
 *  - active_tab_shadow       (SFUnifiedBarItemView, the active tab's address capsule): opacity 0.138, sigma 6.76 pt, dy +5.30 pt
 *  - capsule_with_toolbar_shadow (SFShadowView, capsule + toolbar panel):          opacity 0.297, sigma 9.62 pt, dy +2.26 pt
 * Both images are pure black (0,0,0) and fully transparent inside the shape, so the shadow never shows through glass.
 * Which of our bars gets which image follows the asset names (not traced further).
 *
 * Contract: draws behind the content, outside the shape only; strength 0..1 scales the opacity (used while bars
 * shrink/fade). Blur uses BlurMaskFilter (hardware-drawn on API 28+; on 26-27 the edge is not blurred).
 * Skia radius->sigma: sigma = 0.57735 * radius + 0.5 (px). */
internal object IosShadow {
    class Spec(val alpha: Float, val sigma: Dp, val dy: Dp)
    val ActiveTab = Spec(0.138f, 6.76.dp, 5.30.dp)
    val CapsuleWithToolbar = Spec(0.297f, 9.62.dp, 2.26.dp)
}

internal fun Modifier.iosShadow(spec: IosShadow.Spec, shape: Shape, strength: Float = 1f): Modifier =
    if (strength <= 0f) this else drawWithCache {
        val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }.asAndroidPath()
        val sigmaPx = spec.sigma.toPx()
        val dy = spec.dy.toPx()
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb((255 * spec.alpha * strength.coerceIn(0f, 1f)).roundToInt(), 0, 0, 0)
            maskFilter = android.graphics.BlurMaskFilter(((sigmaPx - 0.5f) / 0.57735f).coerceAtLeast(0.1f), android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        onDrawBehind {
            drawIntoCanvas { c ->
                val nc = c.nativeCanvas
                nc.save(); nc.clipOutPath(path); nc.translate(0f, dy); nc.drawPath(path, paint); nc.restore()
            }
        }
    }
