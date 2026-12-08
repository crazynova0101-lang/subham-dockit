package com.dockit.app.monetize

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.dockit.app.BuildConfig
import com.dockit.app.core.Prefs

/**
 * "DocKit Pro": one-time Google Play purchase (product id [BuildConfig.PRO_PRODUCT_ID]) that removes all ads.
 * Works only in the Play Store build; elsewhere [available] stays false.
 */
object Pro {
    private const val TAG = "Pro"

    var isPro by mutableStateOf(false)
        private set
    var price by mutableStateOf<String?>(null)
        private set
    var available by mutableStateOf(false)
        private set

    private lateinit var prefs: Prefs
    private var client: BillingClient? = null
    private var details: ProductDetails? = null

    fun init(context: Context) {
        prefs = Prefs(context)
        isPro = prefs.isPro
        client = BillingClient.newBuilder(context.applicationContext)
            .setListener { result, purchases ->
                if (result.responseCode == BillingClient.BillingResponseCode.OK) purchases?.forEach(::handle)
            }
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .build()
        connect()
    }

    private fun connect() {
        val c = client ?: return
        runCatching {
            c.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                        Log.i(TAG, "billing unavailable: ${result.debugMessage}")
                        return
                    }
                    available = true
                    queryProduct()
                    restore()
                }

                override fun onBillingServiceDisconnected() { available = false }
            })
        }.onFailure { Log.w(TAG, "billing", it) }
    }

    private fun queryProduct() {
        val c = client ?: return
        val params = QueryProductDetailsParams.newBuilder().setProductList(
            listOf(
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(BuildConfig.PRO_PRODUCT_ID)
                    .setProductType(BillingClient.ProductType.INAPP)
                    .build()
            )
        ).build()
        c.queryProductDetailsAsync(params) { result, response ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                details = response.productDetailsList.firstOrNull()
                @Suppress("DEPRECATION")
                price = details?.oneTimePurchaseOfferDetails?.formattedPrice
            }
        }
    }

    /** Re-checks purchases with Google Play (also after reinstall / on a new phone). */
    fun restore() {
        val c = client ?: return
        if (!available) { connect(); return }
        c.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        ) { result, purchases ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) return@queryPurchasesAsync
            val owned = purchases.any { BuildConfig.PRO_PRODUCT_ID in it.products && it.purchaseState == Purchase.PurchaseState.PURCHASED }
            updatePro(owned)
            purchases.forEach(::handle)
        }
    }

    /** Opens Google Play's purchase sheet. Returns false if the product isn't available. */
    fun buy(activity: Activity): Boolean {
        val c = client ?: return false
        val d = details ?: return false
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(
            listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).build())
        ).build()
        return c.launchBillingFlow(activity, params).responseCode == BillingClient.BillingResponseCode.OK
    }

    private fun handle(p: Purchase) {
        if (BuildConfig.PRO_PRODUCT_ID !in p.products || p.purchaseState != Purchase.PurchaseState.PURCHASED) return
        updatePro(true)
        if (!p.isAcknowledged) {
            client?.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { r ->
                Log.i(TAG, "acknowledge: ${r.responseCode}")
            }
        }
    }

    private fun updatePro(value: Boolean) {
        isPro = value
        prefs.isPro = value
    }
}
