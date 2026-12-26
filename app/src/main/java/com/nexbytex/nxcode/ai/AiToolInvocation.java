package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * One tool call: the target tool id plus flat string arguments. Arguments are
 * plain strings at this boundary (JSON parsing happens inside a future agent
 * layer); tools validate their own required keys.
 */
public final class AiToolInvocation {

    private final String toolId;
    private final Map<String, String> arguments;

    public AiToolInvocation(@NonNull String toolId, @Nullable Map<String, String> arguments) {
        String id = Objects.requireNonNull(toolId, "toolId").trim();
        if (id.isEmpty()) {
            throw new IllegalArgumentException("toolId must not be blank");
        }
        this.toolId = id;
        Map<String, String> copy = new LinkedHashMap<>();
        if (arguments != null) {
            for (Map.Entry<String, String> entry : arguments.entrySet()) {
                copy.put(Objects.requireNonNull(entry.getKey(), "argument key"),
                        entry.getValue() == null ? "" : entry.getValue());
            }
        }
        this.arguments = Collections.unmodifiableMap(copy);
    }

    @NonNull
    public static AiToolInvocation of(@NonNull String toolId) {
        return new AiToolInvocation(toolId, null);
    }

    @NonNull
    public String getToolId() {
        return toolId;
    }

    @NonNull
    public Map<String, String> getArguments() {
        return arguments;
    }

    /** Argument value; {@code null} when the key is absent. */
    @Nullable
    public String getArgument(@NonNull String key) {
        return arguments.get(key);
    }

    @NonNull
    @Override
    public String toString() {
        return "AiToolInvocation{toolId=" + toolId + ", argumentKeys=" + arguments.keySet() + "}";
    }
}
