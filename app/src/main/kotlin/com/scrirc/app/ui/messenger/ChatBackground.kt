// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * Файл декоративного фона чата: рисует «лаиовидные» (lava-lamp) пятна,
 * медленно плавающие под лентой сообщений. Чисто визуальный слой без
 * бизнес-логики и без обращений к ViewModel/БД.
 *
 * Кто вызывает: ChatScreen.kt (ChatBackground(Modifier.fillMaxSize()) внутри
 * Box под списком сообщений).
 *
 * Ключевые символы:
 *  - LavaBlob — изменяемое состояние одного пятна (позиция, скорость, радиус);
 *  - ChatBackground — composable-фон: палитра из цветов Material You, генерация
 *    пятен, покадровый цикл симуляции и отрисовка радиальных градиентов;
 *  - stepBlobs — шаг физики: движение, отражение от краёв и мягкие коллизии.
 */
package com.scrirc.app.ui.messenger

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Изменяемое состояние одного «лаиового» пятна фона.
 *
 * Поля хранятся в пикселях (не в dp), чтобы физика и Canvas работали в одной
 * системе координат без пересчётов на каждом кадре.
 *
 * @property x горизонтальная координата центра пятна (px).
 * @property y вертикальная координата центра пятна (px).
 * @property vx горизонтальная составляющая скорости (px/сек).
 * @property vy вертикальная составляющая скорости (px/сек).
 * @property radius радиус пятна (px); фиксирован после создания.
 */
private class LavaBlob(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    val radius: Float,
)

/**
 * Тёмный фон чата с медленными «лаиовыми» пузырями. Пятна дрейфуют,
 * отскакивают от краёв и мягко сталкиваются друг с другом; радиальные
 * градиенты делают их похожими на размытую лаву, а не на жёсткие круги.
 *
 * Побочные эффекты: запускает бесконечный покадровый цикл (`withFrameNanos`),
 * который мутирует список [LavaBlob] и инкрементит `tick`, перерисовывая
 * только фазу отрисовки Canvas (без рекомпозиции).
 *
 * @param modifier модификатор внешнего контейнера (обычно fillMaxSize()).
 * Используется в ChatScreen как подложка под LazyColumn сообщений.
 */
@Composable
internal fun ChatBackground(modifier: Modifier = Modifier) {
    // --- Цветовая схема: подбираем базовый фон и палитру под текущую тему ---
    val scheme = MaterialTheme.colorScheme
    // Определяем тёмную тему по яркости surface (порог 0.5).
    val dark = scheme.surface.luminance() < 0.5f
    // Базовый фон — surface, слегка подмешанный к чёрному: в тёмной теме
    // сильнее (0.35), в светлой слабее (0.14), чтобы пятна читались контрастнее.
    val base = lerp(scheme.surface, Color.Black, if (dark) 0.35f else 0.14f)
    // Три акцентных цвета Material You — циклично назначаются пятнам.
    val palette = listOf(scheme.primary, scheme.secondary, scheme.tertiary)
    val density = LocalDensity.current

    BoxWithConstraints(modifier.background(base)) {
        // Фактический размер области в пикселях нужен для физики и генерации.
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        // Защита от нулевых/отрицательных размеров (например, до первого layout).
        if (width <= 0f || height <= 0f) return@BoxWithConstraints

        // --- Генерация пятен (детерминированная, пересоздаётся при смене размера) ---
        val blobs = remember(width, height) {
            // Фиксированный seed (7) — одинаковая стартовая композиция при каждом входе.
            val random = Random(7)
            val minSide = min(width, height)
            List(5) {
                // Радиус — 16–28% меньшей стороны: пятна крупные и перекрываются.
                val radius = minSide * (0.16f + random.nextFloat() * 0.12f)
                // Скорость 10–22 dp/сек в px: намеренно медленное, успокаивающее движение.
                val speed = with(density) { (10 + random.nextFloat() * 12).dp.toPx() }
                // Случайное направление по окружности (0..2π).
                val angle = random.nextFloat() * (2f * Math.PI.toFloat())
                LavaBlob(
                    // Стартовая позиция внутри границ с учётом радиуса (coerceAtLeast(1f)
                    // защищает от вырожденного диапазона, если пятно больше экрана).
                    x = radius + random.nextFloat() * (width - 2 * radius).coerceAtLeast(1f),
                    y = radius + random.nextFloat() * (height - 2 * radius).coerceAtLeast(1f),
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed,
                    radius = radius,
                )
            }
        }
        // Счётчик кадров: чтение его в Canvas инвалидирует только draw-фазу
        // (Compose пропускает рекомпозицию и layout, перерисовывая лишь Canvas).
        var tick by remember { mutableIntStateOf(0) }
        // --- Покадровый цикл симуляции ---
        LaunchedEffect(width, height) {
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                // dt в секундах; ограничение 0.05 с (как ~20 FPS) не даёт пятнам
                // «телепортироваться» после подвисания/паузы кадров.
                val dt = ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
                last = now
                stepBlobs(blobs, width, height, dt)
                tick++
            }
        }

        // Прозрачность ядра пятна: в тёмной теме чуть ярче, в светлой — мягче.
        val blobAlpha = if (dark) 0.34f else 0.24f
        Canvas(Modifier.fillMaxSize()) {
            // Reading tick inside the draw lambda invalidates only the draw phase each frame.
            // Холостое чтение tick — единственная причина перерисовки этого Canvas.
            if (tick < 0) return@Canvas
            blobs.forEachIndexed { index, blob ->
                // Цвета циклично переиспользуются из палитры из трёх элементов.
                val color = palette[index % palette.size]
                val center = Offset(blob.x, blob.y)
                // Радиальный градиент с тремя опорными точками: яркое ядро (alpha),
                // полупрозрачная середина (45% alpha) и полностью прозрачный край (0)
                // — создаёт эффект размытого пятна без размытия по гауссу.
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            color.copy(alpha = blobAlpha),
                            color.copy(alpha = blobAlpha * 0.45f),
                            color.copy(alpha = 0f),
                        ),
                        center = center,
                        radius = blob.radius,
                    ),
                    radius = blob.radius,
                    center = center,
                )
            }
        }
    }
}

