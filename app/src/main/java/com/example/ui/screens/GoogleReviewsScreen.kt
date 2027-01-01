package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.ParvezServiceCatalog
import com.example.data.repository.GoogleBusinessReviewsSummary
import com.example.data.repository.GoogleCustomerReview
import com.example.data.repository.GoogleReviewsRepository
import com.example.data.repository.GoogleReviewsResult
import com.example.ui.components.LanguageTogglePill
import com.example.ui.components.openGoogleBusinessProfile
import com.example.ui.components.openGoogleReview
import com.example.ui.i18n.AppLanguage
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.FrostCobalt
import com.example.ui.theme.GlacierTeal
import com.example.ui.theme.PureSurface
import com.example.ui.theme.WarningContainer
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun GoogleReviewsScreen(
  language: AppLanguage,
  strings: AppStrings,
  onToggleLanguage: () -> Unit,
  onNavigateBack: () -> Unit,
) {
  val context = LocalContext.current
  val repository = remember(context) { GoogleReviewsRepository(context.applicationContext) }
  val verifiedDefault = remember { GoogleReviewsRepository.verifiedGoogleReviewsSummary() }

  var summary by remember { mutableStateOf(verifiedDefault) }
  var refreshNonce by remember { mutableIntStateOf(0) }
  var selectedReview by remember { mutableStateOf<GoogleCustomerReview?>(null) }

  // Silently upgrade with live Places API data only if MAPS_API_KEY is configured and succeeds.
  LaunchedEffect(language, refreshNonce) {
    val langCode = if (language == AppLanguage.BN) "bn" else "en"
    val fetched = runCatching { repository.fetchLiveReviews(langCode) }.getOrNull()
    if (fetched is GoogleReviewsResult.Success && fetched.summary.reviews.isNotEmpty()) {
      summary = fetched.summary
    } else {
      summary = verifiedDefault
    }
  }

  val targetProfileUrl = summary.googleMapsUri.takeIf { it.isNotBlank() }
    ?: ParvezServiceCatalog.GOOGLE_BUSINESS_PROFILE_URL
  val reviews = summary.reviews

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.background)
      .windowInsetsPadding(WindowInsets.safeDrawing),
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .widthIn(max = 720.dp)
        .align(Alignment.TopCenter),
    ) {
      // Top Header Bar
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.weight(1f),
        ) {
          IconButton(
            onClick = onNavigateBack,
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .testTag("google_reviews_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.ArrowBack,
              contentDescription = strings.backBtn,
              tint = MaterialTheme.colorScheme.onBackground,
            )
          }
          Spacer(modifier = Modifier.width(4.dp))
          Text(
            text = strings.googleReviewsScreenTitle,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(
            onClick = { refreshNonce += 1 },
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .testTag("google_reviews_refresh_button"),
          ) {
            Icon(
              imageVector = Icons.Filled.Refresh,
              contentDescription = strings.googleReviewsRefreshDesc,
              tint = MaterialTheme.colorScheme.primary,
            )
          }
          LanguageTogglePill(language = language, onToggle = onToggleLanguage)
        }
      }

      LazyColumn(
        modifier = Modifier
          .fillMaxSize()
          .testTag("google_reviews_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        // 1. Gradient Hero Banner Card
        item {
          ReviewsHeroSummaryCard(
            language = language,
            strings = strings,
            summary = summary,
            onWriteReview = { openGoogleReview(context) },
            onOpenGoogleMaps = { openGoogleBusinessProfile(context, targetProfileUrl) },
          )
        }

        // 2. Dark Google Maps-style Horizontal Carousel Showcase
        item {
          GoogleMapsStyleShowcaseCard(
            summary = summary,
            strings = strings,
            onReviewTap = { selectedReview = it },
            onSeeAllReviews = { openGoogleBusinessProfile(context, targetProfileUrl) },
          )
        }

        // 3. Serial Full Reviews Heading
        item {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(top = 4.dp, start = 2.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = strings.googleReviewsSerialHeading,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onBackground,
            )
            Surface(
              shape = RoundedCornerShape(50),
              color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            ) {
              Text(
                text = "${reviews.size} / ${summary.totalReviewCount}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
              )
            }
          }
        }

        // 4. Serial Detailed Review Cards
        itemsIndexed(reviews, key = { _, item -> item.id }) { index, review ->
          FullGoogleReviewCard(
            review = review,
            index = index,
            strings = strings,
            onClick = { selectedReview = review },
          )
        }

        // 5. Footer Live / Future Reviews Option Card
        item {
          FutureReviewsFooterCard(
            totalCount = summary.totalReviewCount,
            strings = strings,
            onSeeAllReviews = { openGoogleBusinessProfile(context, targetProfileUrl) },
            onWriteReview = { openGoogleReview(context) },
          )
        }
      }
    }

    selectedReview?.let { activeReview ->
      val activeIndex = reviews.indexOfFirst { it.id == activeReview.id }.coerceAtLeast(0)
      ReviewDetailDialog(
        review = activeReview,
        index = activeIndex,
        total = reviews.size,
        strings = strings,
        onDismiss = { selectedReview = null },
        onPrevious = if (activeIndex > 0) {
          { selectedReview = reviews[activeIndex - 1] }
        } else null,
        onNext = if (activeIndex < reviews.lastIndex) {
          { selectedReview = reviews[activeIndex + 1] }
        } else null,
        onOpenGoogleMaps = {
          selectedReview = null
          openGoogleBusinessProfile(context, targetProfileUrl)
        },
      )
    }
  }
}

