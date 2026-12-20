package com.antinomylabs.emptiness

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView

/** The answers to a question of Emptiness, as buttons. */
class Answers(private val list: LinearLayout) {
    private var shown: Pair<Open, Question>? = null

    fun show(open: Open?) {
        val now = open?.question()?.let { open to it }
        if (now == shown) return
        shown = now
        list.removeAllViews()
        val (asking, question) = now ?: return
        for ((key, words) in question.answers) {
            val button = LayoutInflater.from(list.context).inflate(R.layout.answer, list, false) as TextView
            button.text = words
            button.setOnClickListener { asking.answer(question.text, key) }
            list.addView(button)
        }
    }
}

/**
 * A conversation with the answers below it. They are hidden where they would leave too little of it to read the question,
 * as above a keyboard. The answers in the conversation can be tapped too.
 */
class WithAnswers(context: Context, attributes: AttributeSet) : LinearLayout(context, attributes) {
    private val answers by lazy { getChildAt(1) }
    private val least = LEAST * resources.displayMetrics.density

    /** What is decided here may not depend on what is shown now, or the two would take turns. */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        answers.measure(widthMeasureSpec, MeasureSpec.UNSPECIFIED)
        val fits = MeasureSpec.getSize(heightMeasureSpec) - answers.measuredHeight >= least
        answers.visibility = if (fits) VISIBLE else GONE
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private companion object {
        /** In dp, about 14 lines. */
        const val LEAST = 280
    }
}
