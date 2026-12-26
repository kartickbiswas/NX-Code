package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;
import java.util.Set;

/**
 * The single gateway for invoking agent tools. Check order (each step returns a
 * structured failure and stops before any tool code runs):
 *
 * <ol>
 *   <li>unknown tool id → {@link AiErrorCode#TOOL_NOT_FOUND}</li>
 *   <li>any required permission not granted → {@link AiErrorCode#PERMISSION_DENIED}
 *       (the tool's {@code execute} is <b>never</b> invoked)</li>
 *   <li>tool unavailable → {@link AiErrorCode#TOOL_UNAVAILABLE}</li>
 *   <li>tool threw → {@link AiErrorCode#EXECUTION_FAILED}, message/detail
 *       sanitized by {@link AiErrors} so exceptions cannot leak secrets</li>
 * </ol>
 *
 * <p>This milestone registers no real tools: the runner enforces the contract
 * for future implementations and is the place where agent permissions are
 * actually enforced (AGENTS.md §23).</p>
 */
public final class AiToolRunner {

    private final AiToolRegistry registry;

    public AiToolRunner(@NonNull AiToolRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Invokes a tool after all permission checks. Never throws for tool-level
     * problems — failures come back as {@code AiToolResult.failure(...)}.
     */
    @NonNull
    public AiToolResult invoke(@NonNull AiToolInvocation invocation,
                               @NonNull AiToolPermissionPolicy policy) {
        Objects.requireNonNull(invocation, "invocation");
        Objects.requireNonNull(policy, "policy");

        AiTool tool = registry.find(invocation.getToolId());
        if (tool == null) {
            return AiToolResult.failure(AiError.of(AiErrorCode.TOOL_NOT_FOUND,
                    "No tool registered with id \"" + invocation.getToolId() + "\""));
        }

        AiError denial = findDenial(tool.getRequiredPermissions(), policy);
        if (denial != null) {
            return AiToolResult.failure(denial);
        }

        if (!tool.isAvailable()) {
            return AiToolResult.failure(AiError.of(AiErrorCode.TOOL_UNAVAILABLE,
                    "Tool \"" + tool.getId() + "\" is not available"));
        }

        try {
            AiToolResult result = tool.execute(invocation);
            if (result == null) {
                return AiToolResult.failure(AiError.of(AiErrorCode.EXECUTION_FAILED,
                        "Tool \"" + tool.getId() + "\" returned no result"));
            }
            return result;
        } catch (RuntimeException failure) {
            return AiToolResult.failure(AiError.wrap(AiErrorCode.EXECUTION_FAILED,
                    "Tool \"" + tool.getId() + "\" failed", failure));
        }
    }

    /** First ungranted permission as a structured error, or {@code null} when all are granted. */
    @Nullable
    private AiError findDenial(@Nullable Set<AiToolPermission> required,
                               @NonNull AiToolPermissionPolicy policy) {
        if (required == null || required.isEmpty()) {
            return null;
        }
        for (AiToolPermission permission : required) {
            if (permission == null || !policy.isGranted(permission)) {
                String id = permission == null ? "<null>" : permission.getId();
                return AiError.of(AiErrorCode.PERMISSION_DENIED,
                        "Missing tool permission: \"" + id + "\" — grant it to continue");
            }
        }
        return null;
    }
}
