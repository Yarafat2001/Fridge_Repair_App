package com.example.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.MainActivity
import com.example.R
import com.example.data.model.BookingStatus
import com.example.data.model.ParvezServiceCatalog
import com.example.data.model.RepairBooking

/**
 * Watches a customer's live booking list and posts a high-priority local notification
 * whenever a technician receives, starts traveling for, begins working on, completes,
 * or cancels an order. Tapping the notification opens the booking's live tracking screen.
 */
class CustomerBookingStatusNotifier(private val context: Context) {

  private val appContext = context.applicationContext
  private var hasInitialSnapshot = false
  private val lastKnownStatusByBookingId = mutableMapOf<String, String>()

  fun reset() {
    hasInitialSnapshot = false
    lastKnownStatusByBookingId.clear()
  }

  fun onBookingsUpdated(bookings: List<RepairBooking>, isBengali: Boolean) {
    if (!hasInitialSnapshot) {
      bookings.forEach { booking ->
        if (booking.bookingId.isNotBlank()) {
          lastKnownStatusByBookingId[booking.bookingId] = booking.status
        }
      }
      hasInitialSnapshot = true
      return
    }

    bookings.forEach { booking ->
      val id = booking.bookingId
      if (id.isBlank()) return@forEach
      val previousStatus = lastKnownStatusByBookingId[id]
      lastKnownStatusByBookingId[id] = booking.status

      if (previousStatus != null &&
        previousStatus != booking.status &&
        booking.status != BookingStatus.PENDING.name
      ) {
        postStatusNotification(booking, isBengali)
      }
    }
  }

  private fun postStatusNotification(booking: RepairBooking, isBengali: Boolean) {
    if (!IncomingBookingAlertManager.canPostNotifications(appContext)) return
    ensureChannel(isBengali)

    val status = BookingStatus.fromName(booking.status)
    val techName = booking.technicianName.ifBlank {
      if (isBengali) ParvezServiceCatalog.TECHNICIAN_NAME_BN else ParvezServiceCatalog.TECHNICIAN_NAME_EN
    }
    val serviceTitle = if (isBengali) booking.serviceTitlesBn else booking.serviceTitlesEn

    val (title, body) = when (status) {
      BookingStatus.CONFIRMED ->
        if (isBengali) {
          "টেকনিশিয়ান আপনার অর্ডার গ্রহণ করেছেন!" to "$techName আপনার $serviceTitle বুকিংটি কনফার্ম করেছেন।"
        } else {
          "Technician Confirmed Your Order!" to "$techName accepted your $serviceTitle booking."
        }
      BookingStatus.ON_THE_WAY ->
        if (isBengali) {
          "টেকনিশিয়ান রওনা দিয়েছেন" to "$techName আপনার ঠিকানার দিকে আসছেন (আনুমানিক ${booking.etaMinutes} মি.)।"
        } else {
          "Technician Is On The Way" to "$techName is heading to your location (ETA ${booking.etaMinutes} min)."
        }
      BookingStatus.IN_PROGRESS ->
        if (isBengali) {
          "মেরামতের কাজ চলছে" to "$techName এখন আপনার ফ্রিজ মেরামত করছেন।"
        } else {
          "Repair In Progress" to "$techName is currently repairing your fridge."
        }
      BookingStatus.COMPLETED ->
        if (isBengali) {
          "মেরামত সম্পন্ন হয়েছে!" to "$serviceTitle কাজ সম্পন্ন হয়েছে। ইনভয়েস দেখতে ট্যাপ করুন।"
        } else {
          "Repair Completed!" to "$serviceTitle is complete. Tap to view your invoice."
        }
      BookingStatus.CANCELLED ->
        if (isBengali) {
          "বুকিং বাতিল হয়েছে" to "$serviceTitle বুকিংটি বাতিল করা হয়েছে।"
        } else {
          "Booking Cancelled" to "$serviceTitle booking has been cancelled."
        }
      BookingStatus.PENDING -> return
    }

    val openIntent = Intent(appContext, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      putExtra(EXTRA_CUSTOMER_TRACK_BOOKING_ID, booking.bookingId)
    }
    val notifId = BASE_NOTIF_ID + (booking.bookingId.hashCode() and 0x0FFF)
    val pendingIntent = PendingIntent.getActivity(
      appContext,
      notifId,
      openIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_notification_booking)
      .setContentTitle(title)
      .setContentText(body)
      .setStyle(NotificationCompat.BigTextStyle().bigText(body))
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setVisibility(Notification.VISIBILITY_PUBLIC)
      .setAutoCancel(true)
      .setContentIntent(pendingIntent)
      .build()

    runCatching {
      NotificationManagerCompat.from(appContext).notify(notifId, notification)
    }.onFailure {
      Log.w(TAG, "Failed to post customer booking update notification", it)
    }
  }

  private fun ensureChannel(isBengali: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    runCatching {
      val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
      val name = if (isBengali) "বুকিং স্ট্যাটাস আপডেট" else "Booking Status Updates"
      val desc = if (isBengali) {
        "টেকনিশিয়ান অর্ডার গ্রহণ বা আপডেট করলে তাৎক্ষণিক নোটিফিকেশন দেখায়"
      } else {
        "Instant updates when a technician accepts or updates your repair booking"
      }
      val channel = NotificationChannel(CHANNEL_ID, name, NotificationManager.IMPORTANCE_HIGH).apply {
        description = desc
        enableVibration(true)
        enableLights(true)
        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
      }
      manager.createNotificationChannel(channel)
    }
  }

  companion object {
    private const val TAG = "CustomerBookingNotif"
    const val CHANNEL_ID = "customer_booking_updates"
    const val EXTRA_CUSTOMER_TRACK_BOOKING_ID = "extra_customer_track_booking_id"
    private const val BASE_NOTIF_ID = 42_000
  }
}