@Composable
private fun ReviewsHeroSummaryCard(
  language: AppLanguage,
  strings: AppStrings,
  summary: GoogleBusinessReviewsSummary,
  onWriteReview: () -> Unit,
  onOpenGoogleMaps: () -> Unit,
) {
  val shopName =
    if (language == AppLanguage.BN) {
      ParvezServiceCatalog.SHOP_NAME_BN
    } else {
      ParvezServiceCatalog.SHOP_NAME_EN
    }
  val address =
    if (language == AppLanguage.BN) {
      ParvezServiceCatalog.SHOP_ADDRESS_BN
    } else {
      ParvezServiceCatalog.SHOP_ADDRESS_EN
    }

  Card(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("google_reviews_summary_card"),
    shape = MaterialTheme.shapes.large,
    elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .background(
          Brush.linearGradient(colors = listOf(FrostCobalt, GlacierTeal))
        )
        .padding(16.dp),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Surface(
              shape = RoundedCornerShape(50),
              color = PureSurface.copy(alpha = 0.2f),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Icon(
                  imageVector = Icons.Filled.Verified,
                  contentDescription = null,
                  tint = PureSurface,
                  modifier = Modifier.size(14.dp),
                )
                Text(
                  text = strings.googleReviewsVerifiedBadge,
                  style = MaterialTheme.typography.labelSmall,
                  color = PureSurface,
                  fontWeight = FontWeight.SemiBold,
                )
              }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
              text = shopName,
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Bold,
              color = PureSurface,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
            if (summary.businessName.isNotBlank() && summary.businessName != shopName) {
              Text(
                text = summary.businessName,
                style = MaterialTheme.typography.labelMedium,
                color = PureSurface.copy(alpha = 0.88f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.Top) {
              Icon(
                imageVector = Icons.Filled.LocationOn,
                contentDescription = null,
                tint = PureSurface.copy(alpha = 0.85f),
                modifier = Modifier.size(14.dp).padding(top = 2.dp),
              )
              Spacer(modifier = Modifier.width(4.dp))
              Text(
                text = address,
                style = MaterialTheme.typography.bodySmall,
                color = PureSurface.copy(alpha = 0.9f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }

          Spacer(modifier = Modifier.width(12.dp))
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = PureSurface.copy(alpha = 0.18f),
            border = BorderStroke(1.dp, PureSurface.copy(alpha = 0.38f)),
          ) {
            Column(
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              Text(
                text = String.format(Locale.US, "%.1f", summary.rating),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                color = PureSurface,
              )
              StarRatingRow(rating = 5, starSize = 13.dp)
              Spacer(modifier = Modifier.height(2.dp))
              Text(
                text = String.format(Locale.US, strings.googleReviewsTotalCountFmt, summary.totalReviewCount),
                style = MaterialTheme.typography.labelSmall,
                color = PureSurface.copy(alpha = 0.95f),
                fontWeight = FontWeight.Medium,
              )
            }
          }
        }

        Surface(
          modifier = Modifier
            .fillMaxWidth()
            .testTag("google_reviews_hero_speech_box"),
          shape = RoundedCornerShape(14.dp),
          color = PureSurface.copy(alpha = 0.14f),
          border = BorderStroke(1.dp, PureSurface.copy(alpha = 0.28f)),
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                imageVector = Icons.Filled.Favorite,
                contentDescription = null,
                tint = WarningContainer,
                modifier = Modifier.size(14.dp),
              )
              Text(
                text = strings.googleReviewsHeroSpeechTitle,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = PureSurface,
              )
            }
            Text(
              text = strings.googleReviewsHeroSpeechBody,
              style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
              color = PureSurface.copy(alpha = 0.96f),
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Button(
            onClick = onWriteReview,
            colors = ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.surface,
              contentColor = MaterialTheme.colorScheme.primary,
            ),
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            modifier = Modifier
              .weight(1f)
              .minimumInteractiveComponentSize()
              .testTag("google_reviews_write_btn"),
          ) {
            Icon(
              imageVector = Icons.Filled.RateReview,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = strings.postReviewCta,
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }

          OutlinedButton(
            onClick = onOpenGoogleMaps,
            border = BorderStroke(1.dp, PureSurface.copy(alpha = 0.65f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = PureSurface),
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            modifier = Modifier
              .weight(1f)
              .minimumInteractiveComponentSize()
              .testTag("google_reviews_open_maps_btn"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.OpenInNew,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = strings.googleReviewsOpenMapsBtn,
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun GoogleMapsStyleShowcaseCard(
  summary: GoogleBusinessReviewsSummary,
  strings: AppStrings,
  onReviewTap: (GoogleCustomerReview) -> Unit,
  onSeeAllReviews: () -> Unit,
) {
  val listState = rememberLazyListState()
  val coroutineScope = rememberCoroutineScope()
  val reviews = summary.reviews
  val activeIndex by remember {
    derivedStateOf { listState.firstVisibleItemIndex.coerceIn(0, (reviews.size - 1).coerceAtLeast(0)) }
  }

  Card(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("google_reviews_showcase_card"),
    shape = RoundedCornerShape(22.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(vertical = 18.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      // Header: Reviews + 4.9 ★ (33)
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = strings.googleReviewsSectionHeading,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            Text(
              text = String.format(Locale.US, "%.1f", summary.rating),
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.ExtraBold,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Icon(
              imageVector = Icons.Filled.Star,
              contentDescription = null,
              tint = WarningContainer,
              modifier = Modifier.size(20.dp),
            )
            Text(
              text = "(${summary.totalReviewCount})",
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              fontWeight = FontWeight.Medium,
            )
          }
        }

        // Previous / Next quick pager controls
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          IconButton(
            onClick = {
              if (activeIndex > 0) {
                coroutineScope.launch { listState.animateScrollToItem(activeIndex - 1) }
              }
            },
            enabled = activeIndex > 0,
            modifier = Modifier
              .size(40.dp)
              .testTag("google_reviews_carousel_prev"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
              contentDescription = strings.googleReviewsPrevBtn,
              tint = if (activeIndex > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
            )
          }
          Text(
            text = "${activeIndex + 1}/${reviews.size}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
          )
          IconButton(
            onClick = {
              if (activeIndex < reviews.lastIndex) {
                coroutineScope.launch { listState.animateScrollToItem(activeIndex + 1) }
              }
            },
            enabled = activeIndex < reviews.lastIndex,
            modifier = Modifier
              .size(40.dp)
              .testTag("google_reviews_carousel_next"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
              contentDescription = strings.googleReviewsNextBtn,
              tint = if (activeIndex < reviews.lastIndex) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
            )
          }
        }
      }

      // Horizontal swipeable review cards with next card peeking in from the right
      BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val cardWidth = (maxWidth - 64.dp).coerceIn(248.dp, 360.dp)
        LazyRow(
          state = listState,
          contentPadding = PaddingValues(horizontal = 16.dp),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("google_reviews_carousel"),
        ) {
          itemsIndexed(reviews, key = { _, item -> "carousel_${item.id}" }) { idx, review ->
            CarouselPreviewReviewCard(
              review = review,
              index = idx,
              strings = strings,
              modifier = Modifier.width(cardWidth),
              onClick = { onReviewTap(review) },
            )
          }
        }
      }

      // Subtle pagination dots
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        reviews.forEachIndexed { idx, _ ->
          val isSelected = idx == activeIndex
          Box(
            modifier = Modifier
              .padding(horizontal = 3.dp)
              .height(6.dp)
              .width(if (isSelected) 20.dp else 6.dp)
              .clip(RoundedCornerShape(50))
              .background(
                if (isSelected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
              )
              .clickable {
                coroutineScope.launch { listState.animateScrollToItem(idx) }
              },
          )
        }
      }

      // Google Maps-style pill button: "See all reviews (33) >"
      Surface(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp)
          .minimumInteractiveComponentSize()
          .clip(RoundedCornerShape(50))
          .clickable(onClick = onSeeAllReviews)
          .testTag("google_reviews_see_all_pill"),
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 13.dp),
          horizontalArrangement = Arrangement.Center,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = String.format(Locale.US, strings.googleReviewsSeeAllFmt, summary.totalReviewCount),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Spacer(modifier = Modifier.width(4.dp))
          Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(18.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun CarouselPreviewReviewCard(
  review: GoogleCustomerReview,
  index: Int,
  strings: AppStrings,
  modifier: Modifier = Modifier,
  onClick: () -> Unit,
) {
  Surface(
    modifier = modifier
      .height(176.dp)
      .clip(RoundedCornerShape(18.dp))
      .clickable(onClick = onClick)
      .testTag("google_review_carousel_card_${review.id}"),
    shape = RoundedCornerShape(18.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.46f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(14.dp),
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.fillMaxWidth(),
        ) {
          ReviewerAvatar(review = review, index = index, size = 34.dp)
          Spacer(modifier = Modifier.width(10.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = review.authorName,
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            if (review.authorSubtitle.isNotBlank()) {
              Text(
                text = review.authorSubtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          StarRatingRow(rating = review.rating, starSize = 14.dp)
          if (review.relativeTime.isNotBlank()) {
            Text(
              text = review.relativeTime,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        Text(
          text = review.text.ifBlank { strings.googleReviewsRatingOnlyMsg },
          style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 3,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (review.heartCount > 0) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              imageVector = Icons.Filled.Favorite,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.error,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = review.heartCount.toString(),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        } else {
          Spacer(modifier = Modifier.width(1.dp))
        }
        Text(
          text = buildAnnotatedString {
            withStyle(
              SpanStyle(
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                textDecoration = TextDecoration.Underline,
              )
            ) {
              append(strings.googleReviewsReadMore)
            }
          },
          style = MaterialTheme.typography.labelMedium,
        )
      }
    }
  }
}

@Composable
private fun FullGoogleReviewCard(
  review: GoogleCustomerReview,
  index: Int,
  strings: AppStrings,
  onClick: () -> Unit,
) {
  Card(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(18.dp))
      .clickable(onClick = onClick)
      .testTag("google_review_card_${review.id}"),
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      ReviewCardBodyContent(review = review, index = index, strings = strings)
    }
  }
}

@Composable
private fun ReviewCardBodyContent(
  review: GoogleCustomerReview,
  index: Int,
  strings: AppStrings,
) {
  // Author header
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    ReviewerAvatar(review = review, index = index, size = 42.dp)
    Spacer(modifier = Modifier.width(12.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = review.authorName,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      if (review.authorSubtitle.isNotBlank()) {
        Text(
          text = review.authorSubtitle,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
    Surface(
      shape = RoundedCornerShape(50),
      color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
    ) {
      Text(
        text = "#${index + 1}",
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
      )
    }
  }

  // Stars + relative time
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    StarRatingRow(rating = review.rating, starSize = 15.dp)
    if (review.relativeTime.isNotBlank()) {
      Text(
        text = review.relativeTime,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }

  // Price tag if provided
  if (review.priceTag.isNotBlank()) {
    Text(
      text = review.priceTag,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      fontWeight = FontWeight.Medium,
    )
  }

  // Full review text
  Text(
    text = review.text.ifBlank { strings.googleReviewsRatingOnlyMsg },
    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
    color = MaterialTheme.colorScheme.onSurface,
  )

  // Services inset box
  if (review.servicesNote.isNotBlank()) {
    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(12.dp),
      color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
    ) {
      Text(
        text = buildAnnotatedString {
          withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)) {
            append("${strings.googleReviewsServicesPrefix} ")
          }
          withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
            append(review.servicesNote)
          }
        },
        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      )
    }
  }

  // Heart reaction row
  if (review.heartCount > 0) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Icon(
        imageVector = Icons.Filled.Favorite,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.error,
        modifier = Modifier.size(16.dp),
      )
      Text(
        text = review.heartCount.toString(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }

  // Owner reply block with left accent bar & verified badge
  if (review.ownerReplyText.isNotBlank()) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(top = 2.dp),
    ) {
      Box(
        modifier = Modifier
          .width(3.dp)
          .height(64.dp)
          .clip(RoundedCornerShape(50))
          .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
      )
      Spacer(modifier = Modifier.width(10.dp))
      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Box(modifier = Modifier.size(28.dp)) {
            Image(
              painter = painterResource(id = R.drawable.technician_parvez),
              contentDescription = review.ownerReplyAuthor,
              contentScale = ContentScale.Crop,
              modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape),
            )
            Icon(
              imageVector = Icons.Filled.Verified,
              contentDescription = null,
              tint = FrostCobalt,
              modifier = Modifier
                .size(12.dp)
                .align(Alignment.BottomEnd)
                .background(MaterialTheme.colorScheme.surface, CircleShape),
            )
          }
          Spacer(modifier = Modifier.width(8.dp))
          Column {
            Text(
              text = review.ownerReplyAuthor,
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            if (review.ownerReplyTime.isNotBlank()) {
              Text(
                text = review.ownerReplyTime,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
        Text(
          text = review.ownerReplyText,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f),
        )
      }
    }
  }
}

@Composable
private fun ReviewDetailDialog(
  review: GoogleCustomerReview,
  index: Int,
  total: Int,
  strings: AppStrings,
  onDismiss: () -> Unit,
  onPrevious: (() -> Unit)?,
  onNext: (() -> Unit)?,
  onOpenGoogleMaps: () -> Unit,
) {
  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Card(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 18.dp)
        .widthIn(max = 520.dp)
        .testTag("google_review_detail_dialog"),
      shape = RoundedCornerShape(22.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "${strings.googleReviewsScreenTitle} (${index + 1}/$total)",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
          )
          IconButton(
            onClick = onDismiss,
            modifier = Modifier.minimumInteractiveComponentSize(),
          ) {
            Icon(
              imageVector = Icons.Filled.Close,
              contentDescription = strings.closeBtn,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }

        Column(
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          ReviewCardBodyContent(review = review, index = index, strings = strings)
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedButton(
            onClick = { onPrevious?.invoke() },
            enabled = onPrevious != null,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .weight(1f)
              .minimumInteractiveComponentSize(),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Text(text = strings.googleReviewsPrevBtn, style = MaterialTheme.typography.labelMedium)
          }
          OutlinedButton(
            onClick = { onNext?.invoke() },
            enabled = onNext != null,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .weight(1f)
              .minimumInteractiveComponentSize(),
          ) {
            Text(text = strings.googleReviewsNextBtn, style = MaterialTheme.typography.labelMedium)
            Icon(
              imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
          }
        }

        Button(
          onClick = onOpenGoogleMaps,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize(),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = strings.googleReviewsOpenMapsBtn,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
          )
        }
      }
    }
  }
}

@Composable
private fun FutureReviewsFooterCard(
  totalCount: Int,
  strings: AppStrings,
  onSeeAllReviews: () -> Unit,
  onWriteReview: () -> Unit,
) {
  Card(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("google_reviews_footer_card"),
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
    ),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = String.format(Locale.US, strings.googleReviewsMoreLiveTitle, totalCount),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = strings.googleReviewsMoreLiveSubtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Button(
          onClick = onSeeAllReviews,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .weight(1f)
            .minimumInteractiveComponentSize()
            .testTag("google_reviews_footer_see_all_btn"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = strings.googleReviewsOpenMapsBtn,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        OutlinedButton(
          onClick = onWriteReview,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .weight(1f)
            .minimumInteractiveComponentSize()
            .testTag("google_reviews_footer_write_btn"),
        ) {
          Icon(
            imageVector = Icons.Filled.RateReview,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = strings.postReviewCta,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}

@Composable
private fun ReviewerAvatar(
  review: GoogleCustomerReview,
  index: Int,
  size: Dp,
) {
  val initial = review.authorName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "G"
  val containerPalette: List<Pair<Color, Color>> = listOf(
    MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer,
    MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer,
    MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer,
    FrostCobalt.copy(alpha = 0.85f) to PureSurface,
    GlacierTeal.copy(alpha = 0.85f) to PureSurface,
  )
  val (bgColor, fgColor) = containerPalette[index % containerPalette.size]

  Box(modifier = Modifier.size(size)) {
    Surface(
      shape = CircleShape,
      color = bgColor,
      modifier = Modifier.fillMaxSize(),
    ) {
      if (review.authorPhotoUri.isNotBlank()) {
        AsyncImage(
          model = review.authorPhotoUri,
          contentDescription = review.authorName,
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .fillMaxSize()
            .clip(CircleShape),
        )
      } else {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
          Text(
            text = initial,
            style = if (size >= 40.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = fgColor,
          )
        }
      }
    }

    if (review.isLocalGuide) {
      Surface(
        shape = CircleShape,
        color = WarningContainer,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.surface),
        modifier = Modifier
          .size(if (size >= 40.dp) 16.dp else 13.dp)
          .align(Alignment.BottomEnd),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Filled.Star,
            contentDescription = null,
            tint = PureSurface,
            modifier = Modifier.size(if (size >= 40.dp) 10.dp else 8.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun StarRatingRow(
  rating: Int,
  starSize: Dp,
) {
  Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
    for (i in 1..5) {
      Icon(
        imageVector = if (i <= rating) Icons.Filled.Star else Icons.Outlined.StarOutline,
        contentDescription = null,
        tint = WarningContainer,
        modifier = Modifier.size(starSize),
      )
    }
  }
}
