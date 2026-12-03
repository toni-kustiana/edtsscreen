package id.co.edtslib.edtsscreen.inappbanner.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import android.view.LayoutInflater
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import id.co.edtslib.data.ProcessResult
import id.co.edtslib.data.ProcessResultDelegate
import id.co.edtslib.data.Result
import id.co.edtslib.edtsds.popup.Popup
import id.co.edtslib.edtsscreen.databinding.DialogInAppBannerBinding
import id.co.edtslib.edtsscreen.inappbanner.domain.model.InAppBannerData
import id.co.edtslib.edtsscreen.inappbanner.domain.usecase.InAppBannerUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import androidx.core.net.toUri
import androidx.core.graphics.get

open class InAppBannerDialog(private val fragmentActivity: FragmentActivity,
                             private val flowData: Flow<Result<InAppBannerData?>>?,
                             private val dismissible: Boolean = false): KoinComponent {
    private val inAppBannerUseCase: InAppBannerUseCase by inject()

    private var popup: Popup? = null
    private val binding = DialogInAppBannerBinding.inflate(LayoutInflater.from(fragmentActivity))

    var delegate: InAppBannerDelegate? = null

    private fun show() {
        fragmentActivity.lifecycleScope.launch {
            flowData?.collectLatest {
                ProcessResult(
                    result = it,
                    delegate = object : ProcessResultDelegate<InAppBannerData?> {
                        override fun error(
                            code: String?,
                            message: String?,
                            data: InAppBannerData?
                        ) {
                            dialog = null
                            delegate?.onError(
                                code = code,
                                message = message,
                                data = data
                            )
                        }

                        override fun errorConnection(data: InAppBannerData?) {
                            dialog = null
                            delegate?.onError(
                                code = "404",
                                message = null,
                                data = null
                            )
                        }

                        override fun errorSystem(data: InAppBannerData?) {
                            dialog = null
                            delegate?.onError(
                                code = "503",
                                message = null,
                                data = null
                            )
                        }

                        override fun loading() {

                        }

                        override fun success(data: InAppBannerData?) {
                            if (data?.image?.isNotEmpty() == true) {
                                showBanner(data)
                            }
                            else {
                                dialog = null
                            }
                        }

                        override fun unAuthorize(message: String?) {
                            dialog = null
                            delegate?.onError(
                                code = "401",
                                message = null,
                                data = null
                            )
                        }
                    }

                    )
            }
        }
    }

    @SuppressLint("CheckResult")
    fun showBanner(banner: InAppBannerData) {
        if (!canShowPopup()) {
            dialog = null
            return
        }

        if (popup == null) {
            popup = try {
                Popup.showFullScreen(
                    view = binding.root,
                    dismissible = dismissible
                )
            } catch (_: WindowManager.BadTokenException) {
                dialog = null
                null
            }
            popup?.setOnDismissListener {
                inAppBannerUseCase.show(banner)
                popup = null
                dialog = null
            }
        }

        if (popup == null) {
            return
        }

        binding.clDialog.setOnClickListener {
            if (dismissible) {
                close(banner)
            }
        }

        binding.ivClose.setOnClickListener {
            close(banner)
        }

        binding.imageView.setOnClickListener {
            click(banner)
        }

        // Size the shimmer before the first frame is drawn so the card doesn't
        // appear collapsed and then jump to its placeholder height.
        binding.root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val width = binding.shimmerFrameLayout.width
                if (width <= 0) return true
                binding.root.viewTreeObserver.removeOnPreDrawListener(this)

                val lpShimmer = binding.shimmerFrameLayout.layoutParams as FrameLayout.LayoutParams
                val targetHeight = (width * 1.14).toInt()
                if (lpShimmer.height == targetHeight) return true
                lpShimmer.height = targetHeight
                binding.shimmerFrameLayout.layoutParams = lpShimmer
                // skip this frame; the next one is drawn with the correct size
                return false
            }
        })

        binding.root.post {
            if (! fragmentActivity.isDestroyed) {
                try {
                    Glide.
                    with(fragmentActivity).
                    load(banner.image).
                    listener(object : RequestListener<Drawable> {
                        override fun onLoadFailed(
                            e: GlideException?,
                            model: Any?,
                            target: Target<Drawable>?,
                            isFirstResource: Boolean
                        ): Boolean {
                            close()
                            return true
                        }

                        override fun onResourceReady(
                            resource: Drawable?,
                            model: Any?,
                            target: Target<Drawable>?,
                            dataSource: DataSource?,
                            isFirstResource: Boolean
                        ): Boolean {
                            binding.imageView.post {
                                if (resource != null) {
                                    val w = resource.intrinsicWidth
                                    val h = resource.intrinsicHeight

                                    // Animate card height from placeholder to image ratio and
                                    // crossfade shimmer -> image instead of an abrupt swap.
                                    TransitionManager.beginDelayedTransition(
                                        binding.clDialog,
                                        TransitionSet()
                                            .setOrdering(TransitionSet.ORDERING_TOGETHER)
                                            .addTransition(ChangeBounds())
                                            .addTransition(Fade())
                                            .setDuration(250)
                                            .setInterpolator(FastOutSlowInInterpolator())
                                    )

                                    val lp = binding.imageView.layoutParams as FrameLayout.LayoutParams
                                    lp.height = if (w > 0 && h > 0) binding.imageView.width * h / w
                                        else FrameLayout.LayoutParams.WRAP_CONTENT
                                    binding.imageView.layoutParams = lp

                                    binding.imageView.setImageDrawable(resource)
                                    binding.shimmerFrameLayout.isVisible = false

                                    binding.imageView.post {
                                        if (binding.imageView.drawable is BitmapDrawable) {
                                            val rect = Rect()
                                            binding.ivClose.getLocalVisibleRect(rect)

                                            val bitmapDrawable = binding.imageView.drawable as BitmapDrawable
                                            if (! bitmapDrawable.bitmap.isRecycled) {
                                                val pixel =
                                                    bitmapDrawable.bitmap[rect.left, rect.top]

                                                val r = Color.red(pixel)
                                                val g = Color.green(pixel)
                                                val b = Color.blue(pixel)

                                                binding.ivClose.isActivated =
                                                    r > 0xAA && g > 0xAA && b > 0xAA
                                            }
                                        }
                                    }
                                    delegate?.onShown(banner)
                                }
                                else {
                                    close()
                                }
                            }

                            return true
                        }

                    }).submit()
                }
                catch (_: Exception) {

                }
            }
        }
    }

    private fun canShowPopup(): Boolean {
        return !fragmentActivity.isFinishing &&
            !fragmentActivity.isDestroyed &&
            fragmentActivity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    }

    fun close() {
        popup?.cancel()
    }

    protected open fun close(banner: InAppBannerData) {
        delegate?.close(banner)
        popup?.cancel()
    }

    protected open fun click(banner: InAppBannerData?) {
        delegate?.onClick(banner)
        if (banner?.deepLinkValue?.isNotEmpty() == true) {
            val uri = banner.deepLinkValue.toUri()
            val url = if (uri.scheme?.isNotEmpty() == true) {
                banner.deepLinkValue
            }
            else {
                "https://${banner.deepLinkValue}"
            }
            try {
                val intent = Intent(Intent.ACTION_VIEW)
                intent.data = url.toUri()
                fragmentActivity.startActivity(intent)
                popup?.cancel()
            }
            catch (_: Exception) {
                Toast.makeText(fragmentActivity, "Unknown Intent $url", Toast.LENGTH_LONG).show()
            }
        }
    }

    companion object {
        var dialog: InAppBannerDialog? = null
        fun show(fragmentActivity: FragmentActivity,
                 flowData: Flow<Result<InAppBannerData?>>,
                 dismissible: Boolean = false): InAppBannerDialog? {
            if (dialog == null) {
                dialog = InAppBannerDialog(
                    fragmentActivity = fragmentActivity,
                    flowData = flowData,
                    dismissible = dismissible
                )
                dialog?.show()
            }

            return dialog
        }

        fun show(fragmentActivity: FragmentActivity, url: String?): InAppBannerDialog? {
            if (dialog == null) {
                dialog = InAppBannerDialog(
                    fragmentActivity = fragmentActivity,
                    flowData = null
                )
                dialog?.showBanner(InAppBannerData.create(url))
            }

            return dialog
        }
    }

}
