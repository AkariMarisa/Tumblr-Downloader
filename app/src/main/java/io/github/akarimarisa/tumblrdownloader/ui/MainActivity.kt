package io.github.akarimarisa.tumblrdownloader.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.bumptech.glide.Glide
import io.github.akarimarisa.tumblrdownloader.R
import io.github.akarimarisa.tumblrdownloader.TumblrDownloaderApplication
import io.github.akarimarisa.tumblrdownloader.databinding.ActivityMainBinding
import io.github.akarimarisa.tumblrdownloader.model.DownloadStatus
import io.github.akarimarisa.tumblrdownloader.ui.auth.TumblrLoginActivity
import io.github.akarimarisa.tumblrdownloader.ui.settings.SettingsActivity
import io.github.akarimarisa.tumblrdownloader.utils.ClipboardDedupe
import io.github.akarimarisa.tumblrdownloader.utils.DownloadUtils
import io.github.akarimarisa.tumblrdownloader.utils.LocaleHelper
import io.github.akarimarisa.tumblrdownloader.utils.LocalizedToast
import io.github.akarimarisa.tumblrdownloader.utils.BlogFeedParser
import io.github.akarimarisa.tumblrdownloader.utils.TumblrParser
import io.github.akarimarisa.tumblrdownloader.ui.download.DownloadFragment
import io.github.akarimarisa.tumblrdownloader.ui.download.DownloadsFragment
import kotlinx.coroutines.launch
import androidx.viewpager2.widget.ViewPager2
import android.util.Log

private const val TAG = "MainActivity"
private const val PREFS_NAME = "tumblr_downloader"
private const val PREF_CLIPBOARD_AUTO_DETECT = "clipboard_auto_detect"
private const val PREF_NOTIF_PERMISSION_ASKED = "notification_permission_asked"
private const val PREF_SAF_GUIDE_SHOWN = "saf_grant_guide_shown"
private const val REQ_POST_NOTIFICATIONS = 6011
private const val PREF_LAST_AUTO_URL = "last_auto_detected_url"

/**
 * Snapshot of the clipboard description taken when a link was last handled.
 *
 * Android stops delivering clip-change callbacks to a *backgrounded* app, so
 * the listener alone could not tell "the user copied the same link again"
 * from "nothing changed" (#1). The description carries a per-copy timestamp
 * on this device (`<11-14 12:36:13.763>`), and it stays stable while the
 * clip is unchanged — which makes it a usable change signal.
 */
private const val PREF_LAST_CLIP_DESC = "last_clip_description"

/** Delay before reading the clipboard: Android only allows the read once the window actually holds focus. */
private const val CLIPBOARD_CHECK_DELAY_MS = 200L

/** After a share is handled, the clipboard is ignored for this long so its stale content cannot fire a second flow. */
private const val SHARE_CLIPBOARD_GRACE_MS = 5_000L

class MainActivity : AppCompatActivity(), AccountSheet.Listener {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()
    private val prefs: SharedPreferences by lazy { getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    /** One-time folder-grant result (#R32) — opens the SAF tree picker. */
    private val safGrantLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val uri = result.data?.data
            if (result.resultCode == Activity.RESULT_OK && uri != null) {
                DownloadUtils.setDefaultDirGrant(this, uri)
                Log.i(TAG, "download folder granted: $uri")
            } else {
                Log.i(TAG, "download folder grant declined")
            }
        }
    private val clipboardManager by lazy { getSystemService(android.content.ClipboardManager::class.java) }

    /** Until this moment the clipboard is ignored because a share was just handled. */
    private var ignoreClipboardUntilMillis = 0L

    /**
     * The clip-change signal lives in [TumblrDownloaderApplication] (process
     * scope): an Activity-level listener died with the Activity, which is
     * routinely destroyed while the app is backgrounded — copies made in
     * another app during that window were then never seen (#1). The
     * last-URL check in [handleClipboardAutoDownload] stays as the fallback
     * when no change signal arrives at all.
     */
    /** Queue-wide actions shown in the Downloads-tab overflow popup. */
    private var hasPausable = false
    private var hasResumable = false

