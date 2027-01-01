package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.ZoomIn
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.PureSurface
import java.util.Locale

@Composable
fun BookingPhotoThumbnail(
  photoModel: Any,
  contentDescription: String,
  modifier: Modifier = Modifier,
) {
  val rawStr = photoModel as? String
  val decodedBitmap = remember(rawStr) {
    if (rawStr != null) decodeTechnicianPhotoDataUrl(rawStr) else null
  }
  when {
    decodedBitmap != null -> {
      Image(
        bitmap = decodedBitmap,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier,
      )
    }
    rawStr == null || !rawStr.startsWith("data:image", ignoreCase = true) -> {
      AsyncImage(
        model = photoModel,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier,
      )
    }
    else -> {
      Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Filled.BrokenImage,
          contentDescription = contentDescription,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(22.dp),
        )
      }
    }
  }
}

@Composable
fun IssuePhotosGallerySection(
  photoUrls: List<String>,
  strings: AppStrings,
  thumbnailSize: Dp = 76.dp,
  testTagPrefix: String = "issue_photos",
  modifier: Modifier = Modifier,
) {
  val validPhotos = remember(photoUrls) {
    photoUrls.map { it.trim() }.filter { it.isNotEmpty() }
  }
  if (validPhotos.isEmpty()) return

  var lightboxIndex by remember(validPhotos) { mutableIntStateOf(-1) }

  Column(
    modifier = modifier
      .fillMaxWidth()
      .testTag("${testTagPrefix}_section"),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Icon(
        imageVector = Icons.Filled.PhotoLibrary,
        contentDescription = strings.customerIssuePhotosTitle,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(16.dp),
      )
      Text(
        text = String.format(Locale.US, strings.customerIssuePhotosCountFmt, validPhotos.size),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Spacer(modifier = Modifier.weight(1f))
      Text(
        text = strings.tapPhotoToZoomHint,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    LazyRow(
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      contentPadding = PaddingValues(vertical = 2.dp),
      modifier = Modifier
        .fillMaxWidth()
        .testTag("${testTagPrefix}_row"),
    ) {
      itemsIndexed(validPhotos) { index, url ->
        Surface(
          modifier = Modifier
            .size(thumbnailSize)
            .clip(RoundedCornerShape(12.dp))
            .clickable { lightboxIndex = index }
            .testTag("${testTagPrefix}_thumb_$index"),
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
          color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
          Box(modifier = Modifier.fillMaxSize()) {
            BookingPhotoThumbnail(
              photoModel = url,
              contentDescription = "${strings.customerIssuePhotosTitle} ${index + 1}",
              modifier = Modifier.fillMaxSize(),
            )
            Surface(
              shape = RoundedCornerShape(topStart = 8.dp),
              color = Color.Black.copy(alpha = 0.6f),
              modifier = Modifier.align(Alignment.BottomEnd),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
              ) {
                Icon(
                  imageVector = Icons.Filled.ZoomIn,
                  contentDescription = null,
                  tint = PureSurface,
                  modifier = Modifier.size(11.dp),
                )
                Text(
                  text = "${index + 1}",
                  style = MaterialTheme.typography.labelSmall,
                  color = PureSurface,
                  fontWeight = FontWeight.Bold,
                )
              }
            }
          }
        }
      }
    }
  }

  if (lightboxIndex in validPhotos.indices) {
    IssuePhotoLightboxDialog(
      photoModels = validPhotos,
      initialIndex = lightboxIndex,
      strings = strings,
      onDismiss = { lightboxIndex = -1 },
    )
  }
}

@Composable
fun IssuePhotoLightboxDialog(
  photoModels: List<Any>,
  initialIndex: Int,
  strings: AppStrings,
  onDismiss: () -> Unit,
) {
  var currentIndex by remember(photoModels, initialIndex) {
    mutableIntStateOf(initialIndex.coerceIn(0, (photoModels.size - 1).coerceAtLeast(0)))
  }
  if (photoModels.isEmpty()) return

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Card(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp)
        .widthIn(max = 560.dp)
        .testTag("issue_photo_lightbox_dialog"),
      shape = RoundedCornerShape(20.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = "${strings.customerIssuePhotosTitle} (${currentIndex + 1}/${photoModels.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
          )
          IconButton(
            onClick = onDismiss,
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .testTag("issue_photo_lightbox_close"),
          ) {
            Icon(
              imageVector = Icons.Filled.Close,
              contentDescription = strings.closeBtn,
            )
          }
        }

        Surface(
          modifier = Modifier
            .fillMaxWidth()
            .height(340.dp),
          shape = RoundedCornerShape(14.dp),
          color = Color.Black,
        ) {
          val model = photoModels[currentIndex]
          val rawStr = model as? String
          val decoded = remember(rawStr) {
            if (rawStr != null) decodeTechnicianPhotoDataUrl(rawStr) else null
          }
          if (decoded != null) {
            Image(
              bitmap = decoded,
              contentDescription = "${strings.customerIssuePhotosTitle} ${currentIndex + 1}",
              contentScale = ContentScale.Fit,
              modifier = Modifier.fillMaxSize(),
            )
          } else {
            AsyncImage(
              model = model,
              contentDescription = "${strings.customerIssuePhotosTitle} ${currentIndex + 1}",
              contentScale = ContentScale.Fit,
              modifier = Modifier.fillMaxSize(),
            )
          }
        }

        if (photoModels.size > 1) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedButton(
              onClick = { if (currentIndex > 0) currentIndex -= 1 },
              enabled = currentIndex > 0,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.weight(1f).minimumInteractiveComponentSize(),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Text(text = strings.googleReviewsPrevBtn)
            }
            Row(
              horizontalArrangement = Arrangement.spacedBy(5.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              photoModels.forEachIndexed { idx, _ ->
                Box(
                  modifier = Modifier
                    .size(if (idx == currentIndex) 9.dp else 6.dp)
                    .clip(CircleShape)
                    .background(
                      if (idx == currentIndex) MaterialTheme.colorScheme.primary
                      else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                    )
                    .clickable { currentIndex = idx },
                )
              }
            }
            OutlinedButton(
              onClick = { if (currentIndex < photoModels.lastIndex) currentIndex += 1 },
              enabled = currentIndex < photoModels.lastIndex,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.weight(1f).minimumInteractiveComponentSize(),
            ) {
              Text(text = strings.googleReviewsNextBtn)
              Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
            }
          }
        }
      }
    }
  }
}
