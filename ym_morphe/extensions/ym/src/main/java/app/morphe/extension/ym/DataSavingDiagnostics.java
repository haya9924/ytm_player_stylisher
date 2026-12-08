package app.morphe.extension.ym;

import android.util.Log;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fixed, low-volume diagnostics for data-saving decisions. The patch turns
 * logging on only when the opted-in diagnostics build invokes {@link #enable()};
 * otherwise every entry point returns immediately. Only constant text is
 * logged: no class names, object values, identifiers, urls or network access.
 * Every entry point swallows RuntimeExceptions so a diagnostic can never affect
 * playback or the admission policy.
 */
public final class DataSavingDiagnostics {
    private static final String TAG = "YmDataSaving";

    private static final int LOG_LIMIT = 8;

    private static final String PREFETCH_ENTRY_MESSAGE = "prefetch entry";
    private static final String PREFETCH_ADMITTED_MESSAGE = "eligible prefetch: admitted";
    private static final String PREFETCH_BLOCKED_MESSAGE = "eligible prefetch: blocked";
    private static final String RESTORE_SUBMITTED_MESSAGE = "restore follow-up: submitted";
    private static final String RESTORE_SKIPPED_MESSAGE = "restore follow-up: skipped";
    private static final String HINT_INACTIVE_MESSAGE = "cache indicator: retention off";
    private static final String HINT_NOT_QUALIFIED_MESSAGE = "cache indicator: track not qualified";
    private static final String HINT_NOT_CACHED_MESSAGE = "cache indicator: not held in cache";
    private static final String HINT_INELIGIBLE_MESSAGE = "cache indicator: not audio only";
    private static final String HINT_ACTIVE_MESSAGE = "cache indicator: retained steady";
    private static final String HINT_STARTED_MESSAGE = "cache indicator: retention started";
    private static final String HINT_NO_SPACE_MESSAGE = "cache indicator: no room on the page";
    private static final String HINT_MENU_MISSING_MESSAGE = "cache indicator: menu missing";
    private static final String HINT_MENU_HIDDEN_MESSAGE = "cache indicator: menu hidden";
    private static final String HINT_MENU_ALPHA_MESSAGE = "cache indicator: menu transparent";
    private static final String HINT_MENU_CLIPPED_MESSAGE = "cache indicator: menu clipped";
    private static final String HINT_PAGE_HIDDEN_MESSAGE = "cache indicator: page hidden";

    private static final AtomicInteger prefetchEntryLogs = new AtomicInteger();
    private static final AtomicInteger prefetchAdmittedLogs = new AtomicInteger();
    private static final AtomicInteger prefetchBlockedLogs = new AtomicInteger();
    private static final AtomicInteger restoreSubmittedLogs = new AtomicInteger();
    private static final AtomicInteger restoreSkippedLogs = new AtomicInteger();
    private static final AtomicInteger hintInactiveLogs = new AtomicInteger();
    private static final AtomicInteger hintNotQualifiedLogs = new AtomicInteger();
    private static final AtomicInteger hintNotCachedLogs = new AtomicInteger();
    private static final AtomicInteger hintIneligibleLogs = new AtomicInteger();
    private static final AtomicInteger hintActiveLogs = new AtomicInteger();
    private static final AtomicInteger hintStartedLogs = new AtomicInteger();
    private static final AtomicInteger hintNoSpaceLogs = new AtomicInteger();
    private static final AtomicInteger hintMenuMissingLogs = new AtomicInteger();
    private static final AtomicInteger hintMenuHiddenLogs = new AtomicInteger();
    private static final AtomicInteger hintMenuAlphaLogs = new AtomicInteger();
    private static final AtomicInteger hintMenuClippedLogs = new AtomicInteger();
    private static final AtomicInteger hintPageHiddenLogs = new AtomicInteger();

    private DataSavingDiagnostics() {}

    private static volatile boolean enabled;

    /** Application startup hook in diagnostics builds only. */
    public static synchronized void enable() {
        if (enabled) return;
        enabled = true;
        try {
            Log.i(TAG, "diagnostics enabled");
        } catch (RuntimeException ignored) {
            // Diagnostics must never disturb playback.
        }
    }

    /** Records admission entry before any eligibility check, logged at most 8 times. */
    public static void onPrefetchEntry() {
        if (!enabled) return;
        try {
            if (prefetchEntryLogs.getAndUpdate(value -> Math.min(value + 1, LOG_LIMIT))
                    < LOG_LIMIT) {
                Log.d(TAG, PREFETCH_ENTRY_MESSAGE);
            }
        } catch (RuntimeException ignored) {
            // Diagnostics must never disturb playback.
        }
    }

    /**
     * Records the admission decision for an already eligible prefetch request,
     * logged at most 8 times per outcome. The caller has already filtered requests
     * outside its index, so nothing else is inspected here.
     */
    public static void onEligiblePrefetch(boolean allowed) {
        if (!enabled) return;
        try {
            AtomicInteger count = allowed ? prefetchAdmittedLogs : prefetchBlockedLogs;
            if (count.getAndUpdate(value -> Math.min(value + 1, LOG_LIMIT)) < LOG_LIMIT) {
                Log.d(TAG, allowed ? PREFETCH_ADMITTED_MESSAGE : PREFETCH_BLOCKED_MESSAGE);
            }
        } catch (RuntimeException ignored) {
            // Diagnostics must never disturb playback.
        }
    }

    /** Records a submitted restore follow-up, logged at most 8 times. */
    public static void onRestoreFollowupSubmitted() {
        if (!enabled) return;
        try {
            if (restoreSubmittedLogs.getAndUpdate(value -> Math.min(value + 1, LOG_LIMIT))
                    < LOG_LIMIT) {
                Log.d(TAG, RESTORE_SUBMITTED_MESSAGE);
            }
        } catch (RuntimeException ignored) {
            // Diagnostics must never disturb playback.
        }
    }

    /** Records a skipped restore follow-up, logged at most 8 times. */
    public static void onRestoreFollowupSkipped() {
        if (!enabled) return;
        try {
            if (restoreSkippedLogs.getAndUpdate(value -> Math.min(value + 1, LOG_LIMIT))
                    < LOG_LIMIT) {
                Log.d(TAG, RESTORE_SKIPPED_MESSAGE);
            }
        } catch (RuntimeException ignored) {
            // Diagnostics must never disturb playback.
        }
    }

    /**
     * Records the resolved state of the cache mark, logged at most 8 times per class. Only the
     * classification is reported, never the track, account, key or cache contents.
     */
    public static void onCacheIndicator(int state) {
        if (!enabled) return;
        try {
            AtomicInteger count;
            String message;
            if (state == NativeCacheRetention.RETENTION_JUST_STARTED) {
                count = hintStartedLogs;
                message = HINT_STARTED_MESSAGE;
            } else if (state == NativeCacheRetention.RETENTION_ACTIVE) {
                count = hintActiveLogs;
                message = HINT_ACTIVE_MESSAGE;
            } else if (state == NativeCacheRetention.RETENTION_INELIGIBLE) {
                count = hintIneligibleLogs;
                message = HINT_INELIGIBLE_MESSAGE;
            } else if (state == NativeCacheRetention.RETENTION_NOT_CACHED) {
                count = hintNotCachedLogs;
                message = HINT_NOT_CACHED_MESSAGE;
            } else if (state == NativeCacheRetention.RETENTION_NOT_QUALIFIED) {
                count = hintNotQualifiedLogs;
                message = HINT_NOT_QUALIFIED_MESSAGE;
            } else if (state == NativeCacheRetention.RETENTION_INACTIVE) {
                count = hintInactiveLogs;
                message = HINT_INACTIVE_MESSAGE;
            } else if (state == CacheSavedIndicator.LAYOUT_NO_SPACE) {
                count = hintNoSpaceLogs;
                message = HINT_NO_SPACE_MESSAGE;
            } else if (state == CacheSavedIndicator.LAYOUT_MENU_MISSING) {
                count = hintMenuMissingLogs;
                message = HINT_MENU_MISSING_MESSAGE;
            } else if (state == CacheSavedIndicator.LAYOUT_MENU_HIDDEN) {
                count = hintMenuHiddenLogs;
                message = HINT_MENU_HIDDEN_MESSAGE;
            } else if (state == CacheSavedIndicator.LAYOUT_MENU_ALPHA) {
                count = hintMenuAlphaLogs;
                message = HINT_MENU_ALPHA_MESSAGE;
            } else if (state == CacheSavedIndicator.LAYOUT_MENU_CLIPPED) {
                count = hintMenuClippedLogs;
                message = HINT_MENU_CLIPPED_MESSAGE;
            } else if (state == CacheSavedIndicator.LAYOUT_PAGE_HIDDEN) {
                count = hintPageHiddenLogs;
                message = HINT_PAGE_HIDDEN_MESSAGE;
            } else {
                return;
            }
            if (count.getAndUpdate(value -> Math.min(value + 1, LOG_LIMIT)) < LOG_LIMIT) {
                Log.d(TAG, message);
            }
        } catch (RuntimeException ignored) {
            // Diagnostics must never disturb the player.
        }
    }
}
