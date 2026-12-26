package com.nexbytex.nxcode.ui.common;

import android.content.res.Resources;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.model.WorkspaceStatus;
import com.nexbytex.nxcode.util.TimeFormatter;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Shared row/status text formatting for workspace lists and workspace detail screens. */
public final class RowText {

    private RowText() {
    }

    /** Human-readable label for a workspace status. */
    @NonNull
    public static String statusLabel(@NonNull WorkspaceStatus status, @NonNull Resources res) {
        return res.getString(WorkspaceStatusInfo.labelRes(status));
    }

    /** Relative timestamp label (e.g. {@code 5 min ago}) for list/detail display. */
    @NonNull
    public static String relativeTime(long timestamp, long now, @NonNull Resources res) {
        TimeFormatter.Result result = TimeFormatter.format(timestamp, now);
        switch (result.getUnit()) {
            case JUST_NOW:
                return res.getString(R.string.time_just_now);
            case MINUTES:
                return res.getString(R.string.time_minutes_ago, result.getAmount());
            case HOURS:
                return res.getQuantityString(R.plurals.time_hours_ago, result.getAmount(),
                        result.getAmount());
            case YESTERDAY:
                return res.getString(R.string.time_yesterday);
            case DAYS:
                return res.getQuantityString(R.plurals.time_days_ago, result.getAmount(),
                        result.getAmount());
            case DATE:
            default:
                SimpleDateFormat format =
                        new SimpleDateFormat(res.getString(R.string.time_date_format),
                                Locale.getDefault());
                return format.format(new Date(result.getTimestamp()));
        }
    }
}
