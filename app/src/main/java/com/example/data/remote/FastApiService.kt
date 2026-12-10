package com.example.data.remote

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.UUID
import java.util.concurrent.TimeUnit

interface FastApiService {
    @GET("health")
    suspend fun health(): HealthDto

    @GET("api/v1/market/status")
    suspend fun marketStatus(): MarketStatusDto

    @GET("api/v1/market/candles")
    suspend fun getCandles(
        @Query("symbol") symbol: String,
        @Query("timeframe") timeframe: String,
        @Query("count") count: Int = 120,
    ): List<CandleDto>

    @GET("api/v1/assets/otc-scanner")
    suspend fun scanOtcAssets(
        @Query("timeframe") timeframe: String = "1m",
        @Query("scan_all_tf") scanAllTf: Boolean = false,
        @Query("otc_only") otcOnly: Boolean = true,
    ): OtcScanReportDto

    @GET("api/v1/assets/recommended")
    suspend fun getRecommendedAssets(@Query("timeframe") timeframe: String = "1m"): List<AssetRecommendationDto>

    @POST("api/v1/analysis/run")
    suspend fun runAnalysis(@Body request: AnalysisRequestDto): IndicatorSnapshotDto

    @POST("api/v1/signals/generate")
    suspend fun generateSignal(@Body request: AnalysisRequestDto): SignalDto

    @GET("api/v1/signals/latest")
    suspend fun latestSignals(): List<SignalDto>

    @GET("api/v1/strategies")
    suspend fun listStrategies(): List<StrategyInfoDto>

    @POST("api/v1/strategies/{strategyId}/toggle")
    suspend fun toggleStrategy(
        @Path("strategyId") strategyId: String,
        @Body request: StrategyToggleRequestDto,
    ): StrategyInfoDto

    @GET("api/v1/risk/status")
    suspend fun riskStatus(@Query("account_mode") accountMode: String): RiskStatusDto

    @PUT("api/v1/risk/config")
    suspend fun updateRiskConfig(@Body config: RiskConfigDto): RiskConfigDto

    @POST("api/v1/risk/emergency-stop")
    suspend fun emergencyStop(@Body request: EmergencyStopRequestDto): RiskConfigDto

    @POST("api/v1/backtest/run")
    suspend fun runBacktest(@Body request: BacktestRequestDto): BacktestResultDto

    @POST("api/v1/trading/simulation")
    suspend fun executeSimulation(@Body request: TradeAuthorizeRequestDto): OrderRecordDto

    @POST("api/v1/trading/authorize")
    suspend fun authorizeTrade(@Body request: TradeAuthorizeRequestDto): OrderRecordDto

    @GET("api/v1/trading/orders")
    suspend fun listOrders(@Query("account_mode") accountMode: String? = null): List<OrderRecordDto>

    @POST("api/v1/trading/orders/{orderId}/reconcile")
    suspend fun reconcileOrder(@Path("orderId") orderId: String): OrderRecordDto

    @GET("api/v1/trading/performance")
    suspend fun getPerformance(@Query("account_mode") accountMode: String): PerformanceSummaryDto

    @GET("api/v1/ml/status")
    suspend fun getMlStatus(): MLModelStatusDto

    @POST("api/v1/ml/train")
    suspend fun trainMlModel(
        @Query("symbol") symbol: String,
        @Query("timeframe") timeframe: String,
    ): MLModelStatusDto

    @POST("api/v1/ml/rollback")
    suspend fun rollbackMlModel(): MLModelStatusDto

    @GET("api/v1/broker/session")
    suspend fun getBrokerSession(): BrokerSessionResponseDto

    @POST("api/v1/broker/login")
    suspend fun loginBroker(@Body request: BrokerLoginRequestDto): BrokerSessionResponseDto

    @POST("api/v1/broker/2fa")
    suspend fun verifyBroker2Fa(@Body request: Broker2FARequestDto): BrokerSessionResponseDto

    @POST("api/v1/broker/restore")
    suspend fun restoreBrokerSession(@Body request: BrokerSessionRestoreRequestDto): BrokerSessionResponseDto

    @POST("api/v1/broker/logout")
    suspend fun logoutBroker(): BrokerSessionResponseDto
}

class FastApiClientFactory {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val wsOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(15, TimeUnit.SECONDS)
            .build()
    }

    fun buildService(baseUrl: String, bearerToken: String): FastApiService {
        val normalizedUrl = normalizeHttpBaseUrl(baseUrl)
        val client = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val reqBuilder = chain.request().newBuilder()
                    .header("X-Request-ID", "and-${UUID.randomUUID().toString().take(8)}")
                if (bearerToken.isNotBlank()) {
                    reqBuilder.header("Authorization", "Bearer $bearerToken")
                }
                chain.proceed(reqBuilder.build())
            }
            .build()

        return Retrofit.Builder()
            .baseUrl(normalizedUrl)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(FastApiService::class.java)
    }

    fun openWebSocket(
        baseUrl: String,
        path: String,
        bearerToken: String,
        onMessage: (String) -> Unit,
        onStatusChanged: (Boolean, String?) -> Unit,
    ): WebSocket {
        val wsBase = normalizeHttpBaseUrl(baseUrl)
            .trimEnd('/')
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        val reqBuilder = Request.Builder().url("$wsBase$path")
        if (bearerToken.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $bearerToken")
        }
        return wsOkHttpClient.newWebSocket(reqBuilder.build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                onStatusChanged(true, null)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                onMessage(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                onStatusChanged(false, t.message ?: "WebSocket connection failed")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                onStatusChanged(false, reason.ifBlank { null })
            }
        })
    }

    companion object {
        fun normalizeHttpBaseUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            require(trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
                "Server URL must start with https:// or http://"
            }
            return if (trimmed.endsWith("/")) trimmed else "$trimmed/"
        }
    }
}
