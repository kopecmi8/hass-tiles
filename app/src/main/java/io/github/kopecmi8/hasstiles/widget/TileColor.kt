package io.github.kopecmi8.hasstiles.widget

import androidx.annotation.StringRes
import io.github.kopecmi8.hasstiles.R

/**
 * The colors to pick from for an item ([io.github.kopecmi8.hasstiles.data.WidgetItem.color]): those of the
 * app's own that are easy to tell apart on a small icon. Saved by [id], which is what Home Assistant's tile card calls it.
 */
enum class TileColor(val id: String, val argb: Int, @StringRes val label: Int) {
    RED("red", EntityPresenter.RED, R.string.color_red),
    ORANGE("orange", EntityPresenter.ORANGE, R.string.color_orange),
    AMBER("amber", EntityPresenter.AMBER, R.string.color_yellow),
    GREEN("green", EntityPresenter.GREEN, R.string.color_green),
    TEAL("teal", EntityPresenter.TEAL, R.string.color_teal),
    BLUE("blue", EntityPresenter.BLUE, R.string.color_blue),
    PURPLE("purple", EntityPresenter.PURPLE, R.string.color_purple);

    companion object {
        /** The color saved as [id]; null for none, or one this version doesn't know. */
        fun of(id: String?): TileColor? = entries.firstOrNull { it.id == id }
    }
}
