package es.pile.core.utils

import es.pile.core.ui.util.UiText

/**
 * Helper interface for managing system notifications related to file or model downloads.
 * Provides methods to display progress, success, and error states to the user.
 */
interface DownloadNotificationHelper {
    
    /**
     * Displays or updates a persistent progress notification for an ongoing download.
     *
     * @param id The unique identifier for this notification.
     * @param title The title to display in the notification.
     * @param progress The current download progress as a percentage (0 to 100).
     */
    fun showProgress(id: Int, title: UiText, progress: Int)
    
    /**
     * Displays a success notification indicating that a download has finished.
     *
     * @param id The unique identifier for this notification.
     * @param title The title to display in the notification.
     */
    fun showSuccess(id: Int, title: UiText)
    
    /**
     * Displays an error notification indicating that a download has failed.
     *
     * @param id The unique identifier for this notification.
     * @param title The title to display in the notification.
     * @param error The error message or description to display.
     */
    fun showError(id: Int, title: UiText, error: UiText)
    
    /**
     * Cancels and dismisses the specified notification.
     *
     * @param id The unique identifier of the notification to dismiss.
     */
    fun cancel(id: Int)
}
