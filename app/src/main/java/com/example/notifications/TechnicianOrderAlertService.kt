package com.example.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.model.BookingStatus
import com.example.data.model.ParvezServiceCatalog
import com.example.data.model.UserRole
import com.example.data.repository.AppPreferencesRepository
import com.example.data.repository.BookingRepository
import com.example.ui.i18n.AppLanguage
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object TechnicianOrderAlertServiceState {
  private val _isListening = MutableStateFlow(false)
  val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

  internal fun setListening(active: Boolean) {
    _isListening.value = active
  }
}

/**
 * Play-Policy-compliant foreground service (`dataSync`) that keeps a live Firestore
 * booking listener active while a Service Technician is signed in, so new customer
 * bookings immediately display a high-priority heads-up & lock-screen notification
 * with ringing sound and vibration even when the technician is outside the app.
 */
class TechnicianOrderAlertService : Service() {

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var observeJob: Job? = null
  private lateinit var alertManager: IncomingBookingAlertManager
  private lateinit var prefsRepo: AppPreferencesRepository

  private var currentSignature: String = ""

  override fun onCreate() {
    super.onCreate()
    alertManager = IncomingBookingAlertManager(applicationContext)
    prefsRepo = AppPreferencesRepository(applicationContext)
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
      stopListeningAndSelf()
      return START_NOT_STICKY
    }

    val hasExplicitExtras = intent != null && intent.hasExtra(EXTRA_IS_PRIMARY)
    val initialIsBengali = intent?.getBooleanExtra(EXTRA_IS_BENGALI, true) ?: true

