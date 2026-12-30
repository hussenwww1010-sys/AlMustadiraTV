package com.almustadira.tv

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.text.Editable
import android.text.TextWatcher
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private data class Channel(
        val name: String,
        val url: String,
        val type: String,
        val category: String,
        val quality: String,
        val agent: String,
        val referer: String
    )

    private val feed =
        "https://hussenwww1010-sys.github.io/AlMustadiraTV/data.json"

    private val pool = Executors.newSingleThreadExecutor()

    private val prefs by lazy {
        getSharedPreferences("almustadira_v2", MODE_PRIVATE)
    }

    private val background = Color.rgb(9, 13, 26)
    private val panel = Color.rgb(21, 29, 49)
    private val accent = Color.rgb(33, 191, 238)
    private val muted = Color.rgb(166, 182, 205)

    private var channels = emptyList<Channel>()
    private var category = "الكل"
    private var query = ""
    private var favoritesOnly = false
    private var current: Channel? = null
    private var attempts = 0
    private var loading = false
    private var fullscreen = false
    private var aspect = 0

    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private lateinit var root: FrameLayout
    private lateinit var content: ScrollView
    private lateinit var playerHolder: FrameLayout
    private lateinit var playerBox: FrameLayout
    private lateinit var status: TextView
    private lateinit var title: TextView
    private lateinit var categories: LinearLayout
    private lateinit var channelList: LinearLayout
    private lateinit var count: TextView
    private lateinit var favoriteToggle: TextView

    private var lastFocus: View? = null

    private val aspectNames = arrayOf(
        "ملائم",
        "ملء",
        "تكبير"
    )

    private val aspectValues = intArrayOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT,
        AspectRatioFrameLayout.RESIZE_MODE_FILL,
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    )

    // أدوات التصميم

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density + 0.5f).toInt()
    }

    private fun bg(
        color: Int,
        radius: Int = 14,
        border: Int = 0
    ) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()

        if (border != 0) {
            setStroke(dp(2), border)
        }
    }

    private fun label(
        textValue: String,
        size: Float = 16f,
        bold: Boolean = false,
        color: Int = Color.WHITE
    ) = TextView(this).apply {

        text = textValue
        textSize = size
        setTextColor(color)

        if (bold) {
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }

        gravity = Gravity.CENTER_VERTICAL
    }

    private fun button(
        textValue: String,
        click: () -> Unit
    ) = label(textValue, 14f, true).apply {

        gravity = Gravity.CENTER

        setPadding(
            dp(15),
            dp(11),
            dp(15),
            dp(11)
        )

        background = bg(panel)

        isFocusable = true
        isClickable = true

        setOnClickListener {
            click()
        }

        setOnFocusChangeListener { v, focused ->

            v.background = bg(
                if (focused) Color.rgb(27, 83, 114)
                else panel,
                14,
                if (focused) accent else 0
            )

            v.animate()
                .scaleX(if (focused) 1.03f else 1f)
                .scaleY(if (focused) 1.03f else 1f)
                .setDuration(120)
                .start()
        }
    }

    private fun row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    private fun space(
        parent: LinearLayout,
        height: Int
    ) {
        parent.addView(
            View(this),
            LinearLayout.LayoutParams(
                1,
                dp(height)
            )
        )
    }

    private fun isWide(): Boolean {
        return resources.configuration.screenWidthDp >= 600 ||
            resources.configuration.orientation ==
            Configuration.ORIENTATION_LANDSCAPE
    }

    // تشغيل التطبيق

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = background
        window.navigationBarColor = background

        player = ExoPlayer.Builder(
            this,
            DefaultRenderersFactory(this)
                .setEnableDecoderFallback(true)
        ).build()

        player.addListener(object : Player.Listener {

            override fun onPlaybackStateChanged(state: Int) {

                if (!::status.isInitialized) return

                status.text = when (state) {

                    Player.STATE_BUFFERING ->
                        "جاري تحميل البث..."

                    Player.STATE_READY ->
                        "● البث يعمل"

                    Player.STATE_ENDED ->
                        "انتهى البث"

                    else ->
                        if (current == null)
                            "اختر قناة للمشاهدة"
                        else
                            "متوقف"
                }
            }

            override fun onPlayerError(error: PlaybackException) {

                if (
                    error.errorCode ==
                    PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
                ) {
                    player.seekToDefaultPosition()
                    player.prepare()
                    return
                }

                val ch = current

                if (ch != null && attempts < 2) {

                    attempts++

                    status.text =
                        "إعادة الاتصال ($attempts/2)"

                    status.postDelayed({

                        if (
                            !isFinishing &&
                            !isDestroyed &&
                            current?.url == ch.url
                        ) {
                            play(ch, true)
                        }

                    }, 1500L * attempts)

                } else {

                    status.text =
                        "تعذر تشغيل القناة: ${error.errorCodeName}"
                }
            }
        })

        buildUi()
        load()
    }

    // بناء الواجهة

    private fun buildUi() {

        root = FrameLayout(this).apply {
            setBackgroundColor(background)
        }

        content = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
        }

        val page = column().apply {
            setPadding(
                dp(16),
                dp(18),
                dp(16),
                dp(24)
            )
        }

        content.addView(page)

        root.addView(
            content,
            FrameLayout.LayoutParams(-1, -1)
        )

        // الشريط العلوي

        val header = row()

        header.addView(
            label(
                "◉  المستديرة TV",
                if (isWide()) 27f else 23f,
                true
            ),
            LinearLayout.LayoutParams(
                0,
                -2,
                1f
            )
        )

        header.addView(
            button("تحديث ↻") {
                load()
            }
        )

        page.addView(header)

        space(page, 16)

        // معلومات القناة والمشغل

        val wide = isWide()

        val feature =
            if (wide) row()
            else column()

        val info = column().apply {

            background = bg(panel, 20)

            setPadding(
                dp(18),
                dp(18),
                dp(18),
                dp(18)
            )
        }

        info.addView(
            label(
                "● بث مباشر",
                13f,
                true,
                accent
            )
        )

        space(info, 12)

        title = label(
            "مرحباً بك في المستديرة",
            23f,
            true
        )

        info.addView(title)

        space(info, 8)

        status = label(
            "جاري تجهيز القنوات...",
            14f,
            false,
            muted
        )

        info.addView(status)

        space(info, 16)

        val controls = row()

        controls.addView(
            button("⛶ تكبير") {
                setFullscreen(true)
            }
        )

        controls.addView(
            button("شكل الصورة") {
                cycleAspect()
            },
            LinearLayout.LayoutParams(
                -2,
                -2
            ).apply {
                marginStart = dp(8)
            }
        )

        info.addView(controls)

        // مشغل الفيديو

        playerView = PlayerView(this).apply {

            useController = true

            setShowBuffering(
                PlayerView.SHOW_BUFFERING_WHEN_PLAYING
            )

            resizeMode = aspectValues[aspect]

            setBackgroundColor(Color.BLACK)

            player = this@MainActivity.player

            keepScreenOn = true
        }

        playerBox = FrameLayout(this).apply {

            background = bg(
                Color.BLACK,
                18,
                accent
            )

            clipToOutline = true

            addView(
                playerView,
                FrameLayout.LayoutParams(
                    -1,
                    -1
                )
            )
        }

        playerHolder = FrameLayout(this)

        playerHolder.addView(
            playerBox,
            FrameLayout.LayoutParams(
                -1,
                -1
            )
        )

        // توزيع الشاشة حسب الجهاز

        if (wide) {

            feature.addView(
                info,
                LinearLayout.LayoutParams(
                    0,
                    dp(270),
                    1f
                )
            )

            feature.addView(
                playerHolder,
                LinearLayout.LayoutParams(
                    0,
                    dp(270),
                    1.65f
                ).apply {
                    marginStart = dp(14)
                }
            )

        } else {

            feature.addView(
                playerHolder,
                LinearLayout.LayoutParams(
                    -1,
                    dp(210)
                )
            )

            feature.addView(
                info,
                LinearLayout.LayoutParams(
                    -1,
                    -2
                ).apply {
                    topMargin = dp(12)
                }
            )
        }

        page.addView(feature)

        space(page, 20)

        // عنوان القنوات والمفضلة

        val tools = row()

        favoriteToggle = button("☆ المفضلة") {

            favoritesOnly = !favoritesOnly

            updateFavoriteButton()
            renderChannels()
        }

        tools.addView(favoriteToggle)

        tools.addView(
            label(
                "القنوات",
                20f,
                true
            ),
            LinearLayout.LayoutParams(
                0,
                -2,
                1f
            ).apply {
                marginStart = dp(14)
            }
        )

        page.addView(tools)

        space(page, 10)

        // البحث

        val search = EditText(this).apply {

            hint = "ابحث عن قناة..."

            textSize = 16f

            setSingleLine(true)

            setTextColor(Color.WHITE)
            setHintTextColor(muted)

            background = bg(panel)

            setPadding(
                dp(16),
                dp(10),
                dp(16),
                dp(10)
            )

            inputType =
                android.text.InputType.TYPE_CLASS_TEXT

            addTextChangedListener(
                object : TextWatcher {

                    override fun beforeTextChanged(
                        s: CharSequence?,
                        start: Int,
                        count: Int,
                        after: Int
                    ) {}

                    override fun onTextChanged(
                        s: CharSequence?,
                        start: Int,
                        before: Int,
                        count: Int
                    ) {

                        query = s?.toString().orEmpty()

                        renderChannels()
                    }

                    override fun afterTextChanged(
                        s: Editable?
                    ) {}
                }
            )
        }

        page.addView(
            search,
            LinearLayout.LayoutParams(
                -1,
                dp(50)
            )
        )

        space(page, 10)

        // التصنيفات

        categories = row()

        page.addView(
            HorizontalScrollView(this).apply {

                isHorizontalScrollBarEnabled = false

                addView(categories)
            }
        )

        space(page, 12)

        count = label(
            "",
            13f,
            false,
            muted
        )

        page.addView(count)

        space(page, 8)

        // قائمة القنوات

        channelList = column()

        page.addView(channelList)

        setContentView(root)

        updateFavoriteButton()
        renderCategories()
        renderChannels()
    }

    // المفضلة

    private fun updateFavoriteButton() {

        favoriteToggle.text =
            if (favoritesOnly)
                "★ كل القنوات"
            else
                "☆ المفضلة"
    }

    private fun favoriteUrls(): Set<String> {
        return prefs.getStringSet(
            "favorite_urls",
            emptySet()
        ).orEmpty()
    }

    private fun toggleFavorite(ch: Channel) {

        val set = favoriteUrls().toMutableSet()

        if (!set.add(ch.url)) {
            set.remove(ch.url)
        }

        prefs.edit()
            .putStringSet("favorite_urls", set)
            .apply()

        renderChannels()
    }

    // عرض التصنيفات

    private fun renderCategories() {

        categories.removeAllViews()

        val names =
            listOf("الكل") +
            channels.map { it.category }
                .filter { it.isNotBlank() }
                .distinct()

        names.forEach { name ->

            val item = button(name) {

                category = name

                renderCategories()
                renderChannels()
            }

            if (category == name) {

                item.background = bg(
                    Color.rgb(24, 85, 119),
                    14,
                    accent
                )
            }

            categories.addView(
                item,
                LinearLayout.LayoutParams(
                    -2,
                    -2
                ).apply {
                    marginEnd = dp(8)
                }
            )
        }
    }

    // عرض القنوات

    private fun renderChannels() {

        if (!::channelList.isInitialized) return

        channelList.removeAllViews()

        val list = channels.filter { ch ->

            (category == "الكل" ||
                ch.category == category) &&

            (!favoritesOnly ||
                ch.url in favoriteUrls()) &&

            (query.isBlank() ||
                ch.name.contains(
                    query,
                    ignoreCase = true
                ))
        }

        count.text = "${list.size} قناة"

        if (list.isEmpty()) {

            channelList.addView(
                label(
                    "لا توجد قنوات مطابقة",
                    15f,
                    false,
                    muted
                )
            )

            return
        }

        list.forEach { ch ->

            val card = row().apply {

                background = bg(
                    panel,
                    14,
                    if (current?.url == ch.url)
                        accent
                    else
                        0
                )

                setPadding(
                    dp(12),
                    dp(9),
                    dp(12),
                    dp(9)
                )

                isFocusable = true
                isClickable = true

                contentDescription =
                    "تشغيل ${ch.name}"

                setOnClickListener {
                    play(ch)
                }

                setOnFocusChangeListener { v, focus ->

                    v.background = bg(
                        if (focus)
                            Color.rgb(26, 69, 99)
                        else
                            panel,
                        14,
                        if (
                            focus ||
                            current?.url == ch.url
                        ) accent else 0
                    )
                }
            }

            val playIcon = label(
                "▶",
                22f,
                true,
                accent
            ).apply {
                gravity = Gravity.CENTER
            }

            card.addView(
                playIcon,
                LinearLayout.LayoutParams(
                    dp(40),
                    dp(42)
                )
            )

            val detail = column()

            detail.addView(
                label(
                    ch.name,
                    16f,
                    true
                ).apply {

                    maxLines = 1

                    ellipsize =
                        android.text.TextUtils.TruncateAt.END
                }
            )

            detail.addView(
                label(
                    listOf(
                        ch.category,
                        ch.quality
                    )
                        .filter { it.isNotBlank() }
                        .joinToString(" • "),
                    12f,
                    false,
                    muted
                )
            )

            card.addView(
                detail,
                LinearLayout.LayoutParams(
                    0,
                    -2,
                    1f
                )
            )

            val star = button(
                if (ch.url in favoriteUrls())
                    "★"
                else
                    "☆"
            ) {
                toggleFavorite(ch)
            }

            star.contentDescription =
                "تبديل مفضلة ${ch.name}"

            card.addView(star)

            channelList.addView(
                card,
                LinearLayout.LayoutParams(
                    -1,
                    dp(74)
                ).apply {
                    bottomMargin = dp(8)
                }
            )
        }
    }

    // تحميل القنوات من JSON

    private fun load() {

        if (loading || isFinishing) return

        loading = true

        status.text =
            "جاري تحميل قائمة القنوات..."

        pool.execute {

            var conn: HttpURLConnection? = null

            try {

                conn =
                    URL(feed).openConnection()
                        as HttpURLConnection

                conn.connectTimeout = 15000
                conn.readTimeout = 15000

                conn.setRequestProperty(
                    "Accept",
                    "application/json"
                )

                conn.setRequestProperty(
                    "Cache-Control",
                    "no-cache"
                )

                if (conn.responseCode !in 200..299) {
                    error("HTTP ${conn.responseCode}")
                }

                val body =
                    conn.inputStream
                        .bufferedReader(Charsets.UTF_8)
                        .use { it.readText() }

                val array =
                    JSONObject(body)
                        .getJSONArray("channels")

                val result = ArrayList<Channel>()

                for (i in 0 until array.length()) {

                    val item =
                        array.optJSONObject(i)
                            ?: continue

                    if (
                        !item.optBoolean(
                            "enabled",
                            true
                        )
                    ) continue

                    val url =
                        item.optString("url").trim()

                    if (
                        !url.startsWith(
                            "https://",
                            true
                        ) &&
                        !url.startsWith(
                            "http://",
                            true
                        )
                    ) continue

                    result.add(
                        Channel(
                            name = item.optString(
                                "name",
                                "قناة ${i + 1}"
                            ),
                            url = url,
                            type = item.optString(
                                "type",
                                "auto"
                            ).lowercase(),
                            category = item.optString(
                                "category",
                                "رياضية"
                            ),
                            quality = item.optString(
                                "quality"
                            ),
                            agent = item.optString(
                                "userAgent"
                            ),
                            referer = item.optString(
                                "referer"
                            )
                        )
                    )
                }

                runOnUiThread {

                    if (
                        isFinishing ||
                        isDestroyed
                    ) return@runOnUiThread

                    loading = false

                    channels = result

                    if (
                        category != "الكل" &&
                        channels.none {
                            it.category == category
                        }
                    ) {
                        category = "الكل"
                    }

                    renderCategories()
                    renderChannels()

                    status.text =
                        "تم تحميل ${result.size} قناة"

                    val saved =
                        prefs.getString(
                            "last_url",
                            null
                        )

                    if (current == null) {

                        result.firstOrNull {
                            it.url == saved
                        }?.let {

                            current = it

                            title.text =
                                "آخر مشاهدة: ${it.name}"

                            renderChannels()
                        }
                    }
                }

            } catch (e: Exception) {

                runOnUiThread {

                    if (
                        !isFinishing &&
                        !isDestroyed
                    ) {

                        loading = false

                        status.text =
                            "فشل تحميل القنوات. تحقق من الاتصال ثم اضغط تحديث."

                        Toast.makeText(
                            this,
                            "خطأ الشبكة: ${e.message}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }

            } finally {

                conn?.disconnect()
            }
        }
    }

    // تشغيل القناة

    private fun play(
        ch: Channel,
        retry: Boolean = false
    ) {

        if (!retry) {
            attempts = 0
        }

        current = ch

        try {

            val path =
                ch.url.substringBefore('?')

            val mime = when (ch.type) {

                "hls", "m3u8" ->
                    MimeTypes.APPLICATION_M3U8

                "dash", "mpd" ->
                    MimeTypes.APPLICATION_MPD

                "ss", "smoothstreaming", "ism" ->
                    MimeTypes.APPLICATION_SS

                "rtsp" ->
                    null

                else -> when {

                    path.endsWith(
                        ".m3u8",
                        true
                    ) ->
                        MimeTypes.APPLICATION_M3U8

                    path.endsWith(
                        ".mpd",
                        true
                    ) ->
                        MimeTypes.APPLICATION_MPD

                    else -> null
                }
            }

            val headers =
                mutableMapOf<String, String>()

            if (ch.referer.isNotBlank()) {

                headers["Referer"] =
                    ch.referer
            }

            val http =
                DefaultHttpDataSource.Factory()
                    .setUserAgent(
                        ch.agent.ifBlank {
                            Util.getUserAgent(
                                this,
                                "AlMustadiraTV"
                            )
                        }
                    )
                    .setDefaultRequestProperties(
                        headers
                    )
                    .setConnectTimeoutMs(15000)
                    .setReadTimeoutMs(20000)
                    .setAllowCrossProtocolRedirects(
                        true
                    )

            val factory =
                DefaultMediaSourceFactory(
                    DefaultDataSource.Factory(
                        this,
                        http
                    )
                )

            val item =
                MediaItem.Builder()
                    .setUri(ch.url)
                    .apply {

                        if (mime != null) {
                            setMimeType(mime)
                        }

                    }.build()

            player.stop()

            player.setMediaSource(
                factory.createMediaSource(item)
            )

            player.prepare()

            player.playWhenReady = true

            title.text = ch.name

            status.text =
                "جاري تشغيل ${ch.name}..."

            prefs.edit()
                .putString(
                    "last_url",
                    ch.url
                )
                .apply()

            renderChannels()

        } catch (e: Exception) {

            status.text =
                "تعذر تشغيل القناة: ${e.message ?: "رابط غير صالح"}"
        }
    }

    // تغيير حجم الصورة

    private fun cycleAspect() {

        aspect =
            (aspect + 1) % aspectValues.size

        playerView.resizeMode =
            aspectValues[aspect]

        Toast.makeText(
            this,
            "الصورة: ${aspectNames[aspect]}",
            Toast.LENGTH_SHORT
        ).show()
    }

    // ملء الشاشة

    private fun setFullscreen(enable: Boolean) {

        if (fullscreen == enable) return

        fullscreen = enable

        if (enable) {

            lastFocus = currentFocus

            playerHolder.removeView(playerBox)

            root.addView(
                playerBox,
                FrameLayout.LayoutParams(
                    -1,
                    -1
                )
            )

            content.visibility = View.GONE

            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY

            playerView.showController()
            playerView.requestFocus()

        } else {

            root.removeView(playerBox)

            playerHolder.addView(
                playerBox,
                FrameLayout.LayoutParams(
                    -1,
                    -1
                )
            )

            content.visibility = View.VISIBLE

            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_VISIBLE

            lastFocus?.requestFocus()
        }
    }

    // زر الرجوع

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent
    ): Boolean {

        if (
            keyCode == KeyEvent.KEYCODE_BACK &&
            fullscreen
        ) {

            setFullscreen(false)

            return true
        }

        return super.onKeyDown(
            keyCode,
            event
        )
    }

    // إيقاف البث عند مغادرة التطبيق

    override fun onStop() {

        if (::player.isInitialized) {
            player.pause()
        }

        super.onStop()
    }

    // تحرير الموارد

    override fun onDestroy() {

        if (::player.isInitialized) {
            player.release()
        }

        pool.shutdownNow()

        super.onDestroy()
    }
}
