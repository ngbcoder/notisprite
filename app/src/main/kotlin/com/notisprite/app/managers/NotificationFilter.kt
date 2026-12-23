package com.notisprite.app.managers

/** Why a notification was filtered out, or null when it is accepted. */
enum class NotificationRejection {
    OWN_APP,
    DENY_LISTED,
    NOT_ALLOW_LISTED,
    ONGOING,
    GROUP_SUMMARY,
    EMPTY_CONTENT,
}

/**
 * Allow/deny configuration for [NotificationFilter].
 *
 * An empty [allowedPackages] means "allow every package not denied"; a
 * non-empty allow list restricts sprites to those packages, with
 * [deniedPackages] always winning. M2 ships the mechanism with empty lists;
 * persisting user choices is settings work in M5/M6.
 */
data class NotificationFilterConfig(
    val ownPackageName: String,
    val allowedPackages: Set<String> = emptySet(),
    val deniedPackages: Set<String> = emptySet(),
)

/** The raw fields filtering needs, extracted from a `StatusBarNotification`. */
data class NotificationFilterInput(
    val packageName: String,
    val isOngoing: Boolean,
    val isGroupSummary: Boolean,
    val title: String?,
    val text: String?,
)

/**
 * Decides which notifications become sprites (milestone M2). Pure logic over
 * [NotificationFilterInput] so it can be unit-tested without Android objects.
 */
class NotificationFilter(
    private val config: NotificationFilterConfig,
) {
    /** Returns the rejection reason, or null if the notification should be shown. */
    fun rejectionReason(input: NotificationFilterInput): NotificationRejection? =
        when {
            input.packageName == config.ownPackageName -> {
                NotificationRejection.OWN_APP
            }

            input.packageName in config.deniedPackages -> {
                NotificationRejection.DENY_LISTED
            }

            config.allowedPackages.isNotEmpty() && input.packageName !in config.allowedPackages -> {
                NotificationRejection.NOT_ALLOW_LISTED
            }

            input.isOngoing -> {
                NotificationRejection.ONGOING
            }

            input.isGroupSummary -> {
                NotificationRejection.GROUP_SUMMARY
            }

            input.title.isNullOrBlank() && input.text.isNullOrBlank() -> {
                NotificationRejection.EMPTY_CONTENT
            }

            else -> {
                null
            }
        }

    fun shouldAccept(input: NotificationFilterInput): Boolean = rejectionReason(input) == null
}
