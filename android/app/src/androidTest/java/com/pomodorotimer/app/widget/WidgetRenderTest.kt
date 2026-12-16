package com.pomodorotimer.app.widget

import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.test.platform.app.InstrumentationRegistry
import com.pomodorotimer.app.R
import org.junit.Assert.*
import org.junit.Test

class WidgetRenderTest {
    @Test fun applyRemoteViewsAtLauncherSizes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val data = WidgetData(context)
            val density = context.resources.displayMetrics.density
            fun exact(dp: Int) = View.MeasureSpec.makeMeasureSpec((dp * density).toInt(), View.MeasureSpec.EXACTLY)
            val sizes = mapOf(
                Kind.TIMER to listOf(Space(110, 40), Space(150, 120), Space(280, 70)),
                Kind.TODAY to listOf(Space(110, 40), Space(140, 140)),
                Kind.STATS to listOf(Space(110, 52), Space(250, 110), Space(300, 180)),
                Kind.CALENDAR to listOf(Space(180, 110), Space(250, 180), Space(300, 300)),
            )
            sizes.forEach { (kind, spaces) ->
                spaces.forEach { space ->
                    val parent = FrameLayout(context)
                    val views = data.render(kind, space, Style(transparency = 100))
                    val root = views.apply(context, parent)
                    root.measure(exact(space.width), exact(space.height))
                    root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                    assertEquals(0, root.findViewById<ImageView>(R.id.widget_backdrop).imageAlpha)
                    val id = when (space.panel(kind)) {
                        Panel.MONTH, Panel.FORTNIGHT -> R.id.calendar_widget_grid
                        Panel.BAR, Panel.CLOCK -> R.id.widget_action
                        Panel.SUMMARY -> R.id.widget_stats_today
                        Panel.WEEK -> R.id.widget_stats_chart
                    }
                    val content = root.findViewById<View>(id)
                    assertTrue("$kind $space", content.height > 0 && content.width > 0)
                    val changed = data.render(kind, space, Style(transparency = 0, tone = 2, content = 1))
                    changed.reapply(context, root)
                    assertEquals(255, root.findViewById<ImageView>(R.id.widget_backdrop).imageAlpha)
                    if (kind == Kind.CALENDAR) assertEquals(3, (content as LinearLayout).childCount)
                }
            }
        }
    }
}
