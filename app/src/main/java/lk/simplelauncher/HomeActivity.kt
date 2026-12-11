package lk.simplelauncher

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import java.util.Calendar
import kotlin.concurrent.thread

/**
 * The whole launcher. Over a wallpaper it shows frosted-glass panels:
 *
 *  - a sidebar (apps, TV, settings),
 *  - a top bar (Settings and Network buttons, Wi-Fi, time and date),
 *  - a clock card, a weather card and a five-day forecast,
 *  - one row of apps.
 *
 * OK opens an app. Holding OK (or pressing Menu) on an app offers Hide,
 * App info and Uninstall. Hidden apps: press Up five more times once the
 * focus is on the top bar.
 *
 * The wallpaper follows the time of day. Left alone for a few minutes the
 * panels fade away and only the picture and a large clock remain, until a key
 * is pressed.
 */
class HomeActivity : Activity() {

    private class App(
        val component: ComponentName,
        val label: String,
        val banner: Drawable?,
        val icon: Drawable,
        val isSystem: Boolean,
    ) {
        val pkg: String get() = component.packageName

        /** One app can have several tiles, so tiles go by activity. */
        val key: String get() = component.flattenToShortString()
    }

    private val prefs by lazy { getSharedPreferences("launcher", Context.MODE_PRIVATE) }
    private val main = Handler(Looper.getMainLooper())
    private lateinit var appRow: LinearLayout
    private lateinit var appScroller: HorizontalScrollView
    private lateinit var appsButton: View
    private lateinit var wifiIcon: ImageView
    private lateinit var weatherNow: LinearLayout
    private lateinit var weatherDays: LinearLayout
    private lateinit var wallpaperLayer: FrameLayout
    private lateinit var wallpaperBack: ImageView
    private lateinit var wallpaperFront: ImageView
    private lateinit var content: FrameLayout
    private lateinit var ambient: View
    private lateinit var ambientWeather: TextView
    private lateinit var greeting: TextView
    private lateinit var summary: TextView
    private val panels = ArrayList<GlassPanel>()
    private var wallpaperShown = 0
    private var wallpaperBitmap: Bitmap? = null
    private var weather: Weather? = null
    private var ambientOn = false
    private var drift: ValueAnimator? = null
    private var swallowKeyUp = 0
    private var previewHour = -1