    private val loginLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (it.resultCode == Activity.RESULT_OK) {
            val data = it.data
            val username = data?.getStringExtra(io.github.akarimarisa.tumblrdownloader.ui.auth.TumblrLoginActivity.EXTRA_USERNAME)
            if (!username.isNullOrBlank()) {
                viewModel.setTumblrAccount(username)
            } else {
                viewModel.refreshTumblrAccount()
            }
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.applyToContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Edge-to-edge (feedback 2026-11-20): the aurora background runs
        // under the status/navigation bars; content children receive the
        // insets as margins instead of the root being padded.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(binding.mainRoot) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val navBase = (12 * resources.displayMetrics.density).toInt()
            fun setMargins(v: android.view.View, top: Int, bottom: Int) {
                val lp = v.layoutParams as android.view.ViewGroup.MarginLayoutParams
                if (lp.topMargin != top || lp.bottomMargin != bottom) {
                    lp.topMargin = top
                    lp.bottomMargin = bottom
                    v.layoutParams = lp
                }
            }
            setMargins(binding.viewPager, bars.top, bars.bottom)
            setMargins(binding.bottomNav, 0, navBase + bars.bottom)
            setMargins(binding.topOverlay, bars.top, 0)
            // Consume: insets were already distributed as margins above.
            // Letting them propagate gave BottomNavigationView a second
            // copy as internal bottom padding (oversized pill, feedback
            // 2026-11-20b).
            WindowInsetsCompat.CONSUMED
        }

        // First-run onboarding
        if (!OnboardingActivity.isDone(this)) {
            startActivity(Intent(this, OnboardingActivity::class.java))
        }

        binding.viewPager.adapter = MainPagerAdapter(this)

