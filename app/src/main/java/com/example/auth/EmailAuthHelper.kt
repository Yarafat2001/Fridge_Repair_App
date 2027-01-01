package com.example.auth

import android.content.Context
import android.os.Build
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.auth.userProfileChangeRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

sealed class EmailAuthOutcome {
  data class Success(val user: FirebaseUser) : EmailAuthOutcome()
  data object ResetEmailSent : EmailAuthOutcome()
  data object UserNotFound : EmailAuthOutcome()
  data object WrongPassword : EmailAuthOutcome()
  data object EmailAlreadyInUse : EmailAuthOutcome()
  data object FirebaseUnavailable : EmailAuthOutcome()
  data class Failure(val message: String) : EmailAuthOutcome()
}

object EmailAuthHelper {

  fun isFirebaseAuthAvailable(context: Context): Boolean {
    if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) return false
    return runCatching { FirebaseApp.getApps(context.applicationContext).isNotEmpty() }.getOrDefault(false)
  }

  suspend fun signInWithEmail(
    context: Context,
    email: String,
    password: String,
  ): EmailAuthOutcome {
    if (!isFirebaseAuthAvailable(context)) return EmailAuthOutcome.FirebaseUnavailable
    return try {
      val result = Firebase.auth.signInWithEmailAndPassword(email.trim(), password).await()
      val user = result.user
      if (user != null) {
        EmailAuthOutcome.Success(user)
      } else {
        EmailAuthOutcome.Failure("Authentication succeeded but user is unavailable.")
      }
    } catch (e: CancellationException) {
      throw e
    } catch (_: FirebaseAuthInvalidUserException) {
      EmailAuthOutcome.UserNotFound
    } catch (_: FirebaseAuthInvalidCredentialsException) {
      EmailAuthOutcome.WrongPassword
    } catch (_: IllegalStateException) {
      EmailAuthOutcome.FirebaseUnavailable
    } catch (e: Exception) {
      EmailAuthOutcome.Failure(e.localizedMessage ?: "Email sign-in failed")
    }
  }

  suspend fun createAccountWithEmail(
    context: Context,
    email: String,
    password: String,
    displayName: String,
  ): EmailAuthOutcome {
    if (!isFirebaseAuthAvailable(context)) return EmailAuthOutcome.FirebaseUnavailable
    return try {
      val result = Firebase.auth.createUserWithEmailAndPassword(email.trim(), password).await()
      val user = result.user
      if (user != null) {
        val cleanName = displayName.trim()
        if (cleanName.isNotEmpty()) {
          runCatching {
            user.updateProfile(userProfileChangeRequest { this.displayName = cleanName }).await()
          }
        }
        EmailAuthOutcome.Success(user)
      } else {
        EmailAuthOutcome.Failure("Account created but user is unavailable.")
      }
    } catch (e: CancellationException) {
      throw e
    } catch (_: FirebaseAuthUserCollisionException) {
      EmailAuthOutcome.EmailAlreadyInUse
    } catch (_: IllegalStateException) {
      EmailAuthOutcome.FirebaseUnavailable
    } catch (e: Exception) {
      EmailAuthOutcome.Failure(e.localizedMessage ?: "Account creation failed")
    }
  }

  suspend fun sendPasswordReset(
    context: Context,
    email: String,
  ): EmailAuthOutcome {
    if (!isFirebaseAuthAvailable(context)) return EmailAuthOutcome.FirebaseUnavailable
    return try {
      Firebase.auth.sendPasswordResetEmail(email.trim()).await()
      EmailAuthOutcome.ResetEmailSent
    } catch (e: CancellationException) {
      throw e
    } catch (_: FirebaseAuthInvalidUserException) {
      EmailAuthOutcome.UserNotFound
    } catch (_: IllegalStateException) {
      EmailAuthOutcome.FirebaseUnavailable
    } catch (e: Exception) {
      EmailAuthOutcome.Failure(e.localizedMessage ?: "Failed to send password reset email")
    }
  }
}
