package io.github.akarimarisa.tumblrdownloader.ui.settings

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import io.github.akarimarisa.tumblrdownloader.R
import io.github.akarimarisa.tumblrdownloader.databinding.FragmentSettingsBinding
import io.github.akarimarisa.tumblrdownloader.ui.about.AboutActivity
import io.github.akarimarisa.tumblrdownloader.ui.OnboardingActivity

/**
 * Settings as the third first-level page of the main pager (2026-11-22
 * user request: 设置做成和下载、下载列表一样的一级界面 — the bottom nav
 * switches pages in place instead of starting an Activity).
 *
 * Same content as the former SettingsActivity: category rows drill into
 * [SettingsDetailActivity] (kept — a single dense settings screen was
 * flagged in the F-Droid review thread), plus the former drawer entries
 * tutorial/about and the version footer.
 */
class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.rowDownload.setOnClickListener { open(SettingsCategory.DOWNLOAD) }
        binding.rowQuality.setOnClickListener { open(SettingsCategory.QUALITY) }
        binding.rowBlog.setOnClickListener { open(SettingsCategory.BLOG_SCAN) }
        binding.rowInterface.setOnClickListener { open(SettingsCategory.INTERFACE) }

        binding.rowTutorial.setOnClickListener {
            startActivity(OnboardingActivity.newTutorialIntent(requireContext()))
        }
        binding.rowAbout.setOnClickListener {
            startActivity(Intent(requireContext(), AboutActivity::class.java))
        }

        val version = runCatching {
            requireContext().packageManager.getPackageInfo(
                requireContext().packageName, 0
            ).versionName
        }.getOrNull() ?: "?"
        binding.tvVersionFooter.text = getString(R.string.app_name) + " " + version
    }

    private fun open(category: SettingsCategory) {
        startActivity(SettingsDetailActivity.newIntent(requireContext(), category))
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
