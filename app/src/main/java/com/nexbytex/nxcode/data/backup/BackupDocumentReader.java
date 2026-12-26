package com.nexbytex.nxcode.data.backup;

import android.content.Context;
import android.net.Uri;

import androidx.annotation.NonNull;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Reads a backup document chosen through the system document picker. This is a one-shot
 * read of a user-selected {@code content://} document; nothing is retained or uploaded.
 */
public final class BackupDocumentReader {

    public static final long MAX_BYTES = 64L * 1024L * 1024L;

    public enum Status {
        OK,
        TOO_LARGE,
        UNREADABLE
    }

    public static final class Result {
        private final Status status;
        private final String content;

        private Result(@NonNull Status status, @NonNull String content) {
            this.status = status;
            this.content = content;
        }

        @NonNull
        public Status getStatus() {
            return status;
        }

        /** Empty unless {@link #getStatus()} is {@link Status#OK}. */
        @NonNull
        public String getContent() {
            return content;
        }
    }

    private BackupDocumentReader() {
    }

    @NonNull
    public static Result read(@NonNull Context context, @NonNull Uri uri) {
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) {
                return new Result(Status.UNREADABLE, "");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            long total = 0L;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > MAX_BYTES) {
                    return new Result(Status.TOO_LARGE, "");
                }
                out.write(buffer, 0, read);
            }
            return new Result(Status.OK,
                    new String(out.toByteArray(), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            return new Result(Status.UNREADABLE, "");
        }
    }
}
