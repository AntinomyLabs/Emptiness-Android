package com.antinomylabs.emptiness

import android.content.Context
import android.graphics.Rect
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min

/** A menu in the look of the sidebar. */
class Popup(context: Context) {
    private val margin = (8 * context.resources.displayMetrics.density).toInt()
    private val inflater = LayoutInflater.from(context)
    private val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val panel = context.getDrawable(R.drawable.panel)!!
    private val window = PopupWindow(ScrollView(context).apply { addView(rows) }, 0, 0, true)

    init {
        window.setBackgroundDrawable(panel)
        window.elevation = margin.toFloat()
        window.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED // it may cover the keyboard
    }

    /** Something to do, or to turn on and off when it `isOn` or not. */
    fun add(title: Int, isOn: Boolean? = null, action: () -> Unit) = add(rows.context.getString(title), isOn, action)

    fun add(title: String, isOn: Boolean? = null, action: () -> Unit) {
        val row = row(title)
        if (isOn != null) option(row, if (isOn) "■" else "□", isOn)
        row.setOnClickListener { close(action) }
    }

    /** One of several. */
    fun <T> choose(title: Int, among: Map<T, Int>, chosen: T, action: (T) -> Unit) {
        val row = row(rows.context.getString(title))
        row.background = null
        for ((one, name) in among) {
            option(row, row.context.getString(name), one == chosen).setOnClickListener { close { action(one) } }
        }
    }

    fun addLine() {
        inflater.inflate(R.layout.menu_line, rows)
    }

    /** Below something, and ending where that ends. Above it, if there is more room. A longer one can be scrolled. */
    fun show(anchor: View) {
        rows.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val padding = Rect().also(panel::getPadding)
        val wanted = rows.measuredHeight + padding.top + padding.bottom
        val (left, top) = IntArray(2).also(anchor::getLocationInWindow)
        val bars = anchor.rootWindowInsets.getInsets(WindowInsets.Type.systemBars())
        val bottom = top + anchor.height
        val above = top - bars.top
        val below = anchor.rootView.height - bars.bottom - bottom
        val isBelow = wanted <= below || below >= above
        window.width = rows.measuredWidth
        window.height = min(wanted, if (isBelow) below else above)
        val x = max(margin, left + anchor.width - margin - window.width)
        window.showAtLocation(anchor, Gravity.TOP or Gravity.START, x, if (isBelow) bottom else top - window.height)
    }

    private fun close(action: () -> Unit) {
        window.dismiss()
        action()
    }

    private fun row(title: String): ViewGroup {
        val row = inflater.inflate(R.layout.menu_row, rows, false) as ViewGroup
        row.findViewById<TextView>(R.id.title).text = title
        rows.addView(row)
        return row
    }

    private fun option(row: ViewGroup, name: String, isChosen: Boolean): View {
        val option = inflater.inflate(R.layout.menu_option, row, false) as TextView
        option.text = name
        option.isSelected = isChosen
        row.addView(option)
        return option
    }
}
