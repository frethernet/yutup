package dev.yutup.app.proxy

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object DohResolver {

    private const val TAG = "DohResolver"

private val DOH_ENDPOINTS = listOf(
        "https://dns.google/resolve",            
        "https://cloudflare-dns.com/dns-query",  
        "https://1.1.1.1/dns-query",             
        "https://dns.quad9.net:5053/dns-query",  
        "https://dns.adguard-dns.com/dns-query"  
    )
    private const val TIMEOUT_SEC = 3L
    private const val CACHE_TTL_MS = 5 * 60 * 1000L
    private const val ENDPOINT_HEALTH_TTL_MS = 15 * 60 * 1000L  

    @Volatile
    var enabled: Boolean = true

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_SEC, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SEC, TimeUnit.SECONDS)
            .writeTimeout(TIMEOUT_SEC, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private data class CacheEntry(val ip: String, val expiresAt: Long)

private val cache = ConcurrentHashMap<String, CacheEntry>()

@Volatile
    private var currentEndpoint: String? = null
    @Volatile
    private var currentEndpointExpiresAt: Long = 0L

@JvmStatic
    fun resolveSync(host: String, sockType: Int): String? {
        if (!enabled) return null
        if (host.isEmpty()) return null

if (looksLikeIp(host)) return host

        val now = System.currentTimeMillis()
        val cacheKey = "$sockType:$host"
        cache[cacheKey]?.let { entry ->
            if (entry.expiresAt > now) {
                return entry.ip
            }
        }

        return try {
            val ip = doRequest(host) ?: return null
            cache[cacheKey] = CacheEntry(ip, now + CACHE_TTL_MS)
            Log.i(TAG, "DoH resolved $host -> $ip (cached ${CACHE_TTL_MS / 1000}s)")
            ip
        } catch (t: SocketTimeoutException) {
            Log.w(TAG, "DoH timeout for $host")
            null
        } catch (t: Throwable) {
            Log.w(TAG, "DoH failed for $host: ${t.javaClass.simpleName}: ${t.message}")
            null
        }
    }

private fun endpointsForRequest(): List<String> {
        val now = System.currentTimeMillis()
        val cached = currentEndpoint
        if (cached != null && currentEndpointExpiresAt > now) {
            
            return listOf(cached) + DOH_ENDPOINTS.filter { it != cached }
        }
        return DOH_ENDPOINTS
    }

    private fun doRequest(host: String): String? {
        for (endpoint in endpointsForRequest()) {
            try {
                val ip = doRequestVia(endpoint, host)
                if (ip != null) {
                    
                    if (currentEndpoint != endpoint) {
                        Log.i(TAG, "DoH endpoint switched to $endpoint")
                        currentEndpoint = endpoint
                    }
                    currentEndpointExpiresAt = System.currentTimeMillis() + ENDPOINT_HEALTH_TTL_MS
                    return ip
                }
            } catch (t: Throwable) {
                
                Log.w(TAG, "DoH endpoint $endpoint failed: ${t.javaClass.simpleName}: ${t.message}")
                if (currentEndpoint == endpoint) {
                    
                    currentEndpoint = null
                }
            }
        }
        return null
    }

    private fun doRequestVia(endpoint: String, host: String): String? {
        val url = "$endpoint?name=${host}&type=A"
        val request = Request.Builder()
            .url(url)
            .header("accept", "application/dns-json")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw RuntimeException("HTTP ${response.code}")
            }
            val body = response.body?.string()
                ?: throw RuntimeException("empty body")
            val json = JSONObject(body)

            val status = json.optInt("Status", -1)
            if (status != 0) return null  

            val answers = json.optJSONArray("Answer") ?: return null
            for (i in 0 until answers.length()) {
                val a = answers.getJSONObject(i)
                if (a.optInt("type") == 1) {
                    val ip = a.optString("data").orEmpty()
                    if (ip.isNotEmpty()) return ip
                }
            }
            return null
        }
    }

    private fun looksLikeIp(host: String): Boolean {
        
        if (host.contains(':')) return true  
        if (host.isEmpty()) return false
        for (ch in host) {
            if (!ch.isDigit() && ch != '.') return false
        }
        return true
    }

    fun clearCache() {
        cache.clear()
    }
}
