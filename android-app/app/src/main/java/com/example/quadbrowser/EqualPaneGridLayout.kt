package com.example.quadbrowser

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.OverScroller
import kotlin.math.abs

/**
 * A deterministic grid with a fixed 2-column layout: every pane receives the
 * same measured cell size. The number of rows adapts to how many children
 * are attached.
 *
 * Up to [MAX_FIT_PANES] panes fill the available height exactly (2 rows of
 * equal size, as before). Beyond that, every row keeps the same height it has
 * with 4 panes (half of the visible area) and the grid scrolls vertically, so
 * the extra rows sit below the first screen and are reached by dragging down.
 */
class EqualPaneGridLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : GridLayout(context, attrs, defStyleAttr) {

    private val columns = 2

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val scroller = OverScroller(context)
    private var velocityTracker: VelocityTracker? = null
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFlingVelocity = ViewConfiguration.get(context).scaledMaximumFlingVelocity
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var isScrolling = false
    private var contentTotalHeight = 0
    private var viewportContentHeight = 0

    private companion object {
        const val MAX_FIT_PANES = 4
    }

    init {
        columnCount = columns
        rowCount = 2
        useDefaultMargins = false
        // Each viewport host owns its exact cell; keep the grid itself bounded too.
        clipChildren = true
        clipToPadding = true
    }

    private fun visibleChildCount(): Int {
        var count = 0
        for (index in 0 until childCount) {
            if (getChildAt(index).visibility != View.GONE) count++
        }
        return count
    }

    private fun rowsForChildCount(count: Int): Int =
        if (count <= 0) 1 else ((count + columns - 1) / columns).coerceAtLeast(1)

    /** How many rows share the visible height: all of them up to 4 panes, always 2 beyond that. */
    private fun visibleRowsFor(count: Int, rows: Int): Int =
        if (count > MAX_FIT_PANES) 2 else rows

    private fun maxScrollY(): Int = (contentTotalHeight - viewportContentHeight).coerceAtLeast(0)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val measuredWidth = resolveSize(suggestedMinimumWidth, widthMeasureSpec)
        val measuredHeight = resolveSize(suggestedMinimumHeight, heightMeasureSpec)
        val contentWidth = (measuredWidth - paddingLeft - paddingRight).coerceAtLeast(0)
        val contentHeight = (measuredHeight - paddingTop - paddingBottom).coerceAtLeast(0)
        val visibleCount = visibleChildCount()
        val allRows = rowsForChildCount(visibleCount)
        val rows = visibleRowsFor(visibleCount, allRows)
        rowCount = allRows
        viewportContentHeight = contentHeight
        contentTotalHeight = contentHeight * allRows / rows

        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child.visibility == View.GONE) continue
            val params = child.layoutParams as? ViewGroup.MarginLayoutParams
            val row = index / columns
            val column = index % columns
            val slotLeft = contentWidth * column / columns
            val slotRight = contentWidth * (column + 1) / columns
            val slotTop = contentHeight * row / rows
            val slotBottom = contentHeight * (row + 1) / rows
            val childWidth = (slotRight - slotLeft - (params?.leftMargin ?: 0) - (params?.rightMargin ?: 0)).coerceAtLeast(0)
            val childHeight = (slotBottom - slotTop - (params?.topMargin ?: 0) - (params?.bottomMargin ?: 0)).coerceAtLeast(0)
            child.measure(
                MeasureSpec.makeMeasureSpec(childWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(childHeight, MeasureSpec.EXACTLY),
            )
        }
        setMeasuredDimension(measuredWidth, measuredHeight)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val contentWidth = (right - left - paddingLeft - paddingRight).coerceAtLeast(0)
        val contentHeight = (bottom - top - paddingTop - paddingBottom).coerceAtLeast(0)
        val visibleCount = visibleChildCount()
        val rows = visibleRowsFor(visibleCount, rowsForChildCount(visibleCount))
            val child = getChildAt(index)
            if (child.visibility == View.GONE) continue
            val params = child.layoutParams as? ViewGroup.MarginLayoutParams
            val row = index / columns
            val column = index % columns
            val slotLeft = paddingLeft + contentWidth * column / columns
            val slotRight = paddingLeft + contentWidth * (column + 1) / columns
            val slotTop = paddingTop + contentHeight * row / rows
            val slotBottom = paddingTop + contentHeight * (row + 1) / rows
            val childLeft = slotLeft + (params?.leftMargin ?: 0)
            val childTop = slotTop + (params?.topMargin ?: 0)
            val childRight = slotRight - (params?.rightMargin ?: 0)
            val childBottom = slotBottom - (params?.bottomMargin ?: 0)
            child.layout(childLeft, childTop, childRight, childBottom)
        }
        // If panes were removed/hidden the scrollable range may have shrunk.
        val limit = maxScrollY()
        if (scrollY > limit) scrollTo(0, limit)
    }

    // ---- vertical scrolling (only active when there are more than 4 panes) ----

    override fun computeVerticalScrollRange(): Int = contentTotalHeight + paddingTop + paddingBottom
    override fun computeVerticalScrollExtent(): Int = height
    override fun computeVerticalScrollOffset(): Int = scrollY

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(0, scroller.currY.coerceIn(0, maxScrollY()))
            postInvalidateOnAnimation()
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (maxScrollY() <= 0) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                lastY = ev.y
                isScrolling = false
                if (!scroller.isFinished) {
                    // A tap while the list is still flinging just stops it.
                    scroller.abortAnimation()
                    isScrolling = true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = ev.y - downY
                val dx = ev.x - downX
                if (!isScrolling && abs(dy) > touchSlop && abs(dy) > abs(dx) &&
                    canScrollVertically(if (dy < 0) 1 else -1)
                ) {
                    isScrolling = true
                    lastY = ev.y
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> isScrolling = false
        }
        return isScrolling
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (maxScrollY() <= 0) return super.onTouchEvent(ev)
        if (velocityTracker == null) velocityTracker = VelocityTracker.obtain()
        velocityTracker?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                lastY = ev.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isScrolling && abs(ev.y - downY) > touchSlop && abs(ev.y - downY) > abs(ev.x - downX)) {
                    isScrolling = true
                    lastY = ev.y
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (isScrolling) {
                    val delta = (lastY - ev.y).toInt()
                    if (delta != 0) {
                        scrollTo(0, (scrollY + delta).coerceIn(0, maxScrollY()))
                        lastY = ev.y
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (isScrolling) {
                    velocityTracker?.computeCurrentVelocity(1000, maxFlingVelocity.toFloat())
                    val velocityY = velocityTracker?.yVelocity ?: 0f
                    if (abs(velocityY) > minFlingVelocity) {
                        scroller.fling(0, scrollY, 0, (-velocityY).toInt(), 0, 0, 0, maxScrollY())
                        postInvalidateOnAnimation()
                    }
                }
                isScrolling = false
                velocityTracker?.recycle()
                velocityTracker = null
            }
            MotionEvent.ACTION_CANCEL -> {
                isScrolling = false
                velocityTracker?.recycle()
                velocityTracker = null
            }
        }
        return true
    }
}
