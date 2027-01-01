// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.ui.onboarding

// ============================================================================
// Файл: WelcomeScreen.kt
// Что это: самый первый экран приложения — системные обои, их плавное размытие
//   за ~1.2 с и печатающееся приветствие на 5 языках (ru/en/zh/de/ar).
// За что отвечает: анимация размытия фона (cross-window blur), эффект
//   «печатающей машинки» с курсором, кнопка-стрелка «Начать» → onStart().
// Кто вызывает: OnboardingFlow на шаге WELCOME.
// Ключевые символы: WelcomeScreen, AnimateBlurBehind, TypewriterGreeting.
// ============================================================================

import android.app.Activity
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scrirc.app.R
import com.scrirc.app.ui.common.SystemBarAppearance
import com.scrirc.app.ui.theme.GoogleSansFlex
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val BLUR_DURATION_MS = 1200
private const val BLUR_RADIUS_DP = 26f
private const val TYPE_DELAY_MS = 140L
private const val HOLD_DELAY_MS = 1500L
private const val ERASE_DELAY_MS = 70L
private const val NEXT_GREETING_DELAY_MS = 350L
private const val CURSOR_BLINK_MS = 530L

/** One greeting typed by the welcome animation. [rtl] selects right-to-left layout. */
private data class Greeting(val text: String, val rtl: Boolean)

/**
 * First-launch screen: the real system wallpaper shows through the translucent
 * window behind it and blurs over 1.2 s (system cross-window blur on Android 12+;
 * on Android 11 the dimming scrim still animates in) while a typewriter writes
 * "Hello!", erases it and greets in Russian, Chinese, German and Arabic (RTL).
 * The circular arrow button leads to the setup steps.
 */
@Composable
fun WelcomeScreen(onStart: () -> Unit) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }

    AnimateBlurBehind(started = started)

    val scrimAlpha by animateFloatAsState(
        targetValue = if (started) 0.42f else 0.12f,
        animationSpec = tween(durationMillis = BLUR_DURATION_MS, easing = FastOutSlowInEasing),
        label = "wallpaperScrim",
    )

    // White icons over the wallpaper regardless of the app theme.
    SystemBarAppearance(lightIcons = true)

    Box(modifier = Modifier.fillMaxSize()) {
        // Transparent root: the window itself draws the wallpaper behind us.
        // Only the dimming gradient is painted on top of it.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = scrimAlpha * 0.9f),
                            Color.Black.copy(alpha = scrimAlpha * 0.35f),
                            Color.Black.copy(alpha = scrimAlpha),
                        ),
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(72.dp))
            TypewriterGreeting(modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.weight(1f))
            FilledIconButton(
                onClick = onStart,
                shape = CircleShape,
                modifier = Modifier
                    .size(72.dp)
                    .shadow(8.dp, CircleShape, clip = false),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_forward),
                    contentDescription = stringResource(R.string.welcome_start_cd),
                    modifier = Modifier.size(32.dp),
                )
            }
            Spacer(Modifier.height(48.dp))
        }
    }
}

/**
 * Animates the system blur of everything behind the (translucent) activity
 * window, which on the welcome screen is the real wallpaper. Cross-window blur
 * exists from Android 12; on Android 11 the scrim animation carries the effect.
 * The blur is removed when the welcome screen leaves composition.
 */
@Composable
private fun AnimateBlurBehind(started: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return

    val activity = LocalContext.current as? Activity ?: return
    val targetRadiusPx = with(activity.resources.displayMetrics) { (BLUR_RADIUS_DP * density).roundToInt() }

    DisposableEffect(activity) {
        onDispose { updateBlurBehind(activity, enabled = false, radiusPx = 0) }
    }

    LaunchedEffect(started, activity) {
        if (!started) return@LaunchedEffect
        val startMs = SystemClock.uptimeMillis()
        // Step on choreographer frames so the radius change is smooth without
        // running an Android View animation outside Compose's lifecycle.
        while (true) {
            withFrameNanos { }
            val fraction = ((SystemClock.uptimeMillis() - startMs).toFloat() / BLUR_DURATION_MS)
                .coerceIn(0f, 1f)
            val radius = (FastOutSlowInEasing.transform(fraction) * targetRadiusPx).roundToInt()
            updateBlurBehind(activity, enabled = true, radiusPx = radius)
            if (fraction >= 1f) break
        }
    }
}

private fun updateBlurBehind(activity: Activity, enabled: Boolean, radiusPx: Int) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val window = activity.window
    val flags = WindowManager.LayoutParams.FLAG_BLUR_BEHIND
    if (enabled && window.attributes.flags and flags == 0) {
        window.addFlags(flags)
    } else if (!enabled && window.attributes.flags and flags != 0) {
        window.clearFlags(flags)
    }
    if (window.attributes.blurBehindRadius != radiusPx) {
        val params = window.attributes
        params.blurBehindRadius = radiusPx
        window.attributes = params
    }
}

@Composable
private fun TypewriterGreeting(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // "Hello!" first, then the same greeting in the other shipped languages.
    val greetings = remember(context) {
        listOf(
            Greeting(context.getString(R.string.greeting_en), rtl = false),
            Greeting(context.getString(R.string.greeting_ru), rtl = false),
            Greeting(context.getString(R.string.greeting_zh), rtl = false),
            Greeting(context.getString(R.string.greeting_de), rtl = false),
            Greeting(context.getString(R.string.greeting_ar), rtl = true),
        )
    }

    var text by remember { mutableStateOf("") }
    var rtl by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(true) }
    var cursorVisible by remember { mutableStateOf(true) }

    LaunchedEffect(greetings) {
        while (true) {
            for (greeting in greetings) {
                rtl = greeting.rtl
                typing = true
                cursorVisible = true
                val full = greeting.text
                // Type letter by letter: H| He| Hel| Hell| Hello| Hello!|
                for (end in 1..full.length) {
                    text = full.substring(0, end)
                    delay(TYPE_DELAY_MS)
                }
                // Hold the finished greeting, then erase in reverse order.
                typing = false
                delay(HOLD_DELAY_MS)
                typing = true
                cursorVisible = true
                for (end in full.length - 1 downTo 0) {
                    text = full.substring(0, end)
                    delay(ERASE_DELAY_MS)
                }
                delay(NEXT_GREETING_DELAY_MS)
            }
        }
    }

    // Cursor blinks only while a finished greeting is held on screen.
    LaunchedEffect(typing) {
        if (typing) {
            cursorVisible = true
        } else {
            while (true) {
                delay(CURSOR_BLINK_MS)
                cursorVisible = !cursorVisible
            }
        }
    }

    Text(
        text = text + if (cursorVisible) "|" else "",
        modifier = modifier,
        textAlign = TextAlign.Center,
        style = TextStyle(
            fontFamily = GoogleSansFlex,
            fontWeight = FontWeight.Bold,
            fontSize = 60.sp,
            lineHeight = 68.sp,
            letterSpacing = 0.5.sp,
            color = Color.White,
            textDirection = if (rtl) TextDirection.Rtl else TextDirection.Ltr,
            shadow = Shadow(
                color = Color.Black.copy(alpha = 0.55f),
                offset = Offset(0f, 2f),
                blurRadius = 10f,
            ),
        ),
    )
}
