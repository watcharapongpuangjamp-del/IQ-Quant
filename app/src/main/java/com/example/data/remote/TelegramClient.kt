package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.Path
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class TelegramMessageRequest(
    @Json(name = "chat_id") val chatId: String,
    val text: String,
    @Json(name = "parse_mode") val parseMode: String = "HTML",
    @Json(name = "disable_web_page_preview") val disablePreview: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class TelegramSendResponse(
    val ok: Boolean = false,
    val description: String? = null,
)

interface TelegramBotApi {
    @POST("bot{token}/sendMessage")
    suspend fun sendMessage(
        @Path("token") botToken: String,
        @Body body: TelegramMessageRequest,
    ): TelegramSendResponse
}

class TelegramClient {
    private val api: TelegramBotApi by lazy {
        val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
        Retrofit.Builder()
            .baseUrl("https://api.telegram.org/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(TelegramBotApi::class.java)
    }

    suspend fun sendAlert(botToken: String, chatId: String, text: String): Result<String> {
        if (botToken.isBlank() || chatId.isBlank()) {
            return Result.failure(IllegalStateException("Telegram Bot Token or Chat ID is missing"))
        }
        return try {
            val res = api.sendMessage(
                botToken = botToken.trim(),
                body = TelegramMessageRequest(chatId = chatId.trim(), text = text),
            )
            if (res.ok) {
                Result.success("ส่งแจ้งเตือน Telegram สำเร็จ")
            } else {
                Result.failure(IllegalStateException(res.description ?: "Telegram API rejected request"))
            }
        } catch (t: Throwable) {
            Result.failure(IllegalStateException(t.message ?: "Telegram network error"))
        }
    }
}
