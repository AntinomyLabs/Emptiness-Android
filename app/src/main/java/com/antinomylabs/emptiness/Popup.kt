package com.antinomylabs.emptiness

import android.content.Context
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView

/** A menu in the look of the sidebar. */
class Popup(context: Context) {
    private val margin = (8 * context.resources.displayMetrics.density).toInt()
    private val inflater = LayoutInflater.from(context)
    private val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val window = PopupWindow(rows, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true)

    init {
        window.setBackgroundDrawable(context.getDrawable(R.drawable.panel))
        window.elevation = margin.toFloat()
        window.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED // it may cover the keyboard
    }

    /** Something to do, or to turn on and off when it `isOn` or not. */
    fun add(title: Int, isOn: Boolean? = null, action: () -> Unit) {
        val row = row(title)
        if (isOn != null) option(row, if (isOn) "■" else "□", isOn)
        row.setOnClickListener { close(action) }
    }

    /** One of several. */
    fun <T> choose(title: Int, among: Map<T, Int>, chosen: T, action: (T) -> Unit) {
        val row = row(title)
        row.background = null
        for ((one, name) in among) {
            option(row, row.context.getString(name), one == chosen).setOnClickListener { close { action(one) } }
        }
    }

    fun addLine() {
        inflater.inflate(R.layout.menu_line, rows)
    }

    /** Below something, and ending where that ends. */
    fun show(anchor: View) {
        rows.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        window.width = rows.measuredWidth
        window.showAsDropDown(anchor, -margin, 0, Gravity.END)
    }

    private fun close(action: () -> Unit) {
        window.dismiss()
        action()
    }

    private fun row(title: Int): ViewGroup {
        val row = inflater.inflate(R.layout.menu_row, rows, false) as ViewGroup
        row.findViewById<TextView>(R.id.title).setText(title)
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
