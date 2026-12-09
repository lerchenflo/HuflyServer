package com.lerchenflo.hufly.server.notification.sender

import com.google.firebase.messaging.MessagingErrorCode
import kotlin.test.Test
import kotlin.test.assertEquals

/** Which FCM errors drop the stored push token (Android token or Firebase installation id). */
class FcmErrorMappingTest {

    @Test
    fun `unregistered and foreign tokens are dropped`() {
        assertEquals(PushResult.INVALID_TOKEN, fcmResult(MessagingErrorCode.UNREGISTERED))
        assertEquals(PushResult.INVALID_TOKEN, fcmResult(MessagingErrorCode.SENDER_ID_MISMATCH))
    }

    @Test
    fun `invalid argument keeps the token, since a broken message answers it too`() {
        assertEquals(PushResult.FAILED, fcmResult(MessagingErrorCode.INVALID_ARGUMENT))
    }

    @Test
    fun `other and unknown errors keep the token`() {
        assertEquals(PushResult.FAILED, fcmResult(MessagingErrorCode.UNAVAILABLE))
        assertEquals(PushResult.FAILED, fcmResult(MessagingErrorCode.QUOTA_EXCEEDED))
        assertEquals(PushResult.FAILED, fcmResult(null))
    }
}
