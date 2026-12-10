package com.example.data.remote

import android.util.Base64
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class GithubContentMetadataDto(
    val sha: String? = null,
    val name: String? = null,
    val path: String? = null,
    @Json(name = "html_url") val htmlUrl: String? = null,
)

@JsonClass(generateAdapter = true)
data class GithubCommitContentRequest(
    val message: String,
    val content: String,
    val branch: String,
    val sha: String? = null,
)

@JsonClass(generateAdapter = true)
data class GithubCommitResponseDto(
    val content: GithubContentMetadataDto? = null,
)

interface GitHubRestApi {
    @GET("repos/{owner}/{repo}/contents/{path}")
    suspend fun getFile(
        @Header("Authorization") auth: String,
        @Header("Accept") accept: String = "application/vnd.github+json",
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("path", encoded = true) path: String,
        @Query("ref") branch: String,
    ): GithubContentMetadataDto

    @PUT("repos/{owner}/{repo}/contents/{path}")
    suspend fun putFile(
        @Header("Authorization") auth: String,
        @Header("Accept") accept: String = "application/vnd.github+json",
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("path", encoded = true) path: String,
        @Body request: GithubCommitContentRequest,
    ): GithubCommitResponseDto
}

class GitHubClient {
    private val api: GitHubRestApi by lazy {
        val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
        Retrofit.Builder()
            .baseUrl("https://api.github.com/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(GitHubRestApi::class.java)
    }

    suspend fun upsertFile(
        pat: String,
        owner: String,
        repo: String,
        branch: String,
        repoPath: String,
        commitMessage: String,
        rawContent: String,
    ): Result<String> {
        val cleanOwner = owner.trim()
        val cleanRepo = repo.trim()
        val cleanPath = repoPath.trim().trimStart('/')
        if (pat.isBlank() || cleanOwner.isBlank() || cleanRepo.isBlank()) {
            return Result.failure(IllegalStateException("กรุณากรอก GitHub PAT, Owner และ Repository ให้ครบ"))
        }
        if (cleanPath.contains("..") || cleanPath.isBlank()) {
            return Result.failure(IllegalArgumentException("Invalid GitHub repository file path"))
        }

        val authHeader = "Bearer ${pat.trim()}"
        val targetBranch = branch.trim().ifBlank { "main" }

        return try {
            val existingSha = try {
                api.getFile(authHeader, owner = cleanOwner, repo = cleanRepo, path = cleanPath, branch = targetBranch).sha
            } catch (http: HttpException) {
                if (http.code() == 404) null else throw http
            }

            val encoded = Base64.encodeToString(rawContent.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
            val response = api.putFile(
                auth = authHeader,
                owner = cleanOwner,
                repo = cleanRepo,
                path = cleanPath,
                request = GithubCommitContentRequest(
                    message = commitMessage,
                    content = encoded,
                    branch = targetBranch,
                    sha = existingSha,
                ),
            )
            val url = response.content?.htmlUrl ?: "https://github.com/$cleanOwner/$cleanRepo/blob/$targetBranch/$cleanPath"
            Result.success(url)
        } catch (t: Throwable) {
            Result.failure(IllegalStateException(t.message ?: "GitHub upload failed"))
        }
    }
}
