package io.github.akarimarisa.tumblrdownloader.ui.download

import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import io.github.akarimarisa.tumblrdownloader.R
import io.github.akarimarisa.tumblrdownloader.databinding.FragmentMediaPreviewSheetBinding
import io.github.akarimarisa.tumblrdownloader.model.MediaPreviewKind
import io.github.akarimarisa.tumblrdownloader.model.MediaPreviewRequest
import io.github.akarimarisa.tumblrdownloader.model.MediaPreviewSelection
import io.github.akarimarisa.tumblrdownloader.ui.MainViewModel

/**
 * Pre-download media picker as a bottom sheet (Phase 1 C6, mockup s2).
 *
 * The old shell was a plain [androidx.appcompat.app.AlertDialog] wrapper
 * ([MediaPreviewDialog], deleted) — this replaces ONLY the UI shell:
 * selection state, kind-chip toggling, select-all/clear and the
 * confirm/cancel callbacks are the same rules, now reported straight to
 * [MainViewModel] like before.
 *
 * Lifecycle notes (test row 3.7, rotation, is the high-risk row):
 *  - The request id travels in arguments; the request itself is read from
 *    the activity-scoped [MainViewModel] (survives rotation). If it is gone
 *    on arrival (process restore, already confirmed elsewhere) the sheet
 *    dismisses itself instead of rendering stale content.
 *  - The selection is saved in [onSaveInstanceState] and restored only when
 *    the saved request id matches — rotation reopens with the SAME selection.
 *  - [onDismiss] cancels the pending request only for a genuine user
 *    dismissal (back / scrim swipe) — never while the activity is changing
 *    configurations, or the picker would not reappear after rotation.
 */
class MediaPreviewSheet : BottomSheetDialogFragment() {

    private val viewModel: MainViewModel by activityViewModels()
    private var _binding: FragmentMediaPreviewSheetBinding? = null
    private val binding get() = _binding!!

    private var adapter: MediaPreviewAdapter? = null
    private var selection: MediaPreviewSelection? = null
    private var request: MediaPreviewRequest? = null

    /** True once confirm/skip delivered their result (dismiss must not cancel). */
    private var resolved = false

    /** The parse request this sheet was created for (dedupe key, see DownloadFragment). */
    val requestId: String
        get() = requireArguments().getString(ARG_REQUEST_ID).orEmpty()

    override fun getTheme(): Int = R.style.Theme_TumblrDownloader_Aurora_BottomSheet

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMediaPreviewSheetBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        // Stale guard: restored after process death / confirmed elsewhere.
        val req = viewModel.mediaPreview.value?.takeIf { it.id == requestId }
        if (req == null) {
            resolved = true
            dismissAllowingStateLoss()
            return
        }
        request = req

        val savedFor = savedInstanceState?.getString(KEY_FOR_ID)
        val savedSelection = savedInstanceState?.getIntArray(KEY_SELECTED)?.toSet()
        val initial =
            if (savedFor == requestId && savedSelection != null) {
                MediaPreviewSelection(req.items, savedSelection.intersect(req.items.indices.toSet()))
            } else {
                MediaPreviewSelection(req.items)
            }
        selection = initial

        val gridAdapter = MediaPreviewAdapter { index ->
            selection = selection?.toggle(index)
            render()
        }
        adapter = gridAdapter
        binding.rvPreview.layoutManager = GridLayoutManager(requireContext(), 2)
        binding.rvPreview.adapter = gridAdapter
        gridAdapter.submit(req.items, initial.selected)

        binding.btnSelectAllMedia.setOnClickListener {
            selection = selection?.selectAll()
            render()
        }
        binding.btnSelectNoneMedia.setOnClickListener {
            selection = selection?.selectNone()
            render()
        }
        binding.btnImages.setOnClickListener { toggleKind(MediaPreviewKind.IMAGES) }
        binding.btnVideos.setOnClickListener { toggleKind(MediaPreviewKind.VIDEOS) }
        binding.btnGifs.setOnClickListener { toggleKind(MediaPreviewKind.GIFS) }

