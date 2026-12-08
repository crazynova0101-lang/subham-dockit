package com.dockit.app.monetize

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.viewinterop.AndroidView
import com.dockit.app.BuildConfig
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import java.util.concurrent.atomic.AtomicBoolean

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/**
 * AdMob with Google's UMP consent form (required in EU/UK). No ads for Pro users.
 * Banner on the main tabs; an interstitial at most every 3 minutes, after a finished task, never on the first one.
 */
object Ads {
    private const val TAG = "Ads"
    private const val INTERSTITIAL_GAP_MS = 3 * 60 * 1000L

    var ready by mutableStateOf(false)
        private set
    var privacyOptionsRequired by mutableStateOf(false)
        private set

    private val started = AtomicBoolean(false)
    private var interstitial: InterstitialAd? = null
    private var loading = false
    private var lastShown = 0L
    private var finishedTasks = 0

    val enabled get() = !Pro.isPro

    /** Call from the activity's onCreate: gathers consent if needed, then starts the SDK. */
    fun start(activity: Activity) {
        if (!enabled) return
        val info = UserMessagingPlatform.getConsentInformation(activity)
        info.requestConsentInfoUpdate(
            activity, ConsentRequestParameters.Builder().build(),
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { err ->
                    if (err != null) Log.w(TAG, "consent: ${err.message}")
                    privacyOptionsRequired =
                        info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
                    if (info.canRequestAds()) initSdk(activity.applicationContext)
                }
            },
            { err -> Log.w(TAG, "consent update: ${err.message}"); if (info.canRequestAds()) initSdk(activity.applicationContext) },
        )
        // Consent from an earlier session: start right away.
        if (info.canRequestAds()) initSdk(activity.applicationContext)
    }

    fun showPrivacyOptions(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { err -> if (err != null) Log.w(TAG, err.message) }
    }

    private fun initSdk(context: Context) {
        if (!started.compareAndSet(false, true)) return
        MobileAds.initialize(context) {
            ready = true
            loadInterstitial(context)
        }
    }

    private fun loadInterstitial(context: Context) {
        if (!enabled || loading || interstitial != null) return
        loading = true
        InterstitialAd.load(context, BuildConfig.ADMOB_INTERSTITIAL_ID, AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) { interstitial = ad; loading = false }
                override fun onAdFailedToLoad(error: LoadAdError) { interstitial = null; loading = false }
            })
    }

    /** A task produced a file. Maybe show an interstitial (natural break point). */
    fun onTaskFinished(activity: Activity) {
        finishedTasks++
        if (!enabled || !ready) return
        val now = SystemClock.elapsedRealtime()
        val ad = interstitial
        if (finishedTasks < 2 || (lastShown != 0L && now - lastShown < INTERSTITIAL_GAP_MS) || ad == null) {
            if (ad == null) loadInterstitial(activity.applicationContext)
            return
        }
        val app = activity.applicationContext
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() { loadInterstitial(app) }
            override fun onAdFailedToShowFullScreenContent(error: AdError) { loadInterstitial(app) }
        }
        interstitial = null
        lastShown = now
        ad.show(activity)
    }
}

/** Adaptive banner; renders nothing for Pro users or before the SDK is ready. */
@Composable
fun BannerAd(modifier: Modifier = Modifier) {
    if (!Ads.enabled || !Ads.ready) return
    val widthDp = LocalConfiguration.current.screenWidthDp
    AndroidView(
        modifier = modifier.fillMaxWidth(),
        factory = { ctx ->
            AdView(ctx).apply {
                setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(ctx, widthDp))
                adUnitId = BuildConfig.ADMOB_BANNER_ID
                loadAd(AdRequest.Builder().build())
            }
        },
        onRelease = { it.destroy() },
    )
}
