package com.example.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.model.ParvezServiceCatalog
import com.example.data.model.RepairBooking
import com.example.data.repository.AppPreferencesRepository
import com.example.ui.i18n.AppLanguage
import com.example.ui.i18n.stringsFor
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

interface BookingAlertSink {
  val isRinging: StateFlow<Boolean>
  val activeAlertBookingId: StateFlow<String?>
  val lastPostedNotificationId: StateFlow<Int?>

  fun startAlert(booking: RepairBooking, isBengali: Boolean)
  fun stopAlert(bookingId: String? = null)
  fun release() {}
}

class StatefulBookingAlertSink : BookingAlertSink {
  private val _isRinging = MutableStateFlow(false)
  override val isRinging: StateFlow<Boolean> = _isRinging.asStateFlow()

  private val _activeAlertBookingId = MutableStateFlow<String?>(null)
  override val activeAlertBookingId: StateFlow<String?> = _activeAlertBookingId.asStateFlow()

  private val _lastPostedNotificationId = MutableStateFlow<Int?>(null)
  override val lastPostedNotificationId: StateFlow<Int?> = _lastPostedNotificationId.asStateFlow()

  override fun startAlert(booking: RepairBooking, isBengali: Boolean) {
    if (_isRinging.value && _activeAlertBookingId.value == booking.bookingId) return
    _activeAlertBookingId.value = booking.bookingId
    _isRinging.value = true
    _lastPostedNotificationId.value = IncomingBookingAlertManager.notificationIdFor(booking.bookingId)
  }

  override fun stopAlert(bookingId: String?) {
    if (bookingId == null || bookingId == _activeAlertBookingId.value) {
      _isRinging.value = false
      _activeAlertBookingId.value = null
    }
  }

  override fun release() {
    stopAlert(null)
  }
}

class BookingAlertActionReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    if (intent.action != ACTION_STOP_BOOKING_ALERT) return
    val bookingId = intent.getStringExtra(EXTRA_BOOKING_ID).orEmpty()
    IncomingBookingAlertRegistry.stopActive(bookingId.ifBlank { null })
    if (bookingId.isNotBlank()) {
      val notifId = IncomingBookingAlertManager.notificationIdFor(bookingId)
      runCatching { NotificationManagerCompat.from(context).cancel(notifId) }
      val pendingResult = runCatching { goAsync() }.getOrNull()
      CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        try {
          AppPreferencesRepository(context.applicationContext).acknowledgeBookingAlert(bookingId)
        } finally {
          pendingResult?.finish()
        }
      }
    }
  }

  companion object {
    const val ACTION_STOP_BOOKING_ALERT = "com.example.notifications.ACTION_STOP_BOOKING_ALERT"
    const val EXTRA_BOOKING_ID = "extra_booking_id"
  }
}

internal object IncomingBookingAlertRegistry {
  private val managers = CopyOnWriteArraySet<IncomingBookingAlertManager>()

  fun register(manager: IncomingBookingAlertManager) {
    managers.add(manager)
  }

  fun unregister(manager: IncomingBookingAlertManager) {
    managers.remove(manager)
  }

  fun isAnotherManagerRingingFor(requester: IncomingBookingAlertManager, bookingId: String): Boolean =
    managers.any {
      it !== requester &&
        it.sameAppProcess(requester) &&
        it.isRinging.value &&
        it.activeAlertBookingId.value == bookingId
    }

  fun stopOthers(requester: IncomingBookingAlertManager, bookingId: String?) {
    managers.forEach {
      if (it !== requester && it.sameAppProcess(requester)) {
        it.stopAlertInternal(bookingId)
      }
    }
  }

  fun stopActive(bookingId: String?) {
    managers.forEach { it.stopAlertInternal(bookingId) }
  }
}

