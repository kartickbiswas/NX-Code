package com.nexbytex.nxcode.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TimeFormatterTest {

    private static final long MINUTE = 60_000L;
    private static final long HOUR = 3_600_000L;
    private static final long DAY = 86_400_000L;
    private static final long NOW = 1_700_000_000_000L;

    @Test
    public void lessThanOneMinuteIsJustNow() {
        TimeFormatter.Result result = TimeFormatter.format(NOW - 30_000L, NOW);
        assertEquals(TimeFormatter.Unit.JUST_NOW, result.getUnit());
        assertEquals(0, result.getAmount());
        assertEquals(NOW - 30_000L, result.getTimestamp());
    }

    @Test
    public void oneMinuteIsMinutes() {
        TimeFormatter.Result result = TimeFormatter.format(NOW - MINUTE, NOW);
        assertEquals(TimeFormatter.Unit.MINUTES, result.getUnit());
        assertEquals(1, result.getAmount());
    }

    @Test
    public void fiftyNineMinutesIsMinutes() {
        TimeFormatter.Result result = TimeFormatter.format(NOW - 59 * MINUTE, NOW);
        assertEquals(TimeFormatter.Unit.MINUTES, result.getUnit());
        assertEquals(59, result.getAmount());
    }

    @Test
    public void oneHourIsHours() {
        TimeFormatter.Result result = TimeFormatter.format(NOW - HOUR, NOW);
        assertEquals(TimeFormatter.Unit.HOURS, result.getUnit());
        assertEquals(1, result.getAmount());
    }

    @Test
    public void twentyThreeHoursIsHours() {
        TimeFormatter.Result result = TimeFormatter.format(NOW - 23 * HOUR, NOW);
        assertEquals(TimeFormatter.Unit.HOURS, result.getUnit());
        assertEquals(23, result.getAmount());
    }

    @Test
    public void exactlyOneDayIsYesterday() {
        TimeFormatter.Result result = TimeFormatter.format(NOW - DAY, NOW);
        assertEquals(TimeFormatter.Unit.YESTERDAY, result.getUnit());
        assertEquals(1, result.getAmount());
    }

    @Test
    public void severalDaysIsDays() {
        TimeFormatter.Result result = TimeFormatter.format(NOW - 5 * DAY, NOW);
        assertEquals(TimeFormatter.Unit.DAYS, result.getUnit());
        assertEquals(5, result.getAmount());
    }

    @Test
    public void sixDaysIsDays() {
        TimeFormatter.Result result = TimeFormatter.format(NOW - 6 * DAY, NOW);
        assertEquals(TimeFormatter.Unit.DAYS, result.getUnit());
        assertEquals(6, result.getAmount());
    }

    @Test
    public void sevenDaysIsDate() {
        TimeFormatter.Result result = TimeFormatter.format(NOW - 7 * DAY, NOW);
        assertEquals(TimeFormatter.Unit.DATE, result.getUnit());
        assertEquals(NOW - 7 * DAY, result.getTimestamp());
    }

    @Test
    public void futureTimestampClampsToJustNow() {
        TimeFormatter.Result result = TimeFormatter.format(NOW + DAY, NOW);
        assertEquals(TimeFormatter.Unit.JUST_NOW, result.getUnit());
    }

    @Test
    public void isDeterministic() {
        long timestamp = NOW - 90 * MINUTE;
        TimeFormatter.Result a = TimeFormatter.format(timestamp, NOW);
        TimeFormatter.Result b = TimeFormatter.format(timestamp, NOW);
        assertEquals(a.getUnit(), b.getUnit());
        assertEquals(a.getAmount(), b.getAmount());
        assertTrue(a.getUnit() == TimeFormatter.Unit.HOURS);
    }
}