/**
 * Один шаг физики лаиовых пятен за интервал [dt] секунд.
 *
 * Два этапа:
 *  1) интегрирование позиций, отражение от стенок и «зажим» в границы;
 *  2) мягкое расталкивание пересекающихся пар пятен (упругий обмен
 *     проекциями скоростей вдоль нормали столкновения, как у равных масс).
 *
 * @param blobs список пятен; мутируется на месте (позиции и скорости).
 * @param width ширина области в px.
 * @param height высота области в px.
 * @param dt шаг времени в секундах (уже ограничен сверху в ChatBackground).
 */
private fun stepBlobs(blobs: List<LavaBlob>, width: Float, height: Float, dt: Float) {
    // --- Этап 1: движение и отражение от краёв ---
    for (blob in blobs) {
        blob.x += blob.vx * dt
        blob.y += blob.vy * dt
        // При выходе за левую/верхнюю границу возвращаем центр на радиус
        // и разворачиваем соответствующую скорость (abs — чтобы гарантировать знак).
        if (blob.x - blob.radius < 0f) {
            blob.x = blob.radius
            blob.vx = kotlin.math.abs(blob.vx)
        } else if (blob.x + blob.radius > width) {
            blob.x = width - blob.radius
            blob.vx = -kotlin.math.abs(blob.vx)
        }
        if (blob.y - blob.radius < 0f) {
            blob.y = blob.radius
            blob.vy = kotlin.math.abs(blob.vy)
        } else if (blob.y + blob.radius > height) {
            blob.y = height - blob.radius
            blob.vy = -kotlin.math.abs(blob.vy)
        }
        // Страховка от «вылета» за границы на очень маленьких экранах, где
        // диаметр пятна больше области: min/max не дают инвертировать диапазон.
        blob.x = blob.x.coerceIn(min(blob.radius, width / 2f), (width - blob.radius).coerceAtLeast(width / 2f))
        blob.y = blob.y.coerceIn(min(blob.radius, height / 2f), (height - blob.radius).coerceAtLeast(height / 2f))
    }
    // --- Этап 2: попарные мягкие коллизии ---
    for (i in blobs.indices) {
        for (j in i + 1 until blobs.size) {
            val a = blobs[i]
            val b = blobs[j]
            val dx = b.x - a.x
            val dy = b.y - a.y
            val dist = sqrt(dx * dx + dy * dy)
            // «Мягкий» порог столкновения — 72% суммы радиусов: пятна начинают
            // расталкиваться ещё немного перекрываясь, поэтому не выглядят
            // упругими бильярдными шарами (0.72 — подобранный коэффициент).
            val minDist = (a.radius + b.radius) * 0.72f
            if (dist <= 0f || dist >= minDist) continue
            // Единичная нормаль от a к b.
            val nx = dx / dist
            val ny = dy / dist
            // Расталкиваем оба пятна поровну, чтобы убрать перекрытие.
            val overlap = (minDist - dist) / 2f
            a.x -= nx * overlap
            a.y -= ny * overlap
            b.x += nx * overlap
            b.y += ny * overlap
            // Equal-mass collision: swap the velocity components along the collision normal.
            // Проекции скоростей на нормаль; обменяем их, только если пятна
            // сближаются (va - vb > 0), иначе они уже разлетаются — не трогаем.
            val va = a.vx * nx + a.vy * ny
            val vb = b.vx * nx + b.vy * ny
            if (va - vb > 0f) {
                a.vx += (vb - va) * nx
                a.vy += (vb - va) * ny
                b.vx += (va - vb) * nx
                b.vy += (va - vb) * ny
            }
        }
    }
}
