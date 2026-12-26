package com.nexbytex.nxcode.ui.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/**
 * One entry in the agent progress list. Produced by the future AgentService;
 * the UI only renders it.
 */
public final class AgentActivity {

    public enum Type {
        STARTED,
        INSPECTING,
        READING_FILE,
        WRITING_FILE,
        RUNNING_COMMAND,
        RUNNING_TEST,
        ANALYZING_RESULT,
        WAITING_CONFIRMATION,
        COMPLETED,
        FAILED,
        STOPPED
    }

    public enum Status {
        PENDING,
        RUNNING,
        DONE,
        FAILED
    }

    private final Type type;
    private final String title;
    @Nullable
    private final String detail;
    private final Status status;
    private final long timestamp;

    public AgentActivity(@NonNull Type type, @NonNull String title,
                         @Nullable String detail, @NonNull Status status,
                         long timestamp) {
        this.type = type;
        this.title = title;
        this.detail = detail;
        this.status = status;
        this.timestamp = timestamp;
    }

    @NonNull
    public Type getType() {
        return type;
    }

    @NonNull
    public String getTitle() {
        return title;
    }

    @Nullable
    public String getDetail() {
        return detail;
    }

    @NonNull
    public Status getStatus() {
        return status;
    }

    public long getTimestamp() {
        return timestamp;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AgentActivity)) {
            return false;
        }
        AgentActivity other = (AgentActivity) o;
        return type == other.type
                && status == other.status
                && timestamp == other.timestamp
                && title.equals(other.title)
                && Objects.equals(detail, other.detail);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, title, detail, status, timestamp);
    }
}
