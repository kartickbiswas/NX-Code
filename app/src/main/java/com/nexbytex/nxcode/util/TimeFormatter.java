package com.nexbytex.nxcode.util;

import androidx.annotation.NonNull;

public final class TimeFormatter {

    public enum Unit {
        JUST_NOW,
        MINUTES,
        HOURS,
        YESTERDAY,
        DAYS,
        DATE
    }

    public static final class Result {

        private final Unit unit;
        private final int amount;
        private final long timestamp;

        Result(Unit unit, int amount, long timestamp) {
            this.unit = unit;
            this.amount = amount;
            this.timestamp = timestamp;
        }

        @NonNull
        public Unit getUnit() {
            return unit;
        }

        public int getAmount() {
            return amount;
        }

        public long getTimestamp() {
            return timestamp;
        }
    }

    private static final long MINUTE = 60_000L;
    private static final long HOUR = 3_600_000L;
    private static final long DAY = 86_400_000L;

    private TimeFormatter() {
    }

    @NonNull
    public static Result format(long timestamp, long now) {
        long diff = now - timestamp;
        if (diff < 0) {
            diff = 0;
        }
        if (diff < MINUTE) {
            return new Result(Unit.JUST_NOW, 0, timestamp);
        }
        if (diff < HOUR) {
            return new Result(Unit.MINUTES, (int) (diff / MINUTE), timestamp);
        }
        if (diff < DAY) {
            return new Result(Unit.HOURS, (int) (diff / HOUR), timestamp);
        }
        long days = diff / DAY;
        if (days == 1) {
            return new Result(Unit.YESTERDAY, 1, timestamp);
        }
        if (days < 7) {
            return new Result(Unit.DAYS, (int) days, timestamp);
        }
        return new Result(Unit.DATE, 0, timestamp);
    }
}
