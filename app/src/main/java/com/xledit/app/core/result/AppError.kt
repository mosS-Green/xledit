package com.xledit.app.core.result

sealed interface AppError {
    val message: String
    val details: String?

    data class Io(
        override val message: String,
        override val details: String? = null
    ) : AppError

    data class PermissionDenied(
        override val message: String = "Permission to access the file was denied or revoked.",
        override val details: String? = null
    ) : AppError

    data class Parse(
        override val message: String,
        override val details: String? = null
    ) : AppError

    data class FileTooLarge(
        override val message: String = "File too large for this device.",
        override val details: String? = null
    ) : AppError

    data class Network(
        override val message: String,
        override val details: String? = null
    ) : AppError

    data class AuthRequired(
        override val message: String = "Sign in with Google to access this private sheet.",
        override val details: String? = null
    ) : AppError

    data class AuthNotConfigured(
        override val message: String = "Google sign-in isn't set up. You can still open link-shared sheets, or export the file and share it to Google Sheets.",
        override val details: String? = null
    ) : AppError

    data class Validation(
        override val message: String,
        override val details: String? = null
    ) : AppError

    data class NotFound(
        override val message: String,
        override val details: String? = null
    ) : AppError

    data class Unexpected(
        override val message: String,
        override val details: String? = null
    ) : AppError
}
