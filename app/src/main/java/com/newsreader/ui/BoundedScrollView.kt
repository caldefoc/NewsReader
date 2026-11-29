package com.newsreader.ui

import android.content.Context
import android.util.AttributeSet
import android.widget.ScrollView
import com.newsreader.R

class BoundedScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : ScrollView(context, attrs) {

    private val maxHeightRatio = context.obtainStyledAttributes(
        attrs,
        R.styleable.BoundedScrollView
    ).let { attributes ->
        attributes.getFloat(R.styleable.BoundedScrollView_maxHeightRatio, 0.4f)
            .also { attributes.recycle() }
    }.coerceIn(0.1f, 0.8f)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(heightMeasureSpec)
        val size = MeasureSpec.getSize(heightMeasureSpec)
        val boundedHeightSpec = if (mode == MeasureSpec.UNSPECIFIED) {
            heightMeasureSpec
        } else {
            MeasureSpec.makeMeasureSpec(
                minOf(size, (size * maxHeightRatio).toInt()),
                MeasureSpec.AT_MOST
            )
        }
        super.onMeasure(widthMeasureSpec, boundedHeightSpec)
    }
}
