package io.github.akarimarisa.tumblrdownloader.ui.about

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import io.github.akarimarisa.tumblrdownloader.R
import io.github.akarimarisa.tumblrdownloader.utils.WaterMotion
import io.github.akarimarisa.tumblrdownloader.databinding.ActivityAboutBinding
import io.github.akarimarisa.tumblrdownloader.utils.LocaleHelper

class AboutActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAboutBinding

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.applyToContext(newBase))
    }


    // Water back: the reveal circle collapses into a drop, then finish
    // (mirror of the open reveal; WaterMotion drives the second pass).
    override fun finish() {
        if (WaterMotion.maybeCollapse(this)) return
        super.finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAboutBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // Water: circular reveal on open (drop on surface), skip on recreate.
        WaterMotion.revealOnOpen(this, savedInstanceState)


        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        // Mockup s6: the header is a bare back chevron — the app name
        // lives in the content block below, not in the toolbar.
        supportActionBar?.setDisplayShowTitleEnabled(false)

        binding.tvAppName.text = getString(R.string.app_name)
        binding.tvAppDescription.text = getString(R.string.about_description)

        val version = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0"
        }.getOrDefault("1.0")
        binding.tvAppVersion.text = getString(R.string.about_version, version)

        binding.btnLinkGithub.setOnClickListener { openUrl(URL_GITHUB) }
        binding.btnLinkFdroid.setOnClickListener { openUrl(URL_FDROID) }
        binding.btnLinkKofi.setOnClickListener { openUrl(URL_KOFI) }
        binding.btnKofiSupport.setOnClickListener { openUrl(URL_KOFI) }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            // No browser installed — nothing sensible to do, never crash.
        }
    }

    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    companion object {
        // Real destinations: the GitHub repo, the F-Droid store listing
        // (README badge URL) and the Ko-fi page from docs/README.
        private const val URL_GITHUB = "https://github.com/AkariMarisa/Tumblr-Downloader"
        private const val URL_FDROID = "https://f-droid.org/packages/io.github.akarimarisa.tumblrdownloader/"
        private const val URL_KOFI = "https://ko-fi.com/E0C822IGF6"
    }
}
