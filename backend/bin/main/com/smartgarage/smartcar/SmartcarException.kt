package com.smartgarage.smartcar

/** A Smartcar-originated error, carried through to a clean HTTP response for the app. */
class SmartcarException(
    val statusCode: Int,
    val code: String?,
    message: String,
    val detail: String? = null,
) : RuntimeException(message)
