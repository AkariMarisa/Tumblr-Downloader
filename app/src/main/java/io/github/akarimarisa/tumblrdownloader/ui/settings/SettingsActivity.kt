package io.github.akarimarisa.tumblrdownloader.ui.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import io.github.akarimarisa.tumblrdownloader.R
import io.github.akarimarisa.tumblrdownloader.databinding.ActivitySettingsBinding
import io.github.akarimarisa.tumblrdownloader.model.ThemeMode
import io.github.akarimarisa.tumblrdownloader.model.ThemeModePrefs
import io.github.akarimarisa.tumblrdownloader.ui.about.AboutActivity
import io.github.akarimarisa.tumblrdownloader.ui.OnboardingActivity
import io.github.akarimarisa.tumblrdownloader.ui.MainActivity
import io.github.akarimarisa.tumblrdownloader.utils.LocaleHelper

/**
 * First level of the settings hierarchy.
 *
 * It deliberately lists *only* the settings categories — the concrete options
 * live one level down in [SettingsDetailActivity]. A single screen holding
 * every option (directory, concurrency, rate limit, qualities, blog scan
 * pacing, language, cache) was flagged as too dense in the F-Droid
 * review thread, so the screen became a short menu of focused sub-screens.
 *
 * Aurora revamp (Phase 1 C5): big headline + glass category cards, the
 * theme segmented control (moved here from the Interface detail per the
 * 2026-11-19 IA decision), and the former drawer entries — tutorial and
 * about — as rows.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.applyToContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Edge-to-edge like MainActivity: aurora runs under the bars, the
        // scroll content receives the insets as margins.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(binding.settingsRoot) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val lp = binding.scroll.layoutParams as android.view.ViewGroup.MarginLayoutParams
            if (lp.topMargin != bars.top || lp.bottomMargin != bars.bottom) {
                lp.topMargin = bars.top
                lp.bottomMargin = bars.bottom
                binding.scroll.layoutParams = lp
            }
            WindowInsetsCompat.CONSUMED
        }

        binding.btnBack.setOnClickListener { finish() }

        binding.rowDownload.setOnClickListener { open(SettingsCategory.DOWNLOAD) }
        binding.rowQuality.setOnClickListener { open(SettingsCategory.QUALITY) }
        binding.rowBlog.setOnClickListener { open(SettingsCategory.BLOG_SCAN) }
        binding.rowInterface.setOnClickListener { open(SettingsCategory.INTERFACE) }

        // Former drawer entries (IA decision 2026-11-19).
        binding.rowTutorial.setOnClickListener {
            startActivity(OnboardingActivity.newTutorialIntent(this))
        }
        binding.rowAbout.setOnClickListener {
            startActivity(Intent(this, AboutActivity::class.java))
        }

        // Theme segmented control — same flow as the old detail dialog
        // (persist + delegate + task restart; recreate() alone is
        // unreliable for AppCompatDelegate, see SettingsDetailActivity).
        binding.btnThemeSystem.setOnClickListener { applyTheme(ThemeMode.SYSTEM) }
        binding.btnThemeLight.setOnClickListener { applyTheme(ThemeMode.LIGHT) }
        binding.btnThemeDark.setOnClickListener { applyTheme(ThemeMode.DARK) }
        renderThemeSelection(ThemeModePrefs.read(this))

        val version = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "?"
        binding.tvVersionFooter.text = getString(R.string.app_name) + " " + version
    }

    private fun applyTheme(mode: ThemeMode) {
        if (ThemeModePrefs.read(this) == mode) return
        ThemeModePrefs.set(this, mode)
        AppCompatDelegate.setDefaultNightMode(mode.nightMode)
        // Restart the entire task so DayNight applies the new mode
        // everywhere immediately (same rationale as the old dialog).
        startActivity(Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
        finishAffinity()
    }

    private fun renderThemeSelection(mode: ThemeMode) {
        val pairs = listOf(
            binding.btnThemeSystem to ThemeMode.SYSTEM,
            binding.btnThemeLight to ThemeMode.LIGHT,
            binding.btnThemeDark to ThemeMode.DARK
        )
        for ((btn, m) in pairs) {
            val selected = m == mode
            btn.setBackgroundResource(
                if (selected) R.drawable.aurora_btn_primary else R.drawable.aurora_btn_glass
            )
            btn.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (selected) R.color.aurora_on_gradient else R.color.aurora_ink
                )
            )
        }
    }

    private fun open(category: SettingsCategory) {
        startActivity(SettingsDetailActivity.newIntent(this, category))
    }
}
