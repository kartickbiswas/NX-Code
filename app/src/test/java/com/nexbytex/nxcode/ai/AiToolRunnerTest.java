package com.nexbytex.nxcode.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The future tool boundary: registration, deny-by-default permissions, and the
 * guarantee that an ungranted tool never executes.
 */
public class AiToolRunnerTest {

    @Test
    public void grantedToolExecutesAndReturnsOutput() {
        FakeTool tool = new FakeTool("read_file",
                Collections.singleton(AiToolPermission.WORKSPACE_READ),
                true, "file contents", null);
        AiToolRegistry registry = registryWith(tool);
        DefaultAiToolPermissionPolicy policy = new DefaultAiToolPermissionPolicy();
        policy.grant(AiToolPermission.WORKSPACE_READ);

        AiToolResult result = new AiToolRunner(registry)
                .invoke(new AiToolInvocation("read_file",
                        Collections.singletonMap("path", "Main.java")), policy);

        assertTrue(result.isSuccess());
        assertEquals("file contents", result.getOutput());
        assertEquals(1, tool.executions);
    }

    @Test
    public void unknownToolFailsWithoutExecution() {
        AiToolRunner runner = new AiToolRunner(new AiToolRegistry());
        DefaultAiToolPermissionPolicy policy = new DefaultAiToolPermissionPolicy();
        policy.grant(AiToolPermission.WORKSPACE_READ);

        AiToolResult result = runner.invoke(AiToolInvocation.of("ghost_tool"), policy);

        assertFalse(result.isSuccess());
        assertEquals(AiErrorCode.TOOL_NOT_FOUND, result.getError().getCode());
    }

    @Test
    public void missingPermissionDeniesBeforeToolCodeRuns() {
        FakeTool tool = new FakeTool("write_file",
                Collections.singleton(AiToolPermission.WORKSPACE_WRITE),
                true, "written", null);
        AiToolRunner runner = new AiToolRunner(registryWith(tool));

        // Deny-by-default: fresh policy grants nothing.
        AiToolResult result = runner.invoke(AiToolInvocation.of("write_file"),
                new DefaultAiToolPermissionPolicy());

        assertFalse(result.isSuccess());
        assertEquals(AiErrorCode.PERMISSION_DENIED, result.getError().getCode());
        assertTrue("denial must name the permission",
                result.getError().getMessage().contains("workspace.write"));
        assertEquals("tool must never run without its permission", 0, tool.executions);
    }

    @Test
    public void allRequiredPermissionsMustBeGranted() {
        Set<AiToolPermission> required = new LinkedHashSet<>(Arrays.asList(
                AiToolPermission.WORKSPACE_READ, AiToolPermission.WORKSPACE_WRITE));
        FakeTool tool = new FakeTool("edit_file", required, true, "edited", null);
        AiToolRunner runner = new AiToolRunner(registryWith(tool));

        DefaultAiToolPermissionPolicy partial = new DefaultAiToolPermissionPolicy();
        partial.grant(AiToolPermission.WORKSPACE_READ);
        AiToolResult denied = runner.invoke(AiToolInvocation.of("edit_file"), partial);
        assertEquals(AiErrorCode.PERMISSION_DENIED, denied.getError().getCode());
        assertTrue(denied.getError().getMessage().contains("workspace.write"));
        assertEquals(0, tool.executions);

        partial.grant(AiToolPermission.WORKSPACE_WRITE);
        AiToolResult allowed = runner.invoke(AiToolInvocation.of("edit_file"), partial);
        assertTrue(allowed.isSuccess());
        assertEquals(1, tool.executions);
    }

    @Test
    public void unavailableToolFailsAfterPermissions() {
        FakeTool tool = new FakeTool("build_project", Collections.emptySet(),
                false, null, null);
        AiToolRunner runner = new AiToolRunner(registryWith(tool));

        AiToolResult result = runner.invoke(AiToolInvocation.of("build_project"),
                new DefaultAiToolPermissionPolicy());

        assertEquals(AiErrorCode.TOOL_UNAVAILABLE, result.getError().getCode());
        assertEquals(0, tool.executions);
    }

    @Test
    public void toolExceptionIsSanitizedIntoFailure() {
        FakeTool tool = new FakeTool("network_call", Collections.emptySet(),
                true, null, new IllegalStateException("failed with api_key=SUPERSECRET42"));
        AiToolRunner runner = new AiToolRunner(registryWith(tool));

        AiToolResult result = runner.invoke(AiToolInvocation.of("network_call"),
                new DefaultAiToolPermissionPolicy());

        assertFalse(result.isSuccess());
        assertEquals(AiErrorCode.EXECUTION_FAILED, result.getError().getCode());
        assertTrue(result.getError().getDetail().contains("IllegalStateException"));
        assertFalse("secrets must not leak through tool errors",
                result.getError().getDetail().contains("SUPERSECRET42"));
        assertEquals(1, tool.executions);
    }