    ensureStatusChannel(initialIsBengali)
    val statusNotif = buildStatusNotification(initialIsBengali)
    val startedForeground = runCatching {
      val fgsType =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
          0
        }
      ServiceCompat.startForeground(this, STATUS_NOTIFICATION_ID, statusNotif, fgsType)
    }.onFailure { err ->
      Log.w(TAG, "Unable to enter foreground for order alerts", err)
    }.isSuccess

    if (!startedForeground) {
      stopListeningAndSelf()
      return START_NOT_STICKY
    }

    if (hasExplicitExtras) {
      val isPrimary = intent!!.getBooleanExtra(EXTRA_IS_PRIMARY, false)
      val providerContact = intent.getStringExtra(EXTRA_PROVIDER_CONTACT).orEmpty()
      val localUserId = intent.getStringExtra(EXTRA_LOCAL_USER_ID)?.takeIf { it.isNotBlank() }
      if (Firebase.auth.currentUser == null && localUserId == null) {
        stopListeningAndSelf()
        return START_NOT_STICKY
      }
      activateObserverIfChanged(
        isPrimary = isPrimary,
        providerContact = providerContact,
        localUserId = localUserId,
        isBengali = initialIsBengali,
      )
    } else {
      // Sticky restart by Android after process recreation (e.g. while screen is off)
      serviceScope.launch {
        val currentUser = Firebase.auth.currentUser
        val savedLanguage = runCatching { prefsRepo.languageFlow.first() }.getOrDefault(AppLanguage.BN)
        val isBn = (savedLanguage == AppLanguage.BN)
        if (currentUser != null) {
          val googleProviderMode = runCatching { prefsRepo.googleProviderModeFlow.first() }.getOrDefault(false)
          val email = currentUser.email.orEmpty()
          val isPrimary = ParvezServiceCatalog.isPrimaryProviderEmail(email)
          val isApprovedLocal = !isPrimary && email.isNotBlank() &&
            runCatching { prefsRepo.isTechnicianAuthorized(email) }.getOrDefault(false)
          if (!googleProviderMode || (!isPrimary && !isApprovedLocal)) {
            stopListeningAndSelf()
            return@launch
          }
          activateObserverIfChanged(
            isPrimary = isPrimary,
            providerContact = email,
            localUserId = null,
            isBengali = isBn,
          )
        } else {
          val otpActive = runCatching { prefsRepo.otpSessionActiveFlow.first() }.getOrDefault(false)
          val otpRole = runCatching { prefsRepo.otpSessionRoleFlow.first() }.getOrDefault(UserRole.CUSTOMER)
          val otpUid = runCatching { prefsRepo.otpSessionUserIdFlow.first() }.getOrDefault("")
          val otpContact = runCatching { prefsRepo.otpSessionContactFlow.first() }.getOrDefault("")
          val otpPhone = runCatching { prefsRepo.otpSessionPhoneFlow.first() }.getOrDefault("")
          if (!otpActive || otpRole != UserRole.SERVICE_PROVIDER || otpUid.isBlank()) {
            stopListeningAndSelf()
            return@launch
          }
          val identity = otpContact.ifBlank { otpPhone }
          val isPrimary = ParvezServiceCatalog.isPrimaryProviderContact(identity) ||
            ParvezServiceCatalog.isPrimaryProviderContact(otpPhone)
          activateObserverIfChanged(
            isPrimary = isPrimary,
            providerContact = identity,
            localUserId = otpUid,
            isBengali = isBn,
          )
        }
      }
    }
    return START_STICKY
  }

  private fun activateObserverIfChanged(
    isPrimary: Boolean,
    providerContact: String,
    localUserId: String?,
    isBengali: Boolean,
  ) {
    val nextSignature = "$isPrimary|$providerContact|${localUserId.orEmpty()}|$isBengali|${Firebase.auth.currentUser?.uid.orEmpty()}"
    if (observeJob?.isActive == true && currentSignature == nextSignature) {
      return
    }
    currentSignature = nextSignature
    startObservingOrders(
      isPrimary = isPrimary,
      providerContact = providerContact,
      localUserId = localUserId,
      isBengali = isBengali,
    )
    TechnicianOrderAlertServiceState.setListening(true)
  }

  private fun startObservingOrders(
    isPrimary: Boolean,
    providerContact: String,
    localUserId: String?,
    isBengali: Boolean,
  ) {
    observeJob?.cancel()
    observeJob = serviceScope.launch {
      val db = runCatching {
        FirebaseFirestore.getInstance(applicationContext.getString(R.string.firestore_database_id))
      }.getOrNull() ?: return@launch

      val bookingRepo = BookingRepository(
        db = db,
        preferencesRepository = prefsRepo,
        localUserId = localUserId,
      )

      combine(
        bookingRepo.observeAllBookingsForProvider(
          isPrimaryProvider = isPrimary,
          providerContactKey = providerContact,
        ),
        prefsRepo.acknowledgedBookingAlertIdsFlow,
      ) { bookings, acknowledgedIds ->
        bookings to acknowledgedIds
      }
        .catch { err ->
          if (err is CancellationException) throw err
          Log.w(TAG, "Order alert listener error", err)
        }
        .collect { (bookings, acknowledgedIds) ->
          val nextPending = bookings.firstOrNull { booking ->
            booking.status == BookingStatus.PENDING.name &&
              booking.assignedTechnicianKey.isBlank() &&
              booking.bookingId.isNotBlank() &&
              booking.bookingId !in acknowledgedIds
          }
          if (nextPending != null) {
            alertManager.startAlert(nextPending, isBengali)
          } else {
            val activeId = alertManager.activeAlertBookingId.value
            if (activeId != null || alertManager.isRinging.value) {
              alertManager.stopAlert(activeId)
            }
          }
        }
    }
  }

  override fun onTimeout(startId: Int, fgsType: Int) {
    Log.w(TAG, "dataSync foreground service timeout reached; stopping cleanly")
    stopListeningAndSelf()
  }

  private fun stopListeningAndSelf() {
    observeJob?.cancel()
    observeJob = null
    currentSignature = ""
    if (::alertManager.isInitialized) {
      alertManager.stopAlert(null)
    }
    TechnicianOrderAlertServiceState.setListening(false)
    runCatching {
      ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }
    stopSelf()
  }

  override fun onDestroy() {
    observeJob?.cancel()
    if (::alertManager.isInitialized) {
      alertManager.release()
    }
    TechnicianOrderAlertServiceState.setListening(false)
    serviceScope.cancel()
    super.onDestroy()
  }

  private fun ensureStatusChannel(isBengali: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    val name = if (isBengali) "অর্ডার অ্যালার্ট স্ট্যাটাস" else "Order Alert Status"
    val desc =
      if (isBengali) {
        "অ্যাপ বন্ধ/মিনিমাইজ থাকলেও নতুন ফ্রিজ রিপেয়ার অর্ডারের তাৎক্ষণিক অ্যালার্ট চালু রাখে।"
      } else {
        "Keeps live incoming repair booking alerts active while you are outside the app."
      }
    val channel = NotificationChannel(
      STATUS_CHANNEL_ID,
      name,
      NotificationManager.IMPORTANCE_LOW,
    ).apply {
      description = desc
      setShowBadge(false)
      enableVibration(false)
      setSound(null, null)
    }
    manager.createNotificationChannel(channel)
  }

  private fun buildStatusNotification(isBengali: Boolean): Notification {
    val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val openPendingIntent = PendingIntent.getActivity(
      applicationContext,
      STATUS_NOTIFICATION_ID,
      openIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val title =
      if (isBengali) "পারভেজ রেফ্রিজারেশন • অনলাইন" else "Parvez Refrigeration • Online"
    val body =
      if (isBengali) {
        "নতুন অর্ডার এলেই স্ক্রিনে রিং ও ভাইব্রেশন নোটিফিকেশন আসবে।"
      } else {
        "Listening for new bookings — on-screen ring & vibrate alerts enabled."
      }
    return NotificationCompat.Builder(applicationContext, STATUS_CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_notification_booking)
      .setContentTitle(title)
      .setContentText(body)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setCategory(NotificationCompat.CATEGORY_SERVICE)
      .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
      .setOngoing(true)
      .setSilent(true)
      .setContentIntent(openPendingIntent)
      .build()
  }

  companion object {
    private const val TAG = "TechOrderAlertService"
    private const val STATUS_CHANNEL_ID = "technician_order_alert_status_v1"
    private const val STATUS_NOTIFICATION_ID = 3901
    private const val ACTION_START = "com.example.notifications.ACTION_START_ORDER_ALERTS"
    private const val ACTION_STOP = "com.example.notifications.ACTION_STOP_ORDER_ALERTS"
    private const val EXTRA_IS_PRIMARY = "extra_is_primary"
    private const val EXTRA_PROVIDER_CONTACT = "extra_provider_contact"
    private const val EXTRA_LOCAL_USER_ID = "extra_local_user_id"
    private const val EXTRA_IS_BENGALI = "extra_is_bengali"

    fun startOrUpdate(
      context: Context,
      isPrimaryTechnician: Boolean,
      providerContact: String,
      localUserId: String?,
      isBengali: Boolean,
    ) {
      val appCtx = context.applicationContext
      if (!IncomingBookingAlertManager.canPostNotifications(appCtx)) return
      val intent = Intent(appCtx, TechnicianOrderAlertService::class.java).apply {
        action = ACTION_START
        putExtra(EXTRA_IS_PRIMARY, isPrimaryTechnician)
        putExtra(EXTRA_PROVIDER_CONTACT, providerContact)
        putExtra(EXTRA_LOCAL_USER_ID, localUserId)
        putExtra(EXTRA_IS_BENGALI, isBengali)
      }
      runCatching {
        ContextCompat.startForegroundService(appCtx, intent)
      }.onFailure { err ->
        Log.w(TAG, "Unable to start TechnicianOrderAlertService", err)
      }
    }

    fun stop(context: Context) {
      val appCtx = context.applicationContext
      runCatching {
        appCtx.stopService(Intent(appCtx, TechnicianOrderAlertService::class.java))
      }
      TechnicianOrderAlertServiceState.setListening(false)
    }
  }
}