        binding.btnSkip.setOnClickListener {
            resolved = true
            viewModel.cancelMediaPreview(requestId)
            dismiss()
        }
        binding.btnDownload.setOnClickListener {
            val sel = selection ?: return@setOnClickListener
            if (sel.noneSelected) return@setOnClickListener
            resolved = true
            viewModel.confirmMediaPreview(requestId, sel.selected)
            dismiss()
        }

        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_FOR_ID, requestId)
        selection?.let { outState.putIntArray(KEY_SELECTED, it.selected.toIntArray()) }
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        // Genuine dismissal only: back press, scrim tap, drag-to-dismiss.
        // Never on rotation (changing configurations) or after confirm/skip.
        if (!resolved && isAdded && activity?.isChangingConfigurations != true) {
            viewModel.cancelMediaPreview(requestId)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.rvPreview.adapter = null
        adapter = null
        _binding = null
    }

    private fun toggleKind(kind: MediaPreviewKind) {
        selection = selection?.toggleKind(kind)
        render()
    }

    /** Same presentation rules the old dialog used, plus the mockup chip state. */
    private fun render() {
        val req = request ?: return
        val sel = selection ?: return
        val b = binding

        b.tvPreviewSummary.text = getString(
            R.string.media_preview_summary,
            sel.selectedCount,
            req.items.size
        )

        styleChip(b.btnImages, MediaPreviewKind.IMAGES, sel)
        styleChip(b.btnVideos, MediaPreviewKind.VIDEOS, sel)
        styleChip(b.btnGifs, MediaPreviewKind.GIFS, sel)

        b.btnSelectAllMedia.isEnabled = !sel.allSelected
        b.btnSelectNoneMedia.isEnabled = !sel.noneSelected

        b.btnDownload.text = getString(R.string.media_preview_download_selected, sel.selectedCount)
        b.btnDownload.isEnabled = !sel.noneSelected
        // The gradient pill has no disabled tint of its own — dim it so
        // 下载（0）reads as disabled (test 3.3).
        b.btnDownload.alpha = if (sel.noneSelected) 0.45f else 1f

        adapter?.updateSelection(sel.selected)
    }

    /**
     * Chip = one-tap kind toggle with the count in the label (test 3.2).
     * Mockup s2 shows the fully-selected kind wearing the brand gradient;
     * everything else stays glass, zero-count kinds are disabled.
     */
    private fun styleChip(btn: MaterialButton, kind: MediaPreviewKind, sel: MediaPreviewSelection) {
        val count = sel.countOf(kind)
        btn.text = getString(R.string.media_preview_count, chipLabel(kind), count)
        btn.isEnabled = count > 0

        val items = request?.items ?: return
        val kindIndices = items.indices.filter { MediaPreviewSelection.kindOf(items[it]) == kind }
        val allOn = kindIndices.isNotEmpty() && kindIndices.all { it in sel.selected }

        if (allOn) {
            btn.setBackgroundResource(R.drawable.aurora_btn_primary)
            btn.setTextColor(ContextCompat.getColor(requireContext(), R.color.aurora_on_gradient))
        } else {
            btn.setBackgroundResource(R.drawable.aurora_btn_glass)
            btn.setTextColor(
                ContextCompat.getColorStateList(requireContext(), R.color.aurora_btn_text)
            )
        }
    }

    private fun chipLabel(kind: MediaPreviewKind): String = when (kind) {
        MediaPreviewKind.IMAGES -> getString(R.string.media_preview_images)
        MediaPreviewKind.VIDEOS -> getString(R.string.media_preview_videos)
        MediaPreviewKind.GIFS -> getString(R.string.media_preview_gifs)
    }

    companion object {
        private const val ARG_REQUEST_ID = "request_id"
        private const val KEY_FOR_ID = "saved_for_id"
        private const val KEY_SELECTED = "selected"

        /** Log tag + fragment tag for the sheet in DownloadFragment. */
        const val TAG = "media_preview_sheet"

        fun newInstance(requestId: String): MediaPreviewSheet = MediaPreviewSheet().apply {
            arguments = Bundle().apply { putString(ARG_REQUEST_ID, requestId) }
        }
    }
}
