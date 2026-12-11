package com.tunemind.app.domain.network

import android.content.Context
import com.tunemind.app.BuildConfig
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.ui.components.TuneMindNetworkState
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Shared OkHttp client factory with:
 * - Single shared ConnectionPool (reuses TLS sockets across API & Coil image calls)
 * - Adaptive per-request timeouts based on live NetworkQualityTier (2G/3G vs 4G vs Wi-Fi)
 * - Short-lived Bearer JWT authentication & single-flight silent refresh on 401
 */
object TuneMindAuthOkHttp {

    private val refreshLock = Any()
    private val sharedConnectionPool = ConnectionPool(6, 3, TimeUnit.MINUTES)

    @Volatile
    private var sharedClient: OkHttpClient? = null

    @Volatile
    private var sharedImageClient: OkHttpClient? = null

    fun getAuthenticatedClient(context: Context): OkHttpClient {
        sharedClient?.let { return it }
        return synchronized(this) {
            sharedClient ?: buildClient(context.applicationContext).also { sharedClient = it }
        }
    }

    /**
     * Lightweight, connection-pooled OkHttpClient for Coil artwork fetches that adapts timeouts
     * automatically to 2G/3G vs Wi-Fi and shares TLS connections cleanly.
     */
    fun getLightweightImageClient(context: Context): OkHttpClient {
        sharedImageClient?.let { return it }
        return synchronized(this) {
            sharedImageClient ?: OkHttpClient.Builder()
                .connectionPool(sharedConnectionPool)
                .retryOnConnectionFailure(true)
                .addInterceptor { chain ->
                    val connectMs = TuneMindNetworkState.recommendedConnectTimeoutMs()
                    val readMs = (TuneMindNetworkState.recommendedReadTimeoutMs() / 2).coerceAtLeast(6_000)
                    chain
                        .withConnectTimeout(connectMs, TimeUnit.MILLISECONDS)
                        .withReadTimeout(readMs, TimeUnit.MILLISECONDS)
                        .proceed(chain.request())
                }
                .build()
                .also { sharedImageClient = it }
        }
    }

    private fun buildClient(appContext: Context): OkHttpClient {
        val adaptiveNetworkInterceptor = Interceptor { chain ->
            val connectMs = TuneMindNetworkState.recommendedConnectTimeoutMs()
            val readMs = TuneMindNetworkState.recommendedReadTimeoutMs()
            val tierName = TuneMindNetworkState.qualityTier.value.name.lowercase()
            val req = chain.request().newBuilder()
                .header("X-Network-Tier", tierName)
                .build()
            chain
                .withConnectTimeout(connectMs, TimeUnit.MILLISECONDS)
                .withReadTimeout(readMs, TimeUnit.MILLISECONDS)
                .proceed(req)
        }

        val authInterceptor = Interceptor { chain ->
            val original = chain.request()
            val token = TuneMindAuthSessionManager
                .getInstance(appContext)
                .getAccessToken()
                .trim()

            val builder = original.newBuilder()
                .header("X-App-Version", BuildConfig.VERSION_NAME)

            if (token.isNotBlank() && original.header("Authorization").isNullOrBlank()) {
                builder.header("Authorization", "Bearer $token")
            }
            chain.proceed(builder.build())
        }

        val tokenAuthenticator = Authenticator { _: Route?, response: Response ->
            if (responseCount(response) >= 2) {
                return@Authenticator null
            }

            val sentAuth = response.request.header("Authorization").orEmpty()
            val sentToken = sentAuth.removePrefix("Bearer ").trim()

            synchronized(refreshLock) {
                val mgr = TuneMindAuthSessionManager.getInstance(appContext)
                val latestInMemory = mgr.getAccessToken().trim()
                val freshToken = if (latestInMemory.isNotBlank() && latestInMemory != sentToken) {
                    latestInMemory
                } else {
                    runBlocking { mgr.ensureFreshAccessToken() }.trim()
                }

                if (freshToken.isBlank() || freshToken == sentToken) {
                    return@Authenticator null
                }

                response.request.newBuilder()
                    .header("Authorization", "Bearer $freshToken")
                    .build()
            }
        }

        val httpCache = runCatching {
            Cache(File(appContext.cacheDir, "tunemind_http_cache"), 10L * 1024 * 1024)
        }.getOrNull()

        return OkHttpClient.Builder()
            .connectionPool(sharedConnectionPool)
            .apply { if (httpCache != null) cache(httpCache) }
            .retryOnConnectionFailure(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .addInterceptor(adaptiveNetworkInterceptor)
            .addInterceptor(authInterceptor)
            .authenticator(tokenAuthenticator)
            .build()
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }
}
