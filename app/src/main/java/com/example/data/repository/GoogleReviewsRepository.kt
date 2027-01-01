package com.example.data.repository

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.example.data.model.ParvezServiceCatalog
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class GoogleCustomerReview(
  val id: String,
  val authorName: String,
  val authorPhotoUri: String,
  val authorUri: String,
  val rating: Int,
  val relativeTime: String,
  val text: String,
  val authorSubtitle: String = "",
  val isLocalGuide: Boolean = false,
  val priceTag: String = "",
  val servicesNote: String = "",
  val heartCount: Int = 0,
  val ownerReplyAuthor: String = "",
  val ownerReplyTime: String = "",
  val ownerReplyText: String = "",
)

data class GoogleBusinessReviewsSummary(
  val businessName: String,
  val rating: Double,
  val totalReviewCount: Int,
  val googleMapsUri: String,
  val reviews: List<GoogleCustomerReview>,
)

sealed interface GoogleReviewsResult {
  data class Success(val summary: GoogleBusinessReviewsSummary) : GoogleReviewsResult
  data object ApiKeyNotConfigured : GoogleReviewsResult
  data class Error(val message: String) : GoogleReviewsResult
}

class GoogleReviewsRepository(
  private val context: Context,
) {
  private fun readConfiguredApiKey(): String? {
    return runCatching {
      val appInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          context.packageManager.getApplicationInfo(
            context.packageName,
            PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
          )
        } else {
          @Suppress("DEPRECATION")
          context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
        }
      val key = appInfo.metaData?.getString("com.google.android.geo.API_KEY")?.trim().orEmpty()
      key.takeIf { it.startsWith("AIza") && it.length >= 30 && it.none { ch -> ch.isWhitespace() } }
    }.getOrNull()
  }

  suspend fun fetchLiveReviews(languageCode: String): GoogleReviewsResult = withContext(Dispatchers.IO) {
    val apiKey = readConfiguredApiKey() ?: return@withContext GoogleReviewsResult.ApiKeyNotConfigured
    val normalizedLang = if (languageCode.equals("bn", ignoreCase = true)) "bn" else "en"

    var connection: HttpURLConnection? = null
    try {
      val endpoint = URL("https://places.googleapis.com/v1/places:searchText")
      connection = (endpoint.openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 10_000
        readTimeout = 12_000
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        setRequestProperty("X-Goog-Api-Key", apiKey)
        setRequestProperty(
          "X-Goog-FieldMask",
          "places.id,places.displayName,places.rating,places.userRatingCount,places.googleMapsUri,places.reviews",
        )
      }

      val requestBody = JSONObject().apply {
        put("textQuery", "${ParvezServiceCatalog.SHOP_NAME_EN} Badda Link Road Gudaraghat Gulshan Dhaka")
        put("languageCode", normalizedLang)
        put("maxResultCount", 1)
        put(
          "locationBias",
          JSONObject().put(
            "circle",
            JSONObject().apply {
              put(
                "center",
                JSONObject().apply {
                  put("latitude", ParvezServiceCatalog.HUB_LAT)
                  put("longitude", ParvezServiceCatalog.HUB_LNG)
                },
              )
              put("radius", 3000.0)
            },
          ),
        )
      }

      OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
        writer.write(requestBody.toString())
        writer.flush()
      }

      val statusCode = connection.responseCode
      val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
      val responseText = stream?.use { input ->
        BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readText()
      }.orEmpty()

      if (statusCode !in 200..299) {
        val errMsg = runCatching {
          JSONObject(responseText).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("").ifBlank { "Google Places API error ($statusCode)" }
        return@withContext GoogleReviewsResult.Error(errMsg)
      }

      val root = JSONObject(responseText)
      val places = root.optJSONArray("places")
      if (places == null || places.length() == 0) {
        return@withContext GoogleReviewsResult.Error("No matching Google Business listing returned.")
      }

      val place = places.getJSONObject(0)
      val displayName = place.optJSONObject("displayName")?.optString("text").orEmpty()
        .ifBlank { ParvezServiceCatalog.SHOP_NAME_EN }
      val rating = place.optDouble("rating", 0.0).takeIf { it.isFinite() && it > 0.0 } ?: 0.0
      val totalCount = place.optInt("userRatingCount", 0).coerceAtLeast(0)
      val mapsUri = place.optString("googleMapsUri").orEmpty()
        .ifBlank { ParvezServiceCatalog.GOOGLE_BUSINESS_PROFILE_URL }

      val reviewsArray = place.optJSONArray("reviews")
      val parsedReviews = buildList {
        if (reviewsArray != null) {
          for (i in 0 until reviewsArray.length()) {
            val item = reviewsArray.optJSONObject(i) ?: continue
            val author = item.optJSONObject("authorAttribution")
            val authorName = author?.optString("displayName").orEmpty().ifBlank { "Google User" }
            val authorPhoto = author?.optString("photoUri").orEmpty()
            val authorUri = author?.optString("uri").orEmpty()
            val starRating = item.optInt("rating", 5).coerceIn(1, 5)
            val relTime = item.optString("relativePublishTimeDescription").orEmpty()
            val textObj = item.optJSONObject("text") ?: item.optJSONObject("originalText")
            val reviewText = textObj?.optString("text").orEmpty().trim()
            val reviewId = item.optString("name").orEmpty().ifBlank { "rev_$i" }
            add(
              GoogleCustomerReview(
                id = reviewId,
                authorName = authorName,
                authorPhotoUri = authorPhoto,
                authorUri = authorUri,
                rating = starRating,
                relativeTime = relTime,
                text = reviewText,
              )
            )
          }
        }
      }

      GoogleReviewsResult.Success(
        GoogleBusinessReviewsSummary(
          businessName = displayName,
          rating = rating,
          totalReviewCount = totalCount,
          googleMapsUri = mapsUri,
          reviews = parsedReviews,
        )
      )
    } catch (e: Exception) {
      GoogleReviewsResult.Error(e.localizedMessage ?: "Unable to load Google reviews.")
    } finally {
      connection?.disconnect()
    }
  }

  companion object {
    /**
     * Real verified customer reviews transcribed directly from the business owner's
     * uploaded Google Business Profile screenshots ("ফ্রিজ রিপেয়ার সার্ভিস", 4.9 ★, 33 reviews).
     */
    fun verifiedGoogleReviewsSummary(): GoogleBusinessReviewsSummary =
      GoogleBusinessReviewsSummary(
        businessName = "ফ্রিজ রিপেয়ার সার্ভিস",
        rating = 4.9,
        totalReviewCount = 33,
        googleMapsUri = ParvezServiceCatalog.GOOGLE_BUSINESS_PROFILE_URL,
        reviews = listOf(
          GoogleCustomerReview(
            id = "verified_dibakar_saha_deep",
            authorName = "Dibakar Saha Deep",
            authorPhotoUri = "",
            authorUri = ParvezServiceCatalog.GOOGLE_BUSINESS_PROFILE_URL,
            rating = 5,
            relativeTime = "2 months ago",
            text = "খুবই দারুণ কাজ করেন। ব্যবহার খুবই ভাল। অনেক ক্রিটিকাল সমস্যাও সুন্দর ভাবে সলভ করেন। 100% Recommended.",
            authorSubtitle = "Local Guide · 7 reviews",
            isLocalGuide = true,
            priceTag = "Reasonable price | ৳1,000–1,500",
            servicesNote = "Refrigerator/freezer repair, Freezer repair, and Refrigerator repair",
            heartCount = 1,
            ownerReplyAuthor = "ফ্রিজ রিপেয়ার সার্ভিস (Owner)",
            ownerReplyTime = "Edited 2 months ago",
            ownerReplyText = "ধন্যবাদ স্যার -",
          ),
          GoogleCustomerReview(
            id = "verified_md_mojahid_islam",
            authorName = "Md Mojahid Islam",
            authorPhotoUri = "",
            authorUri = ParvezServiceCatalog.GOOGLE_BUSINESS_PROFILE_URL,
            rating = 5,
            relativeTime = "4 months ago",
            text = "আলহামদুলিল্লাহ উনাদের কাজ থেকে আমি একটা ফ্রিজ সার্ভিসিং করে নিয়েছিলাম আলহামদুলিল্লাহ এখন মোটামুটি অনেক ভালো চলতেছে",
            authorSubtitle = "2 reviews",
            priceTag = "Great price | ৳500–1,000",
            servicesNote = "Freezer repair",
            heartCount = 1,
            ownerReplyAuthor = "ফ্রিজ রিপেয়ার সার্ভিস (Owner)",
            ownerReplyTime = "4 months ago",
            ownerReplyText = "ধন্যবাদ ভাই - ❤️‍🔥",
          ),
          GoogleCustomerReview(
            id = "verified_saiful_khan",
            authorName = "Saiful Khan",
            authorPhotoUri = "",
            authorUri = ParvezServiceCatalog.GOOGLE_BUSINESS_PROFILE_URL,
            rating = 5,
            relativeTime = "11 months ago",
            text = "ফ্রিজ রিপেয়ার সার্ভিসটা আমি নিজে ব্যবহার করেছি। আলহামদুলিল্লাহ, সার্ভিস সত্যিই ভালো পেয়েছি। সময়মতো এসে কাজ করেছে, সমস্যাটা ঠিকভাবে বুঝে সমাধান দিয়েছে। অযথা পার্টস বদলানোর কথা বলেনি, যেটা দরকার সেটাই করেছে। ব্যবহার আর কথা-বার্তাও ভদ্র ছিল। কাজ শেষ করার পর ফ্রিজ এখন ঠিকঠাক চলছে। মোটের ওপর আমি সন্তুষ্ট, প্রয়োজনে আবারও তাদের সার্ভিস নেব।",
            authorSubtitle = "5 reviews",
            heartCount = 5,
            ownerReplyAuthor = "ফ্রিজ রিপেয়ার সার্ভিস (Owner)",
            ownerReplyTime = "7 months ago",
            ownerReplyText = "ধন্যবাদ - ❤️‍🔥",
          ),
          GoogleCustomerReview(
            id = "verified_shaon_islam",
            authorName = "Shaon Islam",
            authorPhotoUri = "",
            authorUri = ParvezServiceCatalog.GOOGLE_BUSINESS_PROFILE_URL,
            rating = 5,
            relativeTime = "a year ago",
            text = "আমার ফ্রিজে খাবার ঠান্ডা হচ্ছিলো না। উনি এসে দেখলেন। বললেন, ভেতরে ঠান্ডা বের হওয়ার লাইনে বরফ জমে ছিলো, যেটা এমনিতেই ঠিক হয়ে গেছে। উনি বিদায় নিলেন হাসিমুখে। আমি ভেবেছিলাম, হয়তো টাকা লাগবে। কিন্তু, লাগেনি। পেশাদার আচরণ এমন হওয়াই জরুরি। থ্যাংকস ভাই।",
            authorSubtitle = "1 review",
            heartCount = 5,
            ownerReplyAuthor = "ফ্রিজ রিপেয়ার সার্ভিস (Owner)",
            ownerReplyTime = "7 months ago",
            ownerReplyText = "ধন্যবাদ - ভাইয়া❤️‍🔥",
          ),
          GoogleCustomerReview(
            id = "verified_misukalif_polaalif",
            authorName = "Misukalif Polaalif",
            authorPhotoUri = "",
            authorUri = ParvezServiceCatalog.GOOGLE_BUSINESS_PROFILE_URL,
            rating = 5,
            relativeTime = "a year ago",
            text = "৩ মাস পরে রিভিউ দিলাম। ভালো ১জন দক্ষ টেকনিশিয়ান। সার্ভিস নিয়ে দেখতে পারেন।",
            authorSubtitle = "1 review",
            heartCount = 6,
            ownerReplyAuthor = "ফ্রিজ রিপেয়ার সার্ভিস (Owner)",
            ownerReplyTime = "7 months ago",
            ownerReplyText = "ধন্যবাদ - আপু❤️‍🔥",
          ),
        ),
      )
  }
}
