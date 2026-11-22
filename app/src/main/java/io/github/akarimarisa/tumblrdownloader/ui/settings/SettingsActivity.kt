package io.github.akarimarisa.tumblrdownloader.ui.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import io.github.akarimarisa.tumblrdownloader.R
import io.github.akarimarisa.tumblrdownloader.databinding.ActivitySettingsBinding
import io.github.akarimarisa.tumblrdownloader.ui.about.AboutActivity
import io.github.akarimarisa.tumblrdownloader.ui.OnboardingActivity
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
 * Aurora revamp (Phase 1 C5): big headline + glass category cards, and
 * the former drawer entries — tutorial and about — as rows. Theme
 * switching lives inside the 界面 (Interface) category menu (moved back
 * there 2026-11-22: 用户要求主题设置放在界面菜单里).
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

        val version = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "?"
        binding.tvVersionFooter.text = getString(R.string.app_name) + " " + version
    }

    private fun open(category: SettingsCategory) {
        startActivity(SettingsDetailActivity.newIntent(this, category))
    }
}
