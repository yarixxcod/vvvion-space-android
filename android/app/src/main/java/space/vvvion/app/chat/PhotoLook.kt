package space.vvvion.app

/** The colours of the photo editor. The same numbers as on the site (src/lib/photo/filter.ts), so a photo looks alike wherever it was edited. */
internal data class Tune(val light: Int = 0, val contrast: Int = 0, val colour: Int = 0, val warmth: Int = 0) { val same get() = light == 0 && contrast == 0 && colour == 0 && warmth == 0 }

private val SAME = floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
/** First [a], then [b]. Rows of five; the last number of a row is an addition from 0 to 1. */
private fun join(a: FloatArray, b: FloatArray) = FloatArray(20) { at ->
    val row = at / 5; val column = at % 5
    (0 until 4).fold(if (column == 4) b[row * 5 + 4] else 0f) { sum, k -> sum + b[row * 5 + k] * a[k * 5 + column] }
}
private fun scale(r: Float, g: Float, b: Float, plus: Float = 0f) = floatArrayOf(r, 0f, 0f, 0f, plus, 0f, g, 0f, 0f, plus, 0f, 0f, b, 0f, plus, 0f, 0f, 0f, 1f, 0f)
private fun contrast(value: Float) = scale(value, value, value, (1 - value) / 2)
private fun saturate(value: Float): FloatArray {
    val r = .2126f * (1 - value); val g = .7152f * (1 - value); val b = .0722f * (1 - value)
    return floatArrayOf(r + value, g, b, 0f, 0f, r, g + value, b, 0f, 0f, r, g, b + value, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
}
private val SEPIA = floatArrayOf(.393f, .769f, .189f, 0f, 0f, .349f, .686f, .168f, 0f, 0f, .272f, .534f, .131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
private fun chain(vararg all: FloatArray) = all.fold(SAME, ::join)

internal enum class Look(val matrix: FloatArray) {
    NONE(SAME), BRIGHT(chain(saturate(1.25f), contrast(1.06f), scale(1.04f, 1.05f, 1.06f))), SUN(chain(saturate(1.12f), scale(1.1f, 1.03f, .88f, .01f))), ICE(chain(saturate(.88f), scale(.92f, 1.01f, 1.14f, .01f))),
    FILM(chain(saturate(.82f), contrast(.9f), scale(1.04f, 1f, .94f, .035f))), DUSK(chain(saturate(1.08f), contrast(1.1f), scale(1.03f, .92f, 1.1f))),
    OLD(chain(FloatArray(20) { SEPIA[it] * .72f + SAME[it] * .28f }, contrast(.94f))), DRAMA(chain(saturate(.78f), contrast(1.32f))), MONO(saturate(0f)), NOIR(chain(saturate(0f), contrast(1.38f)));
    val title get() = when (this) {
        NONE -> tr("Без эффекта", "Original", "Эффектсіз"); BRIGHT -> tr("Свежесть", "Fresh", "Сергек"); SUN -> tr("Солнце", "Sun", "Күн"); ICE -> tr("Иней", "Frost", "Қырау"); FILM -> tr("Плёнка", "Film", "Таспа")
        DUSK -> tr("Сумерки", "Dusk", "Ымырт"); OLD -> tr("Старое фото", "Old photo", "Ескі фото"); DRAMA -> tr("Контраст", "Drama", "Контраст"); MONO -> tr("Чёрно-белое", "Mono", "Ақ-қара"); NOIR -> tr("Нуар", "Noir", "Нуар")
    }
}
/** For Android's ColorMatrix, where an addition goes from 0 to 255. */
internal fun lookMatrix(look: Look, tune: Tune): FloatArray {
    val light = 1 + tune.light / 200f; val warm = tune.warmth / 100f
    val all = chain(look.matrix, saturate(1 + tune.colour / 100f), contrast(1 + tune.contrast / 200f), scale(light * (1 + warm * .14f), light * (1 + warm * .02f), light * (1 - warm * .14f)))
    return FloatArray(20) { if (it % 5 == 4) all[it] * 255f else all[it] }
}
