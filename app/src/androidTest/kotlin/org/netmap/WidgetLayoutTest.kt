package org.netmap

import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.netmap.core.model.CountryStat
import org.netmap.core.model.TodaySummary
import org.netmap.widget.WidgetUpdater

/** Das Widget-Layout muss sich als RemoteViews aufbauen lassen (wie im Launcher). */
@RunWith(AndroidJUnit4::class)
class WidgetLayoutTest {
    @Test
    fun widgetInflatesWithCountsAndCountries() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val summary = TodaySummary(
            42,
            listOf(CountryStat("DE", "Germany", 20, 0), CountryStat("US", "United States", 15, 0), CountryStat("IE", "Ireland", 7, 0)),
        )
        val views = WidgetUpdater.buildViews(ctx, summary, running = true)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val v = views.apply(ctx, FrameLayout(ctx))
            val count = v.findViewById<TextView>(R.id.widget_count).text.toString()
            val countries = v.findViewById<TextView>(R.id.widget_countries).text.toString()
            val toggle = v.findViewById<TextView>(R.id.widget_toggle).text.toString()
            assertTrue(count, count.contains("42"))
            assertTrue(countries, countries.contains("DE 20") && countries.contains("US 15") && countries.contains("IE 7"))
            assertEquals(ctx.getString(R.string.action_stop), toggle)
        }
    }
}
