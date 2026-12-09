package com.lerchenflo.hufly.server.notification.sender

import com.google.auth.oauth2.GoogleCredentials
import com.google.auth.oauth2.ServiceAccountCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.AndroidNotification
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingException
import com.google.firebase.messaging.Message
import com.google.firebase.messaging.MessagingErrorCode
import com.google.firebase.messaging.Notification
import com.lerchenflo.hufly.server.notification.model.PushMessage
import com.lerchenflo.hufly.server.notification.model.PushPlatform
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.io.File

/**
 * Android via FCM. Sent as a notification message, not data-only like SchneaggchatV3server, so the system shows it
 * even when the app is not running; high priority on the app's channel [CHANNEL_ID]. Off without a credentials file.
 */
@Component
class FcmPushSender(@Value("\${push.fcm.credentials-file:}") credentialsFile: String) : PlatformPushSender {
    override val platform = PushPlatform.ANDROID
    private val log = LoggerFactory.getLogger(javaClass)

    private val messaging: FirebaseMessaging? = if (credentialsFile.isBlank() || !File(credentialsFile).isFile) {
        log.warn("FCM off: no credentials file (push.fcm.credentials-file)")
        null
    } else try {
        val credentials = File(credentialsFile).inputStream().use(GoogleCredentials::fromStream)
        // Firebase reads the project from a service account only when it sends; set it so the log shows it at startup.
        val projectId = (credentials as? ServiceAccountCredentials)?.projectId
        val options = FirebaseOptions.builder().setCredentials(credentials).apply { if (projectId != null) setProjectId(projectId) }.build()
        val app = FirebaseApp.getApps().firstOrNull { it.name == APP_NAME } ?: FirebaseApp.initializeApp(options, APP_NAME)
        FirebaseMessaging.getInstance(app).also { log.info("FCM loaded (project {})", options.projectId) }
    } catch (e: Exception) {
        log.error("FCM off: loading {} failed: {}", credentialsFile, e.message)
        null
    }

    /** `setToken` also takes Firebase installation ids during FCM's transition; moving to `setFid` is in TODO.md. */
    @Suppress("DEPRECATION")
    override fun send(token: String, message: PushMessage): PushResult {
        val messaging = messaging ?: return PushResult.FAILED
        val fcmMessage = Message.builder()
            .setToken(token)
            .setNotification(Notification.builder().setTitle(message.title).setBody(message.body).build())
            .putAllData(message.data)
            .setAndroidConfig(
                AndroidConfig.builder()
                    .setPriority(AndroidConfig.Priority.HIGH)
                    .setNotification(AndroidNotification.builder().setChannelId(CHANNEL_ID).setSound("default").build())
                    .build()
            )
            .build()
        return try {
            messaging.send(fcmMessage)
            PushResult.SENT
        } catch (e: FirebaseMessagingException) {
            log.warn("FCM send failed: {} {}", e.messagingErrorCode, e.message)
            fcmResult(e.messagingErrorCode)
        }
    }

    companion object {
        const val CHANNEL_ID = "hufly_default"
        private const val APP_NAME = "hufly"
    }
}

/** INVALID_ARGUMENT keeps the token: FCM also answers it for a broken message, which would wipe every token it reached. */
internal fun fcmResult(code: MessagingErrorCode?): PushResult = when (code) {
    MessagingErrorCode.UNREGISTERED, MessagingErrorCode.SENDER_ID_MISMATCH -> PushResult.INVALID_TOKEN
    else -> PushResult.FAILED
}
