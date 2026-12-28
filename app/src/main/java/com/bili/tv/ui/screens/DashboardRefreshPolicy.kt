package com.bili.tv.ui.screens

internal fun dashboardRailNeedsRefresh(
    lastSuccessfulAt: Long?,
    genuineEntry: Boolean, manual: Boolean, dirty: Boolean,
): Boolean {
    if (manual || dirty || lastSuccessfulAt == null) return true
    // As on the Bangumi tab, entering asks the shared repository to refresh. Its
    // own cache is authoritative; a preview timestamp must not hide stale data.
    return genuineEntry
}
