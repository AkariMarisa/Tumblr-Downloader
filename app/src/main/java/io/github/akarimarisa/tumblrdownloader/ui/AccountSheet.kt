package io.github.akarimarisa.tumblrdownloader.ui

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import io.github.akarimarisa.tumblrdownloader.R
import io.github.akarimarisa.tumblrdownloader.databinding.FragmentAccountSheetBinding

/**
 * Account bottom sheet — the Phase 1 replacement for the drawer header
 * (IA decision 2026-11-19: the top-right avatar opens this sheet; login
 * and logout live here, tutorial/about moved to Settings).
 *
 * The account state is a snapshot from the Activity at open time; the
 * sheet is transient and the Activity re-opens it with fresh data.
 */
class AccountSheet : BottomSheetDialogFragment() {

    interface Listener {
        fun onAccountLogin()
        fun onAccountLogout()
    }

    private var listener: Listener? = null

    override fun onAttach(context: Context) {
        super.onAttach(context)
        listener = context as? Listener
    }

    override fun onDetach() {
        listener = null
        super.onDetach()
    }

    override fun getTheme(): Int = R.style.Theme_TumblrDownloader_Aurora_BottomSheet

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = FragmentAccountSheetBinding.inflate(inflater, container, false).root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentAccountSheetBinding.bind(view)
        val args = requireArguments()
        val loggedIn = args.getBoolean(ARG_LOGGED_IN)

        binding.tvSheetName.text = if (loggedIn) {
            args.getString(ARG_NAME) ?: getString(R.string.drawer_user_logged_in)
        } else {
            getString(R.string.drawer_not_logged_in)
        }
        binding.tvSheetStatus.text = if (loggedIn) {
            getString(
                R.string.drawer_user_status_logged_in,
                args.getString(ARG_STATUS).orEmpty()
                    .ifBlank { getString(R.string.drawer_user_status_online) }
            )
        } else {
            getString(R.string.drawer_user_status_logged_out)
        }

        val fallback = ContextCompat.getDrawable(requireContext(), R.mipmap.ic_launcher)
        Glide.with(this)
            .load(args.getString(ARG_AVATAR))
            .placeholder(fallback)
            .error(fallback)
            .circleCrop()
            .into(binding.ivSheetAvatar)

        val action: MaterialButton = binding.btnSheetAction
        if (loggedIn) {
            // Log out reads as a secondary/destructive action: glass outline
            // with accent text instead of the primary gradient.
            action.setBackgroundResource(R.drawable.aurora_glass_outline)
            action.setTextColor(ContextCompat.getColor(requireContext(), R.color.aurora_accent))
            action.setText(R.string.menu_logout)
        } else {
            action.setText(R.string.account_login)
        }
        action.setOnClickListener {
            val l = listener
            dismiss()
            if (loggedIn) l?.onAccountLogout() else l?.onAccountLogin()
        }
    }

    companion object {
        private const val ARG_NAME = "name"
        private const val ARG_STATUS = "status"
        private const val ARG_AVATAR = "avatar"
        private const val ARG_LOGGED_IN = "logged_in"

        fun newInstance(
            username: String?,
            status: String?,
            avatarUrl: String?,
            loggedIn: Boolean
        ) = AccountSheet().apply {
            arguments = Bundle().apply {
                putString(ARG_NAME, username)
                putString(ARG_STATUS, status)
                putString(ARG_AVATAR, avatarUrl)
                putBoolean(ARG_LOGGED_IN, loggedIn)
            }
        }
    }
}