    @Test
    public void toolReturningNullIsTreatedAsFailure() {
        FakeTool tool = new FakeTool("null_tool", Collections.emptySet(), true, null, null);
        tool.returnNull = true;
        AiToolRunner runner = new AiToolRunner(registryWith(tool));

        AiToolResult result = runner.invoke(AiToolInvocation.of("null_tool"),
                new DefaultAiToolPermissionPolicy());

        assertEquals(AiErrorCode.EXECUTION_FAILED, result.getError().getCode());
    }

    @Test
    public void defaultPolicyDeniesEverythingUntilGranted() {
        DefaultAiToolPermissionPolicy policy = new DefaultAiToolPermissionPolicy();
        for (AiToolPermission permission : AiToolPermission.values()) {
            assertFalse("deny by default: " + permission, policy.isGranted(permission));
        }

        policy.grant(AiToolPermission.TERMINAL_EXECUTE);
        assertTrue(policy.isGranted(AiToolPermission.TERMINAL_EXECUTE));
        assertFalse(policy.isGranted(AiToolPermission.NETWORK_ACCESS));

        policy.revoke(AiToolPermission.TERMINAL_EXECUTE);
        assertFalse(policy.isGranted(AiToolPermission.TERMINAL_EXECUTE));
        assertTrue(policy.getGranted().isEmpty());

        policy.grant(AiToolPermission.WORKSPACE_READ);
        policy.clear();
        assertFalse(policy.isGranted(AiToolPermission.WORKSPACE_READ));
        assertTrue(policy.getGranted().isEmpty());
    }

    @Test
    public void toolPermissionIdsParseLikePluginPermissions() {
        assertEquals(AiToolPermission.WORKSPACE_READ, AiToolPermission.fromId("workspace.read"));
        assertEquals(AiToolPermission.NETWORK_ACCESS, AiToolPermission.fromId("network.access"));
        assertEquals(null, AiToolPermission.fromId("does.not.exist"));
        assertEquals(null, AiToolPermission.fromId(null));
        assertTrue(AiToolPermission.isKnownId("terminal.execute"));
        assertFalse(AiToolPermission.isKnownId("arbitrary.code"));
    }

    @Test
    public void toolRegistryRejectsDuplicatesAndSupportsRemoval() {
        AiToolRegistry registry = new AiToolRegistry();
        FakeTool first = new FakeTool("t1", Collections.emptySet(), true, "a", null);
        FakeTool duplicate = new FakeTool("t1", Collections.emptySet(), true, "b", null);

        assertTrue(registry.register(first));
        assertFalse(registry.register(duplicate));
        assertFalse(registry.register(null));
        assertEquals(1, registry.size());
        assertTrue(registry.unregister("t1"));
        assertFalse(registry.unregister("t1"));
        assertFalse(registry.unregister(null));
        assertEquals(0, registry.size());
        assertEquals(0, registry.getTools().size());
    }

    @Test
    public void invocationValidatesIdAndExposesArguments() {
        try {
            new AiToolInvocation("   ", null);
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        AiToolInvocation invocation = new AiToolInvocation("  read_file  ",
                Collections.singletonMap("path", "A.java"));
        assertEquals("read_file", invocation.getToolId());
        assertEquals("A.java", invocation.getArgument("path"));
        assertEquals(null, invocation.getArgument("missing"));
        assertEquals(null, AiToolInvocation.of("x").getArgument("any"));
        try {
            invocation.getArguments().put("y", "z");
            fail("expected UnsupportedOperationException");
        } catch (UnsupportedOperationException expected) {
            // expected
        }
    }

    // ------------------------------------------------------------------ helpers

    private static AiToolRegistry registryWith(AiTool tool) {
        AiToolRegistry registry = new AiToolRegistry();
        assertTrue(registry.register(tool));
        return registry;
    }

    /** Configurable tool that counts executions. */
    private static final class FakeTool implements AiTool {

        private final String id;
        private final Set<AiToolPermission> required;
        private final boolean available;
        private final String output;
        private final RuntimeException failure;

        volatile int executions;
        boolean returnNull;

        FakeTool(String id, Set<AiToolPermission> required, boolean available,
                 String output, RuntimeException failure) {
            this.id = id;
            this.required = required;
            this.available = available;
            this.output = output;
            this.failure = failure;
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public String getDisplayName() {
            return id;
        }

        @Override
        public Set<AiToolPermission> getRequiredPermissions() {
            return required;
        }

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public AiToolResult execute(AiToolInvocation invocation) {
            executions++;
            if (failure != null) {
                throw failure;
            }
            return returnNull ? null : AiToolResult.success(output);
        }
    }
}
