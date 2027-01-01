// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.ui.common

// ============================================================================
// Файл: CookieLoader.kt
// Что это: фирменный индикатор загрузки в стиле Material You — вращающееся
//          «печенье», форма которого перетекает между правильными многоугольниками.
// За что отвечает:
//   • по кадрам накапливает время (LaunchedEffect + withFrameNanos);
//   • выбирает число сторон 4 → 6 → 7 → 8 → 9 → 10 → 11 → 12 и циклит;
//   • внутри каждой стадии (1 с) 0.7 с медленного вращения + 0.3 с ускорения
//     с кубическим разгоном, при этом угол непрерывен между морфингами;
//   • рисует скруглённый выпуклый многоугольник, вычитает «укус» и добавляет
//     полупрозрачные «крошки»-точки.
// Кто вызывает: ServersPane, MonitorPane, ChatListPane (индикаторы ожидания/загрузки).
// Ключевые символы: CookieLoader, roundedPolygonPath, COOKIE_SIDES.
// ============================================================================

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * Последовательность числа сторон «печенья»: квадрат (4), затем 6 → 7 → 8 → 9 →
 * 10 → 11 → 12; после 12-угольника цикл начинается снова с 4.
 * Sides of the Material You cookie shapes: 4, then 6 -> 7 -> ... -> 12, then reset.
 *
 * Обратите внимание: после 4 сразу идёт 6 (пятиугольника в последовательности
 * нет) — так задумано дизайном анимации.
 */
private val COOKIE_SIDES = intArrayOf(4, 6, 7, 8, 9, 10, 11, 12)

/** Длительность одной стадии (одна фигура) в секундах. */
private const val STAGE_SECONDS = 1f

/** Первые 0.7 с стадии фигура вращается медленно и равномерно. */
private const val SLOW_SECONDS = 0.7f

/** Угол медленного вращения за стадию (градусы). */
private const val SLOW_DEGREES = 60f

/** Дополнительный угол ускорения в оставшиеся 0.3 с (градусы). */
private const val ACCEL_DEGREES = 240f

/**
 * Анимированный индикатор загрузки «Material You cookie».
 * Material You cookie loading animation.
 *
 * Every shape spins slowly for 0.7 s, accelerates in the last 0.3 s and is then
 * replaced by the next shape (4 -> 6 -> 7 -> ... -> 12 sides, then back to 4).
 * The rotation angle stays continuous across the morphs, so the loader loops
 * smoothly while work is in progress.
 *
 * Устройство анимации:
 *  - время идёт по кадрам (`withFrameNanos`), поэтому анимация синхронна с
 *    vsync и плавна; при пропущенном кадре дельта ограничена 0.1 с, чтобы
 *    после сворачивания приложения печенье не «прыгало»;
 *  - стадия = 1 с: 0.7 с линейного медленного поворота на 60°, затем 0.3 с
 *    разгона с кубической кривой ещё на 240° (итого 300° за стадию);
 *  - полный угол = `index * 300° + slow + accel`, поэтому на стыке стадий
 *    (в момент смены числа сторон) угол не сбрасывается и вращение выглядит
 *    непрерывным;
 *  - форма — скруглённый многоугольник минус круглый «укус» у правого края
 *    (угол -0.9 рад) плюс три полупрозрачные «крошки».
 *
 * Пока Composable в композиции, корутина бесконечно обновляет `elapsed`,
 * вызывая перерисовку Canvas; при уходе с экрана эффект отменяется.
 *
 * @param modifier внешний модификатор; к нему добавляется размер [size].
 * @param size сторона квадрата индикатора (по умолчанию 32.dp).
 * @param color цвет печенья (по умолчанию primary текущей темы).
 */
