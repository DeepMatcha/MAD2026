package org.deepmatcha.mad.ui.sync

import android.content.Context

private const val SyncPrefsName = "moa_sync_prefs"
private const val KeyInitialCourseSelectionDone = "initial_course_selection_done"

internal fun hasCompletedInitialCourseSelection(context: Context): Boolean =
    context.getSharedPreferences(SyncPrefsName, Context.MODE_PRIVATE)
        .getBoolean(KeyInitialCourseSelectionDone, false)

internal fun markInitialCourseSelectionDone(context: Context) {
    context.getSharedPreferences(SyncPrefsName, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KeyInitialCourseSelectionDone, true)
        .apply()
}
