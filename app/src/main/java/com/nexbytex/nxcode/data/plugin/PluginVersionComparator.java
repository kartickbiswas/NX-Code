package com.nexbytex.nxcode.data.plugin;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.math.BigInteger;

/**
 * Ordering for manifest version strings of the form {@code major.minor.patch} with an
 * optional prerelease/build suffix. Used only to decide whether a package is a downgrade;
 * invalid or unparsable versions compare as equal so they never block a repair install.
 */
public final class PluginVersionComparator {

    /** Returns a negative value, zero, or a positive value for left vs right. */
    public int compare(@NonNull String left, @NonNull String right) {
        Version a = parse(left);
        Version b = parse(right);
        if (a == null || b == null) {
            return 0;
        }
        int core = a.major.compareTo(b.major);
        if (core != 0) {
            return core;
        }
        core = a.minor.compareTo(b.minor);
        if (core != 0) {
            return core;
        }
        core = a.patch.compareTo(b.patch);
        if (core != 0) {
            return core;
        }
        return compareSuffix(a.suffix, b.suffix);
    }

    /** True when {@code candidate} is strictly older than {@code installed}. */
    public boolean isDowngrade(@NonNull String candidate, @NonNull String installed) {
        return compare(candidate, installed) < 0;
    }

    private int compareSuffix(@NonNull String left, @NonNull String right) {
        if (left.equals(right)) {
            return 0;
        }
        if (left.isEmpty()) {
            return 1;
        }
        if (right.isEmpty()) {
            return -1;
        }
        String[] a = left.replaceFirst("^[.-]", "").split("[.-]");
        String[] b = right.replaceFirst("^[.-]", "").split("[.-]");
        int count = Math.min(a.length, b.length);
        for (int i = 0; i < count; i++) {
            int part = comparePart(a[i], b[i]);
            if (part != 0) {
                return part;
            }
        }
        return Integer.compare(a.length, b.length);
    }

    private int comparePart(@NonNull String left, @NonNull String right) {
        boolean leftNumeric = left.matches("\\d+");
        boolean rightNumeric = right.matches("\\d+");
        if (leftNumeric && rightNumeric) {
            return new BigInteger(left).compareTo(new BigInteger(right));
        }
        if (leftNumeric) {
            return -1;
        }
        if (rightNumeric) {
            return 1;
        }
        return left.compareTo(right);
    }

    @Nullable
    private Version parse(@NonNull String value) {
        int first = value.indexOf('.');
        int second = first < 0 ? -1 : value.indexOf('.', first + 1);
        if (first <= 0 || second <= first + 1) {
            return null;
        }
        String major = value.substring(0, first);
        String minor = value.substring(first + 1, second);
        int patchEnd = second + 1;
        while (patchEnd < value.length() && Character.isDigit(value.charAt(patchEnd))) {
            patchEnd++;
        }
        String patch = value.substring(second + 1, patchEnd);
        String suffix = value.substring(patchEnd);
        if (!major.matches("\\d+") || !minor.matches("\\d+")
                || !patch.matches("\\d+")) {
            return null;
        }
        if (!suffix.isEmpty() && suffix.charAt(0) != '-' && suffix.charAt(0) != '.') {
            return null;
        }
        try {
            return new Version(new BigInteger(major), new BigInteger(minor),
                    new BigInteger(patch), suffix);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static final class Version {
        private final BigInteger major;
        private final BigInteger minor;
        private final BigInteger patch;
        private final String suffix;

        Version(BigInteger major, BigInteger minor, BigInteger patch, String suffix) {
            this.major = major;
            this.minor = minor;
            this.patch = patch;
            this.suffix = suffix;
        }
    }
}