@Composable
fun CookieLoader(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    // Время в секундах с момента запуска; обновляется на каждом кадре.
    var elapsed by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        // Запоминаем метку предыдущего кадра, чтобы считать дельту.
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            // Наносекунды -> секунды; дельта ограничена 0.1 с на случай подвисаний.
            elapsed += ((now - last) / 1_000_000_000f).coerceAtMost(0.1f)
            last = now
        }
    }

    // Canvas перерисовывается при каждом изменении elapsed (чтение состояния
    // внутри лямбды отрисовки само подписывает её на обновления).
    Canvas(modifier.size(size)) {
        val t = elapsed
        // Номер текущей стадии и локальное время внутри неё [0, 1).
        val index = floor(t / STAGE_SECONDS).toInt()
        val local = t - index * STAGE_SECONDS
        // Число сторон выбирается по модулю — цикл 4, 6..12, снова 4.
        val sides = COOKIE_SIDES[index % COOKIE_SIDES.size]

        // Медленная часть: линейно 0..60° за первые 0.7 с, затем замирает.
        val slow = (local.coerceAtMost(SLOW_SECONDS) / SLOW_SECONDS) * SLOW_DEGREES
        // Ускорение: оставшиеся 0.3 с, нормированный прогресс 0..1...
        val accelT = ((local - SLOW_SECONDS) / (STAGE_SECONDS - SLOW_SECONDS)).coerceIn(0f, 1f)
        // ...и кубическая кривая (плавный старт, резкий разгон в конце) на 240°.
        val accel = ACCEL_DEGREES * accelT * accelT * accelT
        // Полный угол непрерывен: вклад прошлых стадий + текущие slow + accel.
        val angle = index * (SLOW_DEGREES + ACCEL_DEGREES) + slow + accel

        // Геометрия: центр, радиус ~86% от половины меньшей стороны,
        // радиус скругления углов ~26% радиуса.
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val radius = min(cx, cy) * 0.86f
        val corner = radius * 0.26f
        val polygon = roundedPolygonPath(sides, cx, cy, radius, corner)

        // A little bite on the edge makes the shapes read as cookies, not plain polygons.
        // «Укус» — круг, вырезанный из многоугольника: центр смещён к краю
        // под углом -0.9 рад (чуть выше правой стороны), радиус ~26% радиуса.
        val biteAngle = -0.9f
        val biteCenter = Offset(
            cx + radius * 0.78f * cos(biteAngle),
            cy + radius * 0.78f * sin(biteAngle),
        )
        val biteRadius = radius * 0.26f
        val bite = Path().apply {
            addOval(
                Rect(
                    left = biteCenter.x - biteRadius,
                    top = biteCenter.y - biteRadius,
                    right = biteCenter.x + biteRadius,
                    bottom = biteCenter.y + biteRadius,
                ),
            )
        }
        // Булева разность: многоугольник минус круг-укус = силуэт печенья.
        val cookie = Path()
        cookie.op(polygon, bite, PathOperation.Difference)

        // Поворачиваем всё вокруг центра на вычисленный угол.
        rotate(degrees = angle, pivot = Offset(cx, cy)) {
            drawPath(cookie, color)
            // Cookie chips (cut-out looking dots).
            // Три полупрозрачные «крошки» в фиксированных точках относительно
            // центра; вращаются вместе с печеньем, потому что внутри rotate.
            val chip = color.copy(alpha = 0.35f)
            drawCircle(chip, radius = radius * 0.075f, center = Offset(cx - radius * 0.22f, cy - radius * 0.12f))
            drawCircle(chip, radius = radius * 0.06f, center = Offset(cx + radius * 0.10f, cy + radius * 0.22f))
            drawCircle(chip, radius = radius * 0.05f, center = Offset(cx - radius * 0.08f, cy + radius * 0.42f))
        }
    }
}

/**
 * Строит путь скруглённого выпуклого многоугольника.
 * Rounded convex polygon traced clockwise starting from the top vertex.
 *
 * Вершины располагаются на окружности радиуса [radius]; первая вершина — вверху
 * (угол -90°), остальные равномерно по часовой стрелке. У каждого угла вместо
 * острого стыка рисуется квадратичная кривая Безье: от точки на расстоянии [corner]
 * до вершины по предыдущему ребру к точке на таком же расстоянии по следующему.
 * Если ребро короче, скругление ужимается до половины длины ребра, чтобы
 * соседние дуги не перехлёстывались.
 *
 * @param sides число сторон; при < 3 возвращается пустой путь.
 * @param cx координата центра по X.
 * @param cy координата центра по Y.
 * @param radius радиус описанной окружности (расстояние до вершин).
 * @param corner желаемый радиус скругления угла (в пикселях).
 * @return замкнутый [Path] многоугольника.
 */
private fun roundedPolygonPath(
    sides: Int,
    cx: Float,
    cy: Float,
    radius: Float,
    corner: Float,
): Path {
    val path = Path()
    // Многоугольник с менее чем тремя сторонами не нарисовать.
    if (sides < 3) return path
    // Вершины по окружности: старт сверху (-90°), далее по +360°/sides.
    val points = List(sides) { i ->
        val angle = (-90.0 + i * 360.0 / sides) * PI / 180.0
        Offset(cx + (radius * cos(angle)).toFloat(), cy + (radius * sin(angle)).toFloat())
    }
    for (i in points.indices) {
        val prev = points[(i - 1 + sides) % sides]
        val cur = points[i]
        val next = points[(i + 1) % sides]
        // Векторы от текущей вершины к соседним и их длины.
        val toPrev = prev - cur
        val toNext = next - cur
        val lenPrev = toPrev.getDistance()
        val lenNext = toNext.getDistance()
        // Вырожденные рёбра пропускаем (защита от деления на ноль).
        if (lenPrev == 0f || lenNext == 0f) continue
        // Фактический отступ скругления, не больше половины каждого ребра.
        val r = min(corner, min(lenPrev, lenNext) / 2f)
        // Точки начала и конца дуги скругления на соседних рёбрах.
        val start = Offset(cur.x + toPrev.x / lenPrev * r, cur.y + toPrev.y / lenPrev * r)
        val end = Offset(cur.x + toNext.x / lenNext * r, cur.y + toNext.y / lenNext * r)
        // Первую точку задаём moveTo, остальные соединяем lineTo.
        if (i == 0) path.moveTo(start.x, start.y) else path.lineTo(start.x, start.y)
        // Квадратичная кривая с опорной точкой в самой вершине сглаживает угол.
        path.quadraticTo(cur.x, cur.y, end.x, end.y)
    }
    path.close()
    return path
}
