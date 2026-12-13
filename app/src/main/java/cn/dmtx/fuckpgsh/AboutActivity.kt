package cn.dmtx.fuckpgsh

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView


private const val FULL = -1
private const val AUTO = -2

class AboutActivity : Activity() {
    private fun stack(horizontal: Boolean = false) = LinearLayout(this).apply {
        orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        gravity = Gravity.CENTER
    }

    private fun LinearLayout.add(v: View, w: Int = FULL, h: Int = AUTO, gap: Int = 0, weight: Float = 0f) {
        addView(v, LinearLayout.LayoutParams(
            if (w > 0) dp(w) else w, if (h > 0) dp(h) else h, weight
        ).apply { topMargin = dp(gap) })
    }

    private fun label(value: String, size: Int, weight: Int = 420, color: Int = ink,
                      centered: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        gravity = if (centered) Gravity.CENTER else Gravity.CENTER_VERTICAL
        includeFontPadding = false
        setLineSpacing(0f, 1.18f)
    }

    private fun LinearLayout.card(title: String, symbol: String, body: LinearLayout.() -> Unit) {
        val panel = stack()
        panel.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(android.graphics.Color.WHITE)
            cornerRadius = dp(16).toFloat()
        }
        panel.setPadding(dp(21), dp(20), dp(21), dp(22))
        val row = stack(true)
        row.add(Glyph(this@AboutActivity, symbol, blue), 21, 21)
        row.add(View(this@AboutActivity), 9, 1)
        row.add(label(title, 19, 720).apply { isAccessibilityHeading = true }, 0, AUTO, weight = 1f)
        panel.add(row)
        panel.body()
        add(panel, gap = 16)
    }

    private fun LinearLayout.paragraph(id: Int, emphasis: Boolean = false) {
        val p = if (emphasis) label(getString(id), 16, 680, blue)
                else label(getString(id), 15, 420, 0xff2a435e.toInt())
        p.setLineSpacing(0f, 1.35f)
        add(p, gap = 12)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.setDecorFitsSystemWindows(false)

        val root = FrameLayout(this)
        root.setBackgroundColor(pageColor)
        val bounds = FrameLayout(this)
        root.addView(bounds)
        val column = stack()
        bounds.addView(column, FrameLayout.LayoutParams(FULL, FULL, Gravity.CENTER))
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            bounds.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        bounds.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val inset = ((v.width - v.paddingLeft - v.paddingRight - dp(560)) / 2).coerceAtLeast(0)
            column.setPadding(inset, 0, inset, 0)
        }
        val bar = stack(true)
        bar.setPadding(dp(20), dp(8), dp(20), dp(6))
        val back = stack()
        back.glass()
        back.add(Glyph(this, "返回", ink), 22, 22)
        back.contentDescription = "返回"
        back.isFocusable = true
        back.setOnClickListener { finish() }
        bar.add(back, 48, 48)
        val notices = intent.getBooleanExtra("notices", false)
        val heading = if (notices) "第三方开源许可" else getString(R.string.about_title, getString(R.string.app_name))
        title = heading
        bar.add(label(heading, 18, 680, ink, true).apply { isAccessibilityHeading = true }, 0, AUTO, weight = 1f)
        bar.add(View(this), 48, 1)
        column.add(bar)
        val scroll = ScrollView(this).apply {
            id = R.id.about_scroll
            isVerticalScrollBarEnabled = false
        }
        val body = stack()
        body.setPadding(dp(20), dp(2), dp(20), dp(32))
        scroll.addView(body, FrameLayout.LayoutParams(FULL, AUTO))
        column.add(scroll, FULL, 0, weight = 1f)
        if (notices) showNotices(body) else showAbout(body)
        setContentView(root)
    }

    private fun LinearLayout.link(name: String, action: () -> Unit) {
        val row = stack(true)
        row.minimumHeight = dp(48)
        row.add(label(name, 15, 650, blue), 0, AUTO, weight = 1f)
        row.add(Glyph(this@AboutActivity, "更多", blue), 18, 18)
        row.isFocusable = true
        row.setOnClickListener { action() }
        add(row, gap = 4)
    }

    private fun showNotices(body: LinearLayout) = with(body) {
        card("第三方组件", "开源") {
            paragraph(R.string.about_libraries)
            link("ZXing Core 3.5.3") { openPage("https://github.com/zxing/zxing") }
            add(label("Copyright ZXing authors", 13, color = muted))
            link("Kotlin 标准库 2.2.10") { openPage("https://github.com/JetBrains/kotlin") }
            link("JetBrains Annotations 13.0") { openPage("https://github.com/JetBrains/java-annotations") }
        }
        card("Apache License 2.0", "声明") {
            val license = assets.open("Zxing.txt").bufferedReader().use {
                it.readLine() // ZXing attribution is displayed in the component list.
                it.readText().trim()
            }
            val paragraphs = license.split(Regex("""\n\s*\n"""))
            for (p in paragraphs) {
                add(label(p.replace(Regex("""\s+"""), " "), 14, color = ink).apply {
                    setLineSpacing(0f, 1.25f)
                    setTextIsSelectable(true)
                }, gap = 12)
            }
        }
    }

    private fun showAbout(body: LinearLayout) = with(body) {
        add(android.widget.ImageView(this@AboutActivity).apply { setImageResource(R.drawable.icon) }, 68, 68, 16)
        add(label(getString(R.string.about_motto), 25, 750, ink, true), gap = 4)
        add(label("v" + BuildConfig.VERSION_NAME, 14, 550, muted, true), gap = 5)
        card("开发初衷", "收藏") {
            paragraph(R.string.about_reason)
            paragraph(R.string.about_ads)
            paragraph(R.string.about_why)
            paragraph(R.string.about_simple)
            paragraph(R.string.about_steps, true)
        }
        card("免费与开源", "开源") {
            paragraph(R.string.about_free)
            paragraph(R.string.about_source)
            link("GitHub · $REPOSITORY") { openPage(PROJECT_URL) }
            link("项目许可 · MIT") { openPage("$PROJECT_URL/blob/main/LICENSE") }
            link("第三方开源许可") {
                startActivity(Intent(this@AboutActivity, AboutActivity::class.java).putExtra("notices", true))
            }
        }
        card("免责声明", "声明") {
            paragraph(R.string.about_independent)
            paragraph(R.string.about_fees)
            paragraph(R.string.about_risk)
        }
        card("关于维护", "毕业") {
            paragraph(R.string.about_author)
            paragraph(R.string.about_graduation, true)
            paragraph(R.string.about_handover)
            paragraph(R.string.about_goodbye)
        }
        add(label(getString(R.string.about_wish), 16, 650, ink, true), gap = 30)
        add(label(getString(R.string.about_signature), 14, 500, muted, true), gap = 10)
    }

}