    /** Up presses in a row that could not move the focus; see [dispatchKeyEvent]. */
    private var upPresses = 0
    private var shownKey = ""
    private var weatherLoadedAt = 0L

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // An updated app can have a new picture under the same name: draw the tiles again.
            shownKey = ""
            refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildLayout())
        prefs.getString(Weather.PREF, null)?.let { showWeather(it) }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(packageReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(packageReceiver, filter)
        }
    }

    override fun onDestroy() {
        unregisterReceiver(packageReceiver)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        refresh()
        everyMinute.run()
        restartAmbientTimer()
        playEntrance()
    }

    override fun onPause() {
        main.removeCallbacks(everyMinute)
        main.removeCallbacks(startAmbient)
        leaveAmbient(animated = false)
        super.onPause()
    }

    /** Things that follow the clock: greeting, wallpaper, Wi-Fi mark, and weather when it is old. */
    private val everyMinute = object : Runnable {
        override fun run() {
            showGreeting()
            showWifi()
            showWallpaperForNow()
            if (System.currentTimeMillis() - weatherLoadedAt > WEATHER_MAX_AGE_MS) loadWeather()
            main.removeCallbacks(this)
            main.postDelayed(this, 60_000)
        }
    }

    /**
     * The list of hidden apps has no button, so nobody finds it by accident:
     * with the focus on the top bar, press Up five times in a row.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP && event.keyCode == swallowKeyUp) {
            swallowKeyUp = 0
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        restartAmbientTimer()
        if (ambientOn) {
            // The first key only brings the panels back; it does not also move or open anything.
            leaveAmbient(animated = true)
            swallowKeyUp = event.keyCode
            return true
        }
        val before = currentFocus
        val handled = super.dispatchKeyEvent(event)
        val stuck = event.keyCode == KeyEvent.KEYCODE_DPAD_UP && currentFocus === before
        upPresses = if (stuck) upPresses + 1 else 0
        if (upPresses >= SECRET_UP_PRESSES) {
            upPresses = 0
            showHiddenApps()
        }
        return handled
    }

    /** Pressing Home while already here goes back to the first app. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasExtra("hour")) {
            previewHour = intent.getIntExtra("hour", -1)
            everyMinute.run()
        }
        if (intent.getBooleanExtra("ambient", false)) {
            enterAmbient()
            return
        }
        leaveAmbient(animated = true)
        appRow.getChildAt(0)?.requestFocus()
    }

    /** This is the home screen: Back has nowhere to go. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = Unit

    // ---- layout ----------------------------------------------------------

    /** Everything is placed by hand on a 960 x 540 dp screen, the size of a 1080p TV. */
    private fun buildLayout(): View {
        val root = FrameLayout(this)

        // Two pictures on top of each other, so a new wallpaper can fade in over the old one.
        fun picture() = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        wallpaperBack = picture()
        wallpaperFront = picture()
        wallpaperLayer = FrameLayout(this).apply {
            addView(wallpaperBack, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(wallpaperFront, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        root.addView(wallpaperLayer, FrameLayout.LayoutParams(MATCH, MATCH))
        wallpaperShown = wallpaperForNow()
        BitmapFactory.decodeResource(resources, wallpaperShown).let {
            wallpaperBitmap = it
            wallpaperFront.setImageBitmap(it)
            GlassPanel.use(GlassPanel.blur(it))
        }
        root.addView(View(this).apply { setBackgroundColor(Look.WALLPAPER_DIM) }, FrameLayout.LayoutParams(MATCH, MATCH))

        // Everything that fades away when the screen is left alone.
        content = FrameLayout(this)
        root.addView(content, FrameLayout.LayoutParams(MATCH, MATCH))

        fun place(view: View, left: Int, top: Int, width: Int, height: Int) {
            content.addView(view, FrameLayout.LayoutParams(dp(width), dp(height)).apply {
                leftMargin = dp(left)
                topMargin = dp(top)
            })
        }

        place(buildSidebar(), left = 28, top = 36, width = 52, height = 468)
        place(buildTopBar(), left = CONTENT_LEFT, top = 36, width = CONTENT_WIDTH, height = 44)

        place(panel(16).apply { addView(ClockView(context, Place.CITY)) }, CONTENT_LEFT, 94, 176, 136)
        weatherNow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        place(panel(16).apply { addView(weatherNow, FrameLayout.LayoutParams(MATCH, MATCH)) }, CONTENT_LEFT + 188, 94, 396, 136)
        weatherDays = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        place(panel(16).apply { addView(weatherDays, FrameLayout.LayoutParams(MATCH, MATCH)) }, CONTENT_LEFT + 596, 94, 236, 136)

        greeting = label(15f, bold = true)
        summary = label(13f, Look.TEXT_DIM)
        place(panel(17).apply {
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(18), 0, dp(18), 0)
                addView(greeting)
                addView(summary, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(12) })
            }, FrameLayout.LayoutParams(MATCH, MATCH))
        }, CONTENT_LEFT, 246, CONTENT_WIDTH, 34)

        appRow = LinearLayout(this).apply {
            clipChildren = false
            clipToPadding = false
            setPadding(dp(12), dp(18), dp(40), dp(18))
        }
        // The scroller keeps its own edge, so tiles never slide under the sidebar.
        appScroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(appRow)
        }
        content.addView(appScroller, FrameLayout.LayoutParams(MATCH, WRAP).apply {
            leftMargin = dp(CONTENT_LEFT - 12)
            topMargin = dp(286)
        })

        ambient = buildAmbient()
        root.addView(ambient, FrameLayout.LayoutParams(MATCH, MATCH))
        return root
    }

    private fun panel(radius: Int) = GlassPanel(this, dp(radius).toFloat()).also { panels += it }

    // ---- wallpaper, greeting, entrance -----------------------------------

    /**
     * The hour everything time-dependent goes by. For looking at another time of
     * day without waiting for it: `am start -n lk.simplelauncher/.HomeActivity --ei hour 9`
     * (and `--ei hour -1` to go back to the real time). `--ez ambient true` starts
     * ambient mode at once.
     */
    private fun hourNow() = if (previewHour in 0..23) previewHour else Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

    /** A forest for the day, red leaves towards evening, northern lights at night, stars after midnight. */
    private fun wallpaperForNow() = when (hourNow()) {
        in 6..15 -> R.drawable.wall_morning
        in 16..18 -> R.drawable.wall_evening
        in 19..23 -> R.drawable.wall_night
        else -> R.drawable.wall_late
    }

    /** Fades to the wallpaper of this hour, if it is not the one already showing. */
    private fun showWallpaperForNow() {
        val wanted = wallpaperForNow()
        if (wanted == wallpaperShown) return
        wallpaperShown = wanted
        thread(isDaemon = true) {
            val next = BitmapFactory.decodeResource(resources, wanted)
            val blurred = GlassPanel.blur(next)
            main.post {
                wallpaperBack.setImageBitmap(wallpaperBitmap)
                wallpaperBitmap = next
                wallpaperFront.alpha = 0f
                wallpaperFront.setImageBitmap(next)
                wallpaperFront.animate().alpha(1f).setDuration(WALLPAPER_FADE_MS).start()
                // The panels switch to the new blurred picture half way through the fade.
                main.postDelayed({
                    GlassPanel.use(blurred)
                    panels.forEach { it.invalidate() }
                }, WALLPAPER_FADE_MS / 2)
            }
        }
    }

    private fun showGreeting() {
        greeting.text = when (hourNow()) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Good night"
        }
        val now = weather
        summary.text = if (now == null) "" else "${now.condition}, ${now.temperature} in ${Place.CITY}"
        ambientWeather.text = if (now == null) "" else "${now.icon}  ${now.temperature}  ·  ${now.condition}"
    }

    /** Panels rise into place one after another when the home screen appears. */
    private fun playEntrance() {
        for (i in 0 until content.childCount) {
            val child = content.getChildAt(i)
            child.alpha = 0f
            child.translationY = dp(18).toFloat()
            child.animate().alpha(1f).translationY(0f).setStartDelay(i * 45L).setDuration(380)
                .setInterpolator(DecelerateInterpolator()).start()
        }
    }

    // ---- ambient mode ----------------------------------------------------

    /** What stays on screen in ambient mode: a large clock, the date, and the weather in one line. */
    private fun buildAmbient(): View {
        fun clock(pattern12: String, pattern24: String, size: Float, light: Boolean) = TextClock(this).apply {
            format12Hour = pattern12
            format24Hour = pattern24
            setTextColor(Look.TEXT)
            textSize = size
            if (light) typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
            setShadowLayer(dp(8).toFloat(), 0f, dp(2).toFloat(), 0x99000000.toInt())
        }
        ambientWeather = label(18f).apply { setShadowLayer(dp(6).toFloat(), 0f, dp(2).toFloat(), 0x99000000.toInt()) }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(clock("h:mm", "HH:mm", 92f, light = true))
            addView(clock("EEEE, d MMMM", "EEEE, d MMMM", 22f, light = false))
            addView(ambientWeather, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(10) })
        }
        return FrameLayout(this).apply {
            alpha = 0f
            // Darker towards the bottom, where the clock sits.
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xB3000000.toInt(), 0x00000000, 0x00000000)
            )
            // Full width: the clock's text grows after the first layout and must not be cut off.
            addView(column, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM or Gravity.START).apply {
                leftMargin = dp(56)
                bottomMargin = dp(48)
            })
        }
    }

    private val startAmbient = Runnable { enterAmbient() }

    private fun restartAmbientTimer() {
        main.removeCallbacks(startAmbient)
        main.postDelayed(startAmbient, AMBIENT_AFTER_MS)
    }

    private fun enterAmbient() {
        if (ambientOn) return
        ambientOn = true
        content.animate().alpha(0f).setDuration(900).start()
        ambient.animate().alpha(1f).setDuration(900).start()
        // The picture drifts very slowly, so the screen is never quite still.
        drift = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 45_000
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                val t = it.animatedValue as Float
                wallpaperLayer.scaleX = 1.02f + 0.08f * t
                wallpaperLayer.scaleY = 1.02f + 0.08f * t
                wallpaperLayer.translationX = dp(24) * (t - 0.5f)
            }
            start()
        }
    }

    private fun leaveAmbient(animated: Boolean) {
        if (!ambientOn) return
        ambientOn = false
        drift?.cancel()
        drift = null
        val time = if (animated) 350L else 0L
        wallpaperLayer.animate().scaleX(1f).scaleY(1f).translationX(0f).setDuration(time).start()
        content.animate().alpha(1f).setDuration(time).start()
        ambient.animate().alpha(0f).setDuration(time).start()
    }

    private fun label(size: Float, color: Int = Look.TEXT, bold: Boolean = false) = TextView(this).apply {
        textSize = size
        setTextColor(color)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun circle(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    /** A round button of the sidebar. */
    private fun roundButton(icon: Int, restColor: Int = 0x33FFFFFF, action: () -> Unit) = ImageView(this).apply {
        setImageResource(icon)
        val pad = dp(9)
        setPadding(pad, pad, pad, pad)
        isFocusable = true
        isClickable = true
        background = circle(restColor)
        setOnFocusChangeListener { v, focused ->
            v.background = circle(if (focused) Look.FOCUS else restColor)
            setColorFilter(if (focused) 0xFF202020.toInt() else Look.TEXT)
            v.animate().scaleX(if (focused) 1.12f else 1f).scaleY(if (focused) 1.12f else 1f).setDuration(120).start()
        }
        nextFocusRightId = ID_FIRST_TILE
        setOnClickListener { action() }
    }

    private fun buildSidebar(): View {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(8), 0, dp(8))
        }
        fun add(button: View) = column.addView(button, LinearLayout.LayoutParams(dp(38), dp(38)).apply {
            topMargin = dp(6)
            bottomMargin = dp(6)
        })
        appsButton = roundButton(R.drawable.ic_apps, restColor = Look.ACTIVE) { appRow.getChildAt(0)?.requestFocus() }
        appsButton.id = ID_APPS_BUTTON
        add(appsButton)
        add(roundButton(R.drawable.ic_tv) { openPackage(Look.TV_APP) })
        add(roundButton(R.drawable.ic_wifi) { openSettings(Settings.ACTION_WIFI_SETTINGS) })
        column.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        add(roundButton(R.drawable.ic_tune) { openSettings(Settings.ACTION_SETTINGS) })
        return panel(26).apply { addView(column, FrameLayout.LayoutParams(MATCH, MATCH)) }
    }

    /** A small button with an icon and a word, as in the top bar. */
    private fun chip(icon: Int, text: String, action: () -> Unit): View {
        fun shape(focused: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setColor(if (focused) Look.FOCUS else 0x33FFFFFF)
        }
        val picture = ImageView(this).apply { setImageResource(icon) }
        val word = label(13f).apply { this.text = text }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(10), 0)
            isFocusable = true
            isClickable = true
            background = shape(false)
            addView(picture, LinearLayout.LayoutParams(dp(16), dp(16)).apply { rightMargin = dp(6) })
            addView(word)
            setOnFocusChangeListener { v, focused ->
                v.background = shape(focused)
                val ink = if (focused) 0xFF202020.toInt() else Look.TEXT
                word.setTextColor(ink)
                picture.setColorFilter(ink)
            }
            setOnClickListener { action() }
        }
    }

    private fun buildTopBar(): View {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(14), 0)
        }
        fun chipParams() = LinearLayout.LayoutParams(WRAP, dp(28)).apply { rightMargin = dp(8) }
        row.addView(chip(R.drawable.ic_settings, "Settings") { openSettings(Settings.ACTION_SETTINGS) }.apply {
            id = ID_SETTINGS_CHIP
        }, chipParams())
        row.addView(chip(R.drawable.ic_wifi, "Network") { openSettings(Settings.ACTION_WIFI_SETTINGS) }, chipParams())
        row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        wifiIcon = ImageView(this).apply { setImageResource(R.drawable.ic_wifi) }
        row.addView(wifiIcon, LinearLayout.LayoutParams(dp(18), dp(18)).apply { rightMargin = dp(14) })
        row.addView(TextClock(this).apply {
            format12Hour = "h:mm a"
            format24Hour = "HH:mm"
            setTextColor(Look.TEXT)
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
        })
        val date = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            setPadding(dp(10), 0, 0, 0)
        }
        fun dateLine(pattern: String, size: Float, color: Int) = TextClock(this).apply {
            format12Hour = pattern
            format24Hour = pattern
            setTextColor(color)
            textSize = size
            gravity = Gravity.END
        }
        date.addView(dateLine("EEEE", 12f, Look.TEXT))
        date.addView(dateLine("d MMMM yyyy", 10f, Look.TEXT_DIM))
        row.addView(date)
        return panel(14).apply { addView(row, FrameLayout.LayoutParams(MATCH, MATCH)) }
    }

    private fun showWifi() {
        val online = getSystemService(ConnectivityManager::class.java).activeNetwork != null
        wifiIcon.alpha = if (online) 1f else 0.3f
    }

    // ---- weather ---------------------------------------------------------

    private fun loadWeather() {
        weatherLoadedAt = System.currentTimeMillis()
        thread(isDaemon = true) {
            try {
                val json = Weather.fetch()
                Weather.parse(json) // Keep only answers that can be read.
                prefs.edit().putString(Weather.PREF, json).apply()
                main.post { showWeather(json) }
            } catch (e: Exception) {
                Log.w(TAG, "weather not loaded: $e")
                weatherLoadedAt = 0
            }
        }
    }

    private fun showWeather(json: String) {
        val weather = try {
            Weather.parse(json)
        } catch (e: Exception) {
            return
        }
        this.weather = weather
        showGreeting()
        fun column(vararg views: View, gravity: Int = Gravity.START) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            this.gravity = gravity
            views.forEach { addView(it) }
        }
        fun text(value: String, size: Float, bold: Boolean = false, dim: Boolean = false) =
            label(size, if (dim) Look.TEXT_DIM else Look.TEXT, bold).apply { text = value }

        // Left: temperature, feels like, sunrise and sunset.
        val left = column(
            text(weather.temperature, 30f, bold = true),
            text("Feels like ${weather.feelsLike}", 11f),
            text("↑ Sunrise ${weather.sunrise}", 11f, dim = true).apply { setPadding(0, dp(12), 0, 0) },
            text("↓ Sunset ${weather.sunset}", 11f, dim = true),
        )
        // Middle: the big picture and what it means.
        val middle = column(
            text(weather.icon, 40f),
            text(weather.condition, 14f, bold = true),
            gravity = Gravity.CENTER_HORIZONTAL,
        )
        // Right: four small readings, two by two.
        fun reading(value: String, name: String) = column(
            text(value, 12f, bold = true), text(name, 10f, dim = true), gravity = Gravity.CENTER_HORIZONTAL
        )
        fun pair(a: View, b: View) = LinearLayout(this).apply {
            addView(a, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(b, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        val right = column(
            pair(reading(weather.humidity, "Humidity"), reading(weather.wind, "Wind")),
            pair(reading(weather.pressure, "Pressure"), reading(weather.uv, "UV")).apply { setPadding(0, dp(14), 0, 0) },
        )

        weatherNow.removeAllViews()
        weatherNow.setPadding(dp(18), 0, dp(10), 0)
        weatherNow.addView(left, LinearLayout.LayoutParams(dp(118), WRAP))
        weatherNow.addView(middle, LinearLayout.LayoutParams(dp(96), WRAP))
        weatherNow.addView(right, LinearLayout.LayoutParams(0, WRAP, 1f))

        weatherDays.removeAllViews()
        for (day in weather.days.take(5)) {
            weatherDays.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(text(day.icon, 14f), LinearLayout.LayoutParams(dp(30), WRAP))
                addView(text(day.temperature, 12f, bold = true), LinearLayout.LayoutParams(dp(48), WRAP))
                addView(text(day.date, 12f).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, WRAP, 1f))
            }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        }
    }

    // ---- apps ------------------------------------------------------------

    private fun hidden(): Set<String> = prefs.getStringSet("hidden", emptySet())!!

    private fun setHidden(key: String, hide: Boolean) {
        val next = hidden().toMutableSet()
        if (hide) next.add(key) else next.remove(key)
        prefs.edit().putStringSet("hidden", next).apply()
        refresh()
    }

    /** Every TV icon, plus the phone icon of apps that have no TV icon. */
    private fun loadApps(): List<App> {
        val pm = packageManager
        fun query(category: String): List<ResolveInfo> =
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0)

        val tvIcons = query(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val tvPackages = tvIcons.map { it.activityInfo.packageName }.toSet()
        val phoneIcons = query(Intent.CATEGORY_LAUNCHER)
            .filter { it.activityInfo.packageName !in tvPackages }
            .distinctBy { it.activityInfo.packageName }
        val found = (tvIcons + phoneIcons).filter { it.activityInfo.packageName != packageName }

        return found.map { info ->
            val activity = info.activityInfo
            App(
                component = ComponentName(activity.packageName, activity.name),
                label = info.loadLabel(pm).toString(),
                banner = activity.loadBanner(pm) ?: activity.applicationInfo.loadBanner(pm),
                icon = info.loadIcon(pm),
                isSystem = activity.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
            )
        }.sortedWith(compareBy<App> { rank(it) }.thenBy { it.label.lowercase() })
    }

    /** The favourite TV app first, Settings last, everything else by name in between. */
    private fun rank(app: App) = when (app.pkg) {
        Look.TV_APP -> 0
        "com.android.tv.settings" -> 2
        else -> 1
    }

    private fun refresh() {
        val all = loadApps()
        val hidden = hidden()
        val visible = all.filter { it.key !in hidden }

        // Rebuild only when the list changed, so focus stays put on resume.
        val key = visible.joinToString("|") { it.component.flattenToShortString() + it.label }
        if (key == shownKey) return
        shownKey = key

        val focusedKey = (currentFocus?.tag as? App)?.key
        appRow.removeAllViews()
        var toFocus: View? = null
        for (app in visible) {
            val tile = buildTile(app)
            appRow.addView(tile)
            if (toFocus == null || app.key == focusedKey) toFocus = tile
        }
        // Left from the first tile goes to the sidebar, and Right from the sidebar comes back to it.
        appRow.getChildAt(0)?.apply {
            id = ID_FIRST_TILE
            nextFocusLeftId = ID_APPS_BUTTON
        }
        toFocus?.requestFocus()
    }

    private fun buildTile(app: App): View {
        val width = dp(TILE_WIDTH)
        val height = width * 9 / 16

        val picture = ImageView(this).apply {
            if (app.banner != null) {
                setImageDrawable(app.banner)
                scaleType = ImageView.ScaleType.CENTER_CROP
            } else {
                setImageDrawable(app.icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                val pad = height / 5
                setPadding(pad, pad, pad, pad)
            }
        }
        val card = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(0xFF1B2433.toInt())
            }
            clipToOutline = true
            addView(picture, FrameLayout.LayoutParams(width, height))
        }
        val frame = FrameLayout(this).apply {
            setPadding(dp(3), dp(3), dp(3), dp(3))
            addView(card)
        }
        val name = label(12f, Look.TEXT_DIM).apply {
            text = app.label
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
            alpha = 0f
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            tag = app
            isFocusable = true
            isClickable = true
            // Up always goes to the top bar, wherever the tile is in the row.
            nextFocusUpId = ID_SETTINGS_CHIP
            addView(frame)
            addView(name, LinearLayout.LayoutParams(width + dp(6), WRAP))
            layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = dp(8) }

            setOnFocusChangeListener { v, focused ->
                // The tile in focus gets a bright edge with a glow of the same colour, and its name.
                frame.background = if (focused) GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(3), Look.FOCUS)
                } else null
                if (Build.VERSION.SDK_INT >= 28) {
                    v.outlineSpotShadowColor = Look.FOCUS
                    v.outlineAmbientShadowColor = Look.FOCUS
                }
                v.elevation = if (focused) dp(14).toFloat() else 0f
                name.animate().alpha(if (focused) 1f else 0f).setDuration(120).start()
                name.setTextColor(Look.TEXT)
                v.animate().scaleX(if (focused) 1.08f else 1f).scaleY(if (focused) 1.08f else 1f)
                    .setDuration(120).start()
                if (focused) {
                    appScroller.smoothScrollTo(v.left - (appScroller.width - v.width) / 2, 0)
                }
            }
            setOnClickListener { open(app) }
            setOnLongClickListener { showMenu(app); true }
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_MENU && event.action == KeyEvent.ACTION_UP) {
                    showMenu(app)
                    true
                } else false
            }
        }
    }

    // ---- actions ---------------------------------------------------------

    private fun open(app: App) {
        val intent = Intent(Intent.ACTION_MAIN)
            .setComponent(app.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Can't open ${app.label}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openPackage(pkg: String) {
        val intent = packageManager.getLeanbackLaunchIntentForPackage(pkg)
        if (intent == null) {
            Toast.makeText(this, "The TV app is not installed", Toast.LENGTH_SHORT).show()
        } else {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun openSettings(action: String) {
        try {
            startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun showMenu(app: App) {
        val actions = mutableListOf<Pair<String, () -> Unit>>(
            "Open" to { open(app) },
            "Hide from this screen" to { setHidden(app.key, true) },
            "App info" to { appInfo(app.pkg) },
        )
        if (!app.isSystem) actions += "Uninstall" to { uninstall(app.pkg) }

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(app.label)
            .setItems(actions.map { it.first }.toTypedArray()) { _, which -> actions[which].second() }
            .show()
    }

    private fun showHiddenApps() {
        val hidden = hidden()
        val apps = loadApps().filter { it.key in hidden }
        if (apps.isEmpty()) {
            Toast.makeText(this, "No hidden apps", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Hidden apps — choose one to show again")
            .setItems(apps.map { it.label }.toTypedArray()) { _, which ->
                setHidden(apps[which].key, false)
            }
            .show()
    }

    private fun appInfo(pkg: String) {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private fun uninstall(pkg: String) {
        startActivity(
            Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private companion object {
        const val TAG = "SimpleLauncher"
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        const val CONTENT_LEFT = 100
        const val CONTENT_WIDTH = 832
        const val TILE_WIDTH = 176
        val ID_SETTINGS_CHIP = View.generateViewId()
        val ID_APPS_BUTTON = View.generateViewId()
        val ID_FIRST_TILE = View.generateViewId()
        const val SECRET_UP_PRESSES = 5
        const val WEATHER_MAX_AGE_MS = 30 * 60 * 1000L
        const val AMBIENT_AFTER_MS = 3 * 60 * 1000L
        const val WALLPAPER_FADE_MS = 1600L
    }
}