class IncomingBookingAlertManager(
  private val context: Context,
) : BookingAlertSink {

  private val appContext = context.applicationContext
  private val _isRinging = MutableStateFlow(false)
  override val isRinging: StateFlow<Boolean> = _isRinging.asStateFlow()

  private val _activeAlertBookingId = MutableStateFlow<String?>(null)
  override val activeAlertBookingId: StateFlow<String?> = _activeAlertBookingId.asStateFlow()

  private val _lastPostedNotificationId = MutableStateFlow<Int?>(null)
  override val lastPostedNotificationId: StateFlow<Int?> = _lastPostedNotificationId.asStateFlow()

  private var mediaPlayer: MediaPlayer? = null
  private var fallbackRingtone: Ringtone? = null
  private var screenWakeLock: PowerManager.WakeLock? = null
  private var activeNotifId: Int? = null

  init {
    IncomingBookingAlertRegistry.register(this)
  }

  override fun startAlert(booking: RepairBooking, isBengali: Boolean) {
    val cleanId = booking.bookingId.trim()
    if (cleanId.isBlank()) return
    if (_isRinging.value && _activeAlertBookingId.value == cleanId) return
    if (IncomingBookingAlertRegistry.isAnotherManagerRingingFor(this, cleanId)) {
      _activeAlertBookingId.value = cleanId
      _isRinging.value = true
      val notifId = notificationIdFor(cleanId)
      activeNotifId = notifId
      _lastPostedNotificationId.value = notifId
      return
    }

    stopAudioAndVibrationOnly()
    cancelActiveNotification()

    _activeAlertBookingId.value = cleanId
    _isRinging.value = true

    val notifId = notificationIdFor(cleanId)
    activeNotifId = notifId
    _lastPostedNotificationId.value = notifId

    ensureNotificationChannel(isBengali)
    wakeScreenBrieflyIfOff()
    startLoopingRingtone()
    startRepeatingVibration()
    postSystemNotification(booking, notifId, isBengali)
  }

  internal fun sameAppProcess(other: IncomingBookingAlertManager): Boolean =
    this.appContext === other.appContext

  override fun stopAlert(bookingId: String?) {
    stopAlertInternal(bookingId)
    IncomingBookingAlertRegistry.stopOthers(this, bookingId)
  }

  internal fun stopAlertInternal(bookingId: String?) {
    val cleanId = bookingId?.trim()
    if (cleanId != null && cleanId.isNotBlank() && _activeAlertBookingId.value != null && cleanId != _activeAlertBookingId.value) {
      runCatching { NotificationManagerCompat.from(appContext).cancel(notificationIdFor(cleanId)) }
      return
    }
    stopAudioAndVibrationOnly()
    cancelActiveNotification()
    if (cleanId != null && cleanId.isNotBlank()) {
      runCatching { NotificationManagerCompat.from(appContext).cancel(notificationIdFor(cleanId)) }
    }
    _isRinging.value = false
    _activeAlertBookingId.value = null
  }

  override fun release() {
    stopAlertInternal(null)
    IncomingBookingAlertRegistry.unregister(this)
  }

  private fun ensureNotificationChannel(isBengali: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val strings = stringsFor(if (isBengali) AppLanguage.BN else AppLanguage.EN)
    runCatching {
      val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
      val soundUri = resolveAlertSoundUri()
      val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
      val channel = NotificationChannel(
        CHANNEL_ID,
        strings.techIncomingAlertChannelName,
        NotificationManager.IMPORTANCE_HIGH,
      ).apply {
        description = strings.techIncomingAlertChannelDesc
        enableVibration(true)
        vibrationPattern = VIBRATION_PATTERN
        enableLights(true)
        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        setShowBadge(true)
        setSound(soundUri, audioAttributes)
      }
      manager.createNotificationChannel(channel)
    }.onFailure {
      Log.w(TAG, "Unable to create incoming booking notification channel", it)
    }
  }

  private fun startLoopingRingtone() {
    val soundUri = resolveAlertSoundUri() ?: return
    val startedMediaPlayer = runCatching {
      val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
      MediaPlayer().apply {
        setAudioAttributes(attrs)
        setDataSource(appContext, soundUri)
        isLooping = true
        prepare()
        start()
      }
    }.onSuccess {
      mediaPlayer = it
    }.isSuccess

    if (!startedMediaPlayer) {
      runCatching {
        val ringtone = RingtoneManager.getRingtone(appContext, soundUri)
        if (ringtone != null) {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ringtone.isLooping = true
          }
          ringtone.play()
          fallbackRingtone = ringtone
        }
      }.onFailure {
        Log.w(TAG, "Unable to start fallback ringtone", it)
      }
    }
  }

  private fun startRepeatingVibration() {
    if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.VIBRATE) != PackageManager.PERMISSION_GRANTED) {
      return
    }
    runCatching {
      val vibrator = resolveVibrator() ?: return
      if (!vibrator.hasVibrator()) return
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        vibrator.vibrate(VibrationEffect.createWaveform(VIBRATION_PATTERN, 0))
      } else {
        @Suppress("DEPRECATION")
        vibrator.vibrate(VIBRATION_PATTERN, 0)
      }
    }.onFailure {
      Log.w(TAG, "Unable to start incoming booking vibration", it)
    }
  }

  @SuppressLint("MissingPermission")
  private fun postSystemNotification(
    booking: RepairBooking,
    notifId: Int,
    isBengali: Boolean,
  ) {
    if (!canPostNotifications(appContext)) return
    val strings = stringsFor(if (isBengali) AppLanguage.BN else AppLanguage.EN)
    val customerName = booking.customerName.ifBlank { "Customer" }
    val areaLabel = booking.resolvedAreaLabel(isBengali)
    val serviceTitle = if (isBengali) booking.serviceTitlesBn else booking.serviceTitlesEn
    val charge = ParvezServiceCatalog.formatBdtRange(booking.estimatedMinBdt, booking.estimatedMaxBdt)

    val summaryLine = listOf(customerName, booking.phoneNumber, areaLabel)
      .filter { it.isNotBlank() }
      .joinToString(" • ")
    val expandedBody = buildString {
      append(summaryLine)
      if (serviceTitle.isNotBlank()) {
        append("\n")
        append(serviceTitle)
      }
      append(" ($charge)")
    }

    val openIntent = Intent(appContext, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      putExtra(EXTRA_OPEN_ALERT_BOOKING_ID, booking.bookingId)
      putExtra(EXTRA_ALERT_OWNER_USER_ID, booking.userId)
    }
    val openPendingIntent = PendingIntent.getActivity(
      appContext,
      notifId,
      openIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val receiveIntent = Intent(appContext, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      putExtra(EXTRA_RECEIVE_ALERT_BOOKING_ID, booking.bookingId)
      putExtra(EXTRA_ALERT_OWNER_USER_ID, booking.userId)
    }
    val receivePendingIntent = PendingIntent.getActivity(
      appContext,
      notifId + 2,
      receiveIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val stopIntent = Intent(appContext, BookingAlertActionReceiver::class.java).apply {
      action = BookingAlertActionReceiver.ACTION_STOP_BOOKING_ALERT
      putExtra(BookingAlertActionReceiver.EXTRA_BOOKING_ID, booking.bookingId)
    }
    val stopPendingIntent = PendingIntent.getBroadcast(
      appContext,
      notifId + 1,
      stopIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_notification_booking)
      .setContentTitle(strings.techIncomingAlertNotifTitle)
      .setContentText(summaryLine)
      .setStyle(NotificationCompat.BigTextStyle().bigText(expandedBody))
      .setPriority(NotificationCompat.PRIORITY_MAX)
      .setCategory(NotificationCompat.CATEGORY_CALL)
      .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
      .setVibrate(VIBRATION_PATTERN)
      .setSound(resolveAlertSoundUri())
      .setDefaults(NotificationCompat.DEFAULT_LIGHTS)
      .setOngoing(true)
      .setAutoCancel(false)
      .setOnlyAlertOnce(false)
      .setContentIntent(openPendingIntent)
      .addAction(0, strings.techIncomingAlertReceiveBtn, receivePendingIntent)
      .addAction(0, strings.techIncomingAlertStopSoundBtn, stopPendingIntent)
      .build()

    runCatching {
      NotificationManagerCompat.from(appContext).notify(notifId, notification)
    }.onFailure {
      Log.w(TAG, "Failed to post incoming booking notification", it)
    }
  }

  private fun stopAudioAndVibrationOnly() {
    runCatching {
      mediaPlayer?.let { player ->
        if (player.isPlaying) {
          player.stop()
        }
        player.release()
      }
    }
    mediaPlayer = null

    runCatching {
      fallbackRingtone?.stop()
    }
    fallbackRingtone = null

    runCatching {
      resolveVibrator()?.cancel()
    }

    releaseScreenWakeLock()
  }

  @Suppress("DEPRECATION")
  private fun wakeScreenBrieflyIfOff() {
    if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.WAKE_LOCK) != PackageManager.PERMISSION_GRANTED) {
      return
    }
    runCatching {
      val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
      if (powerManager.isInteractive) return
      releaseScreenWakeLock()
      val wakeLock = powerManager.newWakeLock(
        PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
          PowerManager.ACQUIRE_CAUSES_WAKEUP or
          PowerManager.ON_AFTER_RELEASE,
        WAKE_LOCK_TAG,
      )
      wakeLock.setReferenceCounted(false)
      wakeLock.acquire(SCREEN_WAKE_DURATION_MS)
      screenWakeLock = wakeLock
    }.onFailure {
      Log.w(TAG, "Unable to wake display for incoming booking alert", it)
    }
  }

  private fun releaseScreenWakeLock() {
    runCatching {
      screenWakeLock?.let { wl ->
        if (wl.isHeld) wl.release()
      }
    }
    screenWakeLock = null
  }

  private fun cancelActiveNotification() {
    val notifId = activeNotifId ?: return
    runCatching {
      NotificationManagerCompat.from(appContext).cancel(notifId)
    }
    activeNotifId = null
  }

  private fun resolveAlertSoundUri(): Uri? =
    runCatching {
      RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    }.getOrNull()

  private fun resolveVibrator(): Vibrator? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      (appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
      @Suppress("DEPRECATION")
      appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

  companion object {
    private const val TAG = "IncomingBookingAlert"
    private const val WAKE_LOCK_TAG = "ParvezFridge:IncomingOrderWake"
    private const val SCREEN_WAKE_DURATION_MS = 8_000L
    const val CHANNEL_ID = "incoming_booking_alerts_v1"
    const val EXTRA_OPEN_ALERT_BOOKING_ID = "extra_open_alert_booking_id"
    const val EXTRA_RECEIVE_ALERT_BOOKING_ID = "extra_receive_alert_booking_id"
    const val EXTRA_ALERT_OWNER_USER_ID = "extra_alert_owner_user_id"
    private val VIBRATION_PATTERN = longArrayOf(0L, 650L, 350L, 650L, 650L)

    fun canPostNotifications(context: Context): Boolean =
      Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun notificationIdFor(bookingId: String): Int =
      4000 + (bookingId.hashCode() and 0x0FFF)
  }
}
