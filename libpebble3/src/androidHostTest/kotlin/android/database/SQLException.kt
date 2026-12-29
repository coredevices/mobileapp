package android.database

/** The host's stub of this drops the message, which Room's upsert needs to recognise a conflict. */
open class SQLException @JvmOverloads constructor(message: String? = null, cause: Throwable? = null) : RuntimeException(message, cause)
