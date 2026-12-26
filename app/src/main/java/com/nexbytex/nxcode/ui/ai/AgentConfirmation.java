package com.nexbytex.nxcode.ui.ai;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * A proposed file change awaiting user confirmation. UI model only; applying
 * is deferred to the future AgentService through workspace/core APIs.
 */
public final class AgentConfirmation {

    private final String targetFile;
    private final List<String> changes;
    private final long timestamp;

    public AgentConfirmation(@NonNull String targetFile, @NonNull List<String> changes,
                             long timestamp) {
        this.targetFile = targetFile;
        this.changes = Collections.unmodifiableList(new ArrayList<>(changes));
        this.timestamp = timestamp;
    }

    @NonNull
    public String getTargetFile() {
        return targetFile;
    }

    @NonNull
    public List<String> getChanges() {
        return changes;
    }

    public long getTimestamp() {
        return timestamp;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AgentConfirmation)) {
            return false;
        }
        AgentConfirmation other = (AgentConfirmation) o;
        return timestamp == other.timestamp
                && targetFile.equals(other.targetFile)
                && changes.equals(other.changes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(targetFile, changes, timestamp);
    }
}