        binding.viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                val isDownloadsTab = position == 1
                binding.btnOverflow.isVisible = isDownloadsTab
                binding.bottomNav.selectedItemId =
                    if (isDownloadsTab) R.id.nav_downloads else R.id.nav_download
            }
        })

        setupNavigation()
        collectTumblrAccount()
        collectDownloadsState()
        TumblrDownloaderApplication.registerClipboardListener(this)
        handleIncomingIntent(intent)
    }

    override fun onDestroy() {
        // No window of ours is focused once this Activity is gone — otherwise
        // the process-level listener would treat a copy made while we are
        // destroyed as "our own" and drop it (#1).
        TumblrDownloaderApplication.setWindowFocused(false)
        super.onDestroy()
    }

    // Clipboard detection needs window focus to *read* the clip (Android 10+),
    // so the check runs from onWindowFocusChanged — and from the clip-change
    // listener when the copy happens while we are already focused.

    override fun onResume() {
        super.onResume()
        // Claim the singleton DownloadService progress listener so the
        // visible screen receives download updates regardless of which
        // ViewModel was constructed first. See
        // MainViewModel.claimServiceProgressListener() — fixes issue #24
        // (downloads stuck at "0%" while files complete).
        viewModel.claimServiceProgressListener()
        viewModel.refreshTumblrAccount()
        maybeRequestNotificationPermission()
        // The folder guide waits until the notification-permission round has
        // settled so the two first-run prompts never stack (#R32).
        val notifSettled =
            android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
                prefs.getBoolean(PREF_NOTIF_PERMISSION_ASKED, false) ||
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        if (notifSettled) maybeShowSafGrantGuide()
    }

    /**
     * #R32: one-time explanation + folder picker. The persistable tree grant
     * lets re-downloads overwrite files whose MediaStore row lost its owner
     * attribution instead of colliding into "(1)" copies.
     */
    private fun maybeShowSafGrantGuide() {
        if (!OnboardingActivity.isDone(this)) return
        if (prefs.getBoolean(PREF_SAF_GUIDE_SHOWN, false)) return
        if (DownloadUtils.getDefaultDirGrant(this) != null) return
        prefs.edit().putBoolean(PREF_SAF_GUIDE_SHOWN, true).apply()
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.saf_grant_title)
            .setMessage(R.string.saf_grant_message)
            .setPositiveButton(R.string.saf_grant_positive) { _, _ ->
                val initial = android.provider.DocumentsContract.buildTreeDocumentUri(
                    "com.android.externalstorage.documents",
                    "primary:${android.os.Environment.DIRECTORY_DOWNLOADS}/" +
                        DownloadUtils.getDefaultDownloadFolderName(this)
                )
                safGrantLauncher.launch(
                    Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                        putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, initial)
                    }
                )
            }
            .setNegativeButton(R.string.saf_grant_negative, null)
            .show()
    }

    /**
     * #R26: on Android 13+ ask for POST_NOTIFICATIONS exactly once, after
     * onboarding — without it the system blocks every notification from this
     * app (foreground progress included) and the user never learns why.
     */
    private fun maybeRequestNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return
        if (!OnboardingActivity.isDone(this)) return
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
        if (prefs.getBoolean(PREF_NOTIF_PERMISSION_ASKED, false)) return
        prefs.edit().putBoolean(PREF_NOTIF_PERMISSION_ASKED, true).apply()
        requestPermissions(
            arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
            REQ_POST_NOTIFICATIONS
        )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        Log.d(TAG, "onWindowFocusChanged hasFocus=$hasFocus")
        // Publish focus so the process-wide clipboard listener can tell our
        // own copies (focused) from copies made in other apps (#2).
        TumblrDownloaderApplication.setWindowFocused(hasFocus)
        if (hasFocus) {
            // onWindowFocusChanged(true) is the most reliable indicator that the
            // window has input focus, which is required by Android 10+ for
            // ClipboardManager.getPrimaryClip() to succeed (otherwise it throws
            // SecurityException).
            //
            // A cold start checks too: the last-URL dedupe survives process
            // death, so it still blocks stale links — skipping the first check
            // only made "copy a link, open the app" silently do nothing,
            // including after the process was killed mid-flow (#4).
            scheduleClipboardCheck()
        }
    }

    private fun scheduleClipboardCheck() {
        Handler(Looper.getMainLooper()).postDelayed({
            if (!isFinishing && !isDestroyed) {
                handleClipboardAutoDownload()
            }
        }, CLIPBOARD_CHECK_DELAY_MS)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun setupNavigation() {
        binding.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_download -> {
                    binding.viewPager.currentItem = 0
                    true
                }
                R.id.nav_downloads -> {
                    binding.viewPager.currentItem = 1
                    true
                }
                R.id.nav_settings -> {
                    // Settings is its own Activity: launch it on top and keep
                    // the current tab selected (return false).
                    startActivity(Intent(this, SettingsActivity::class.java))
                    false
                }
                else -> false
            }
        }
        binding.ivAvatar.setOnClickListener { openAccountSheet() }
        binding.btnOverflow.setOnClickListener { showActionsMenu() }
    }

    private fun openAccountSheet() {
        val account = viewModel.tumblrAccount.value
        AccountSheet.newInstance(
            username = account.username,
            status = account.status,
            avatarUrl = account.avatarUrl,
            loggedIn = account.isLoggedIn
        ).show(supportFragmentManager, "account")
    }

    override fun onAccountLogin() {
        loginLauncher.launch(TumblrLoginActivity.newIntent(this, ""))
    }

    override fun onAccountLogout() {
        viewModel.clearSavedCookies()
        LocalizedToast.show(
            LocaleHelper.contextForAppLocale(this),
            R.string.cookies_cleared_toast,
            android.widget.Toast.LENGTH_SHORT
        )
    }

    private fun collectTumblrAccount() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.tumblrAccount.collect { account ->
                    // The overlay avatar is the account entry point (IA
                    // decision 2026-11-19); the sheet reads fresh state from
                    // the ViewModel when opened, so only the image lives here.
                    val fallback = ContextCompat.getDrawable(this@MainActivity, R.mipmap.ic_launcher)
                    Glide.with(this@MainActivity)
                        .load(account.avatarUrl)
                        .placeholder(fallback)
                        .error(fallback)
                        .circleCrop()
                        .into(binding.ivAvatar)
                }
            }
        }
    }

    private fun showActionsMenu() {
        val popup = androidx.appcompat.widget.PopupMenu(this, binding.btnOverflow)
        popup.menuInflater.inflate(R.menu.toolbar_menu, popup.menu)
        popup.menu.findItem(R.id.menu_pause_all)?.isEnabled = hasPausable
        popup.menu.findItem(R.id.menu_resume_all)?.isEnabled = hasResumable
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.menu_pause_all -> {
                    viewModel.pauseAllDownloads()
                    true
                }
                R.id.menu_resume_all -> {
                    viewModel.resumeAllDownloads()
                    true
                }
                R.id.menu_clear_all -> {
                    showClearAllConfirmation()
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun showClearAllConfirmation() {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.clear_all_downloads)
            .setMessage(R.string.clear_all_confirm_message)
            .setPositiveButton(R.string.clear_all_confirm) { _, _ ->
                // Clear clipboard to prevent re-detection of the same URL
                // when the user switches away and back.
                runCatching {
                    clipboardManager.setPrimaryClip(
                        android.content.ClipData.newPlainText(null, "")
                    )
                }
                viewModel.clearAllDownloads()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun collectDownloadsState() {
        lifecycleScope.launch {
            viewModel.downloads.collect { list ->
                // Popup items are enabled/disabled from these flags each time
                // the Downloads-tab overflow opens (was: menu item state).
                hasPausable = list.any {
                    it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
                }
                hasResumable = list.any {
                    it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED
                }
            }
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return

        val rawText = intent.getStringExtra(Intent.EXTRA_TEXT)
            ?: intent.clipData?.getItemAt(0)?.coerceToText(this)?.toString()
            ?: return

        // Classify on an extracted URL, not the raw text: a commented share
        // (link + surrounding words) used to miss the blog branch, fall into
        // the post path and die silently (#R31).
        val blogUrl = BlogFeedParser.findBlogUrlInText(rawText)
        if (blogUrl != null) {
            // A blog link kicks off the batch-download flow instead of
            // single-post parsing — fill the Download tab field so the user
            // picks media options there.
            Log.d(TAG, "Incoming share is a blog URL: ${blogUrl.take(60)}")
            binding.viewPager.currentItem = 0
            viewModel.notifyFromClipboard(blogUrl)
            viewModel.promptBlogOptions(blogUrl)
            // Remember the raw clip: a cold start checks the clipboard too,
            // and the clipboard still holds exactly what the user shared (#4).
            rememberHandledClip(rawText)
            return
        }

        val postUrl = TumblrParser.firstTumblrUrl(rawText)
        if (postUrl == null) {
            // An explicit share must never fail silently (#R28, #R31).
            Log.d(TAG, "Incoming share is not a Tumblr URL: ${rawText.take(60)}")
            LocalizedToast.show(
                LocaleHelper.contextForAppLocale(this),
                R.string.invalid_url,
                android.widget.Toast.LENGTH_SHORT
            )
            rememberHandledClip(rawText)
            return
        }

        // Skip if this URL is already fully downloaded (same guard as clipboard auto-detect).
        if (viewModel.isUrlFullyCompleted(postUrl)) {
            Log.d(TAG, "Incoming share URL already fully downloaded, skipping: ${postUrl.take(60)}")
            rememberHandledClip(rawText)
            return
        }

        if (viewModel.enqueueFromUrl(postUrl)) {
            rememberHandledClip(rawText)
            viewModel.notifyFromClipboard(postUrl)
            binding.viewPager.currentItem = 0
        } else {
            // Transient rejection only (a parse is already running or a login
            // retry owns the UI) — the running parse shows the overlay/toasts,
            // so a second toast here would just double up.
            rememberHandledClip(rawText)
        }
    }

    /** Records a URL the app already acted on so the clipboard check skips it. */
    private fun rememberHandledClip(url: String) {
        prefs.edit()
            .putString(PREF_LAST_AUTO_URL, url)
            // Snapshot the clipboard state too: an unchanged clip must not be
            // re-processed after any handling (share included), while a new
            // copy — even of the same link — changes the description (#1).
            .putString(PREF_LAST_CLIP_DESC, clipboardManager.primaryClipDescription?.toString())
            .apply()
        // A share is the user's explicit input; the clipboard still holds
        // whatever was copied before it. Ignore it briefly so a stale link
        // cannot pop a second dialog on top of the one the share opened —
        // sharing a blog while a post link sits in the clipboard used to
        // trigger both at once (multi-source conflict).
        ignoreClipboardUntilMillis = android.os.SystemClock.elapsedRealtime() + SHARE_CLIPBOARD_GRACE_MS
    }

    private fun handleClipboardAutoDownload() {
        if (!prefs.getBoolean(PREF_CLIPBOARD_AUTO_DETECT, true)) {
            Log.d(TAG, "Clipboard auto-detect disabled via settings")
            return
        }

        if (android.os.SystemClock.elapsedRealtime() < ignoreClipboardUntilMillis) {
            Log.d(TAG, "clipboard check skipped — a share was just handled")
            return
        }

        val clipText = try {
            getClipboardText()
        } catch (e: SecurityException) {
            Log.w(TAG, "Clipboard read blocked (no window focus): ${e.message}")
            null
        } catch (e: Exception) {
            Log.w(TAG, "Clipboard read failed", e)
            null
        }
        if (clipText == null) {
            // Also proves the check ran — the early return used to be silent,
            // which made "detection never fires" impossible to tell apart
            // from "there was nothing to detect".
            Log.d(TAG, "clipboard check: no primary clip")
            return
        }

        if (clipText.isBlank()) {
            Log.d(TAG, "Clipboard is empty, skipping")
            return
        }

        // Change signal: the process-wide listener (works while we are
        // focused) plus the clip description, which Android only delivers to
        // a backgrounded app as data we read on return — its per-copy
        // timestamp changes when the user copies again, even the exact same
        // link, and stays stable otherwise (#1).
        val clipDescription = clipboardManager.primaryClipDescription?.toString()
        // The listener flag only — the description and the last URL are
        // combined by [ClipboardDedupe] below.
        val clipChanged = TumblrDownloaderApplication.consumeClipChange()
        val selfCopyDescription = TumblrDownloaderApplication.consumeSelfCopyDescription()

        // Our own copy from the URL field: adopt its description as the new
        // snapshot (so the description signal stays quiet) and skip — the
        // link is already in the field, re-parsing it is the #19 regression.
        // An external copy made afterwards carries a different description,
        // so it falls through to the normal signals below.
        if (ClipboardDedupe.isOwnFieldCopy(clipChanged, selfCopyDescription, clipDescription)) {
            clipDescription?.let {
                prefs.edit().putString(PREF_LAST_CLIP_DESC, it).apply()
            }
            Log.d(TAG, "Copy made in our own input field — ignoring")
            return
        }

        val isPostUrl = TumblrParser.isTumblrShareUrl(clipText)
        val isBlogUrl = !isPostUrl && BlogFeedParser.isBlogUrl(clipText)
        if (!isPostUrl && !isBlogUrl) {
            Log.d(TAG, "Clipboard not a Tumblr URL: ${clipText.take(60)}")
            return
        }

        // See [ClipboardDedupe] for the three signals and why they are
        // combined: re-copying the same link must open the picker again (#1),
        // while returning from the media viewer with an untouched clip must
        // stay quiet (#20).
        if (!ClipboardDedupe.shouldProcess(
                clipChangedSignal = clipChanged,
                clipText = clipText,
                lastUrl = prefs.getString(PREF_LAST_AUTO_URL, null),
                lastClipDescription = prefs.getString(PREF_LAST_CLIP_DESC, null),
                clipDescription = clipDescription
            )
        ) {
            Log.d(TAG, "Clipboard unchanged since last handling: ${clipText.take(60)}")
            return
        }

        // Skip if all items for this source URL are already fully downloaded.
        // This prevents spurious loading when returning from the media viewer
        // with a previously-completed Tumblr URL still in the clipboard.
        // Blog URLs are never "fully completed" (firstTumblrUrl has no match).
        if (viewModel.isUrlFullyCompleted(clipText)) {
            Log.d(TAG, "Clipboard URL already fully downloaded, skipping: ${clipText.take(60)}")
            return
        }

        Log.d(TAG, "Clipboard auto-detect: ${clipText.take(80)}")
        if (isBlogUrl) {
            // Blog URLs enter the batch flow: fill the field, switch to the
            // Download tab and let the type dialog decide (it starts the scan
            // directly when "auto download all media" is on).
            rememberHandledClip(clipText)
            binding.viewPager.currentItem = 0
            viewModel.notifyFromClipboard(clipText)
            viewModel.promptBlogOptions(clipText)
            Log.d(TAG, "Clipboard auto-detect: blog URL handed to the batch flow")
        } else if (viewModel.enqueueFromUrl(clipText)) {
            rememberHandledClip(clipText)
            // Switch to Download tab first so the user sees the loading overlay
            binding.viewPager.currentItem = 0
            viewModel.notifyFromClipboard(clipText)
            Log.d(TAG, "Clipboard auto-detect queued successfully")
        } else {
            Log.w(TAG, "Clipboard auto-detect enqueueFromUrl returned false")
        }
    }

    private fun getClipboardText(): String? {
        if (!clipboardManager.hasPrimaryClip()) return null
        return clipboardManager.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
    }

    fun showDownloadsTab() {
        binding.viewPager.currentItem = 1
    }

    inner class MainPagerAdapter(activity: MainActivity) : androidx.viewpager2.adapter.FragmentStateAdapter(activity) {
        override fun getItemCount(): Int = 2
        override fun createFragment(position: Int) = when (position) {
            0 -> DownloadFragment()
            else -> DownloadsFragment()
        }
    }
}
