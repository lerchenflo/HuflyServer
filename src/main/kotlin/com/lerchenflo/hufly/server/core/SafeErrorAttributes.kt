package com.lerchenflo.hufly.server.core

import org.springframework.boot.web.error.ErrorAttributeOptions
import org.springframework.boot.webmvc.error.DefaultErrorAttributes
import org.springframework.stereotype.Component
import org.springframework.web.context.request.WebRequest
import org.springframework.web.server.ResponseStatusException

/**
 * Error bodies keep the reasons the server wrote (`ResponseStatusException`, shown by the app), but a 5xx from an
 * exception nobody handled gets a generic message: its text comes from libraries or Mongo and may hold internals or data.
 */
@Component
class SafeErrorAttributes : DefaultErrorAttributes() {
    override fun getErrorAttributes(webRequest: WebRequest, options: ErrorAttributeOptions): MutableMap<String, Any?> {
        val attributes = super.getErrorAttributes(webRequest, options)
        val status = attributes["status"] as? Int ?: return attributes
        if (status >= 500 && "message" in attributes && getError(webRequest) !is ResponseStatusException) {
            attributes["message"] = "Internal Server Error"
        }
        return attributes
    }
}
