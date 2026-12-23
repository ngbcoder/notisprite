package com.notisprite.app.managers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationFilterTest {
    private val config =
        NotificationFilterConfig(
            ownPackageName = OWN_PACKAGE,
            allowedPackages = setOf("com.chat.app", "com.mail.app"),
            deniedPackages = setOf("com.noisy.app"),
        )
    private val filter = NotificationFilter(config)

    private fun input(
        packageName: String = "com.chat.app",
        isOngoing: Boolean = false,
        isGroupSummary: Boolean = false,
        title: String? = "Hello",
        text: String? = "You have a message",
    ) = NotificationFilterInput(packageName, isOngoing, isGroupSummary, title, text)

    @Test
    fun acceptsAllowListedNotificationWithContent() {
        assertNull(filter.rejectionReason(input()))
        assertTrue(filter.shouldAccept(input()))
    }

    @Test
    fun rejectsOwnAppNotifications() {
        assertEquals(
            NotificationRejection.OWN_APP,
            filter.rejectionReason(input(packageName = OWN_PACKAGE)),
        )
    }

    @Test
    fun rejectsDenyListedEvenWhenAllowListed() {
        val denyFilter =
            NotificationFilter(
                NotificationFilterConfig(
                    ownPackageName = OWN_PACKAGE,
                    allowedPackages = setOf("com.noisy.app"),
                    deniedPackages = setOf("com.noisy.app"),
                ),
            )
        assertEquals(
            NotificationRejection.DENY_LISTED,
            denyFilter.rejectionReason(input(packageName = "com.noisy.app")),
        )
    }

    @Test
    fun rejectsPackagesOutsideNonEmptyAllowList() {
        assertEquals(
            NotificationRejection.NOT_ALLOW_LISTED,
            filter.rejectionReason(input(packageName = "com.other.app")),
        )
    }

    @Test
    fun emptyAllowListAllowsAnyPackageNotDenied() {
        val openFilter = NotificationFilter(NotificationFilterConfig(ownPackageName = OWN_PACKAGE))
        assertTrue(openFilter.shouldAccept(input(packageName = "com.anything.app")))
        assertFalse(openFilter.shouldAccept(input(packageName = OWN_PACKAGE)))
    }

    @Test
    fun rejectsOngoingAndGroupSummary() {
        assertEquals(
            NotificationRejection.ONGOING,
            filter.rejectionReason(input(isOngoing = true)),
        )
        assertEquals(
            NotificationRejection.GROUP_SUMMARY,
            filter.rejectionReason(input(isGroupSummary = true)),
        )
    }

    @Test
    fun rejectsEmptyContentButAcceptsTitleOnlyOrTextOnly() {
        assertEquals(
            NotificationRejection.EMPTY_CONTENT,
            filter.rejectionReason(input(title = null, text = null)),
        )
        assertEquals(
            NotificationRejection.EMPTY_CONTENT,
            filter.rejectionReason(input(title = " ", text = "")),
        )
        assertTrue(filter.shouldAccept(input(title = "Hello", text = null)))
        assertTrue(filter.shouldAccept(input(title = null, text = "Body")))
    }

    private companion object {
        const val OWN_PACKAGE = "com.notisprite.app"
    }
}
