package com.almustadira.tv

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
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

    // ألوان التطبيق

    private val backgroundColor = Color.rgb(9, 13, 26)
    private val panelColor = Color.rgb(21, 29, 49)
    private val accentColor = Color.rgb(33, 191, 238)
    private val mutedColor = Color.rgb(166, 182, 205)

    // بيانات القنوات

    private var channels = emptyList<Channel>()
    private var category = "الكل"
    private var query = ""
    private var favoritesOnly = false

    private var current: Channel? = null
    private var attempts = 0
    private var loading = false
    private var fullscreen = false
    private var aspect = 0

    // عناصر الواجهة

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

    // =====================================
    // أدوات التصميم
    // =====================================

    private fun dp(value: Int): Int {
        return (
            value * resources.displayMetrics.density + 0.5f
        ).toInt()
    }

    private fun bg(
        color: Int,
        radius: Int = 14,
        border: Int = 0
    ): GradientDrawable {

        return GradientDrawable().apply {

            setColor(color)

            cornerRadius =
                dp(radius).toFloat()

            if (border != 0) {
                setStroke(
                    dp(2),
                    border
                )
            }
        }
    }

    private fun label(
        textValue: String,
        size: Float = 16f,
        bold: Boolean = false,
        color: Int = Color.WHITE
    ): TextView {

        return TextView(this).apply {

            text = textValue
            textSize = size

            setTextColor(color)

            if (bold) {
                setTypeface(
                    Typeface.DEFAULT,
                    Typeface.BOLD
                )
            }

            gravity = Gravity.CENTER_VERTICAL
        }
    }

    private fun button(
        textValue: String,
        click: () -> Unit
    ): TextView {

        return label(
            textValue,
            14f,
            true
        ).apply {

            gravity = Gravity.CENTER

            setPadding(
                dp(15),
                dp(11),
                dp(15),
                dp(11)
            )

            background = bg(panelColor)

            isFocusable = true
            isClickable = true

            setOnClickListener {
                click()
            }

            setOnFocusChangeListener { view, focused ->

                view.background = bg(
                    if (focused) {
                        Color.rgb(27, 83, 114)
                    } else {
                        panelColor
                    },
                    14,
                    if (focused) accentColor else 0
                )

                view.animate()
                    .scaleX(
                        if (focused) 1.03f else 1f
                    )
                    .scaleY(
                        if (focused) 1.03f else 1f
                    )
                    .setDuration(120)
                    .start()
            }
        }
    }

    private fun row(): LinearLayout {

        return LinearLayout(this).apply {

            orientation = LinearLayout.HORIZONTAL

            gravity = Gravity.CENTER_VERTICAL

            layoutDirection =
                View.LAYOUT_DIRECTION_RTL
        }
    }

    private fun column(): LinearLayout {

        return LinearLayout(this).apply {

            orientation = LinearLayout.VERTICAL

            layoutDirection =
                View.LAYOUT_DIRECTION_RTL
        }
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

    // =====================================
    // تشغيل التطبيق
    // =====================================

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(savedInstanceState)

        window.statusBarColor = backgroundColor
        window.navigationBarColor = backgroundColor

        val renderersFactory =
            DefaultRenderersFactory(this)
                .setEnableDecoderFallback(true)

        player = ExoPlayer.Builder(
            this,
            renderersFactory
        ).build()

        player.addListener(
            object : Player.Listener {

                override fun onPlaybackStateChanged(
                    playbackState: Int
                ) {

                    if (!::status.isInitialized) {
                        return
                    }

                    status.text = when (playbackState) {

                        Player.STATE_BUFFERING ->
                            "جاري تحميل البث..."

                        Player.STATE_READY ->
                            "● البث يعمل"

                        Player.STATE_ENDED ->
                            "انتهى البث"

                        else -> {
                            if (current == null) {
                                "اختر قناة للمشاهدة"
                            } else {
                                "متوقف"
                            }
                        }
                    }
                }

                override fun onPlayerError(
                    error: PlaybackException
                ) {

                    if (
                        error.errorCode ==
                        PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
                    ) {

                        player.seekToDefaultPosition()
                        player.prepare()

                        return
                    }

                    val channel = current

                    if (
                        channel != null &&
                        attempts < 2
                    ) {

                        attempts++

                        status.text =
                            "إعادة الاتصال ($attempts/2)"

                        status.postDelayed({

                            if (
                                !isFinishing &&
                                !isDestroyed &&
                                current?.url == channel.url
                            ) {

                                play(
                                    channel,
                                    true
                                )
                            }

                        }, 1500L * attempts)

                    } else {

                        status.text =
                            "تعذر تشغيل القناة: ${error.errorCodeName}"
                    }
                }
            }
        )

        buildUi()
        load()
    }

    // =====================================
    // بناء الواجهة الرئيسية
    // =====================================

    private fun buildUi() {

        // تم إصلاح تعارض background هنا

        root = FrameLayout(this).apply {

            setBackgroundColor(
                this@MainActivity.backgroundColor
            )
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
            FrameLayout.LayoutParams(
                -1,
                -1
            )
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

        // معلومات القناة

        val wide = isWide()

        val feature = if (wide) {
            row()
        } else {
            column()
        }

        val info = column().apply {

            background = bg(
                panelColor,
                20
            )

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
                accentColor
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
            mutedColor
        )

        info.addView(status)

        space(info, 16)

        // أزرار المشغل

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

        // =====================================
        // مشغل الفيديو
        // =====================================

        playerView = PlayerView(this).apply {

            useController = true

            setShowBuffering(
                PlayerView.SHOW_BUFFERING_WHEN_PLAYING
            )

            resizeMode =
                aspectValues[aspect]

            setBackgroundColor(Color.BLACK)

            // مرجع صريح للمشغل

            player = this@MainActivity.player

            keepScreenOn = true
        }

        playerBox = FrameLayout(this).apply {

            background = bg(
                Color.BLACK,
                18,
                accentColor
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

        // =====================================
        // توزيع الواجهة حسب حجم الشاشة
        // =====================================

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

        // =====================================
        // عنوان القنوات والمفضلة
        // =====================================

        val tools = row()

        favoriteToggle = button(
            "☆ المفضلة"
        ) {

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

        // =====================================
        // البحث
        // =====================================

        val search = EditText(this).apply {

            hint = "ابحث عن قناة..."

            textSize = 16f

            setSingleLine(true)

            setTextColor(Color.WHITE)
            setHintTextColor(mutedColor)

            background = bg(panelColor)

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
                    ) {
                    }

                    override fun onTextChanged(
                        s: CharSequence?,
                        start: Int,
                        before: Int,
                        count: Int
                    ) {

                        query =
                            s?.toString().orEmpty()

                        renderChannels()
                    }

                    override fun afterTextChanged(
                        s: Editable?
                    ) {
                    }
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

        // =====================================
