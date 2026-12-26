package com.nexbytex.nxcode.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.data.AppSettings;

import org.junit.Test;

import java.util.Collections;
import java.util.Set;

/**
 * Saved AI permissions are deny-by-default and can never grant a capability no
 * implemented tool supports. The runner integration proves tool code is skipped
 * whenever the policy denies.
 */
public class SettingsAiToolPermissionPolicyTest {

    @Test
    public void defaultsDenyEveryPermission() {
        SettingsAiToolPermissionPolicy policy =
                new SettingsAiToolPermissionPolicy(AppSettings.inMemory());

        for (AiToolPermission permission : AiToolPermission.values()) {
            assertFalse("deny by default: " + permission, policy.isGranted(permission));
        }
    }

    @Test
    public void savedGrantIsIgnoredWhileAiIsDisabled() {
        AppSettings settings = AppSettings.inMemory();
        settings.aiRequireConfirmation(false);
        settings.aiPermissionGranted(AiToolPermission.WORKSPACE_READ.getId(), true);

        assertFalse(new SettingsAiToolPermissionPolicy(settings)
                .isGranted(AiToolPermission.WORKSPACE_READ));
    }

    @Test
    public void savedReadGrantAppliesOnlyWhenConfirmationIsOff() {
        AppSettings settings = AppSettings.inMemory();
        settings.aiEnabled(true);
        settings.aiRequireConfirmation(false);
        settings.aiPermissionGranted(AiToolPermission.WORKSPACE_READ.getId(), true);

        SettingsAiToolPermissionPolicy policy = new SettingsAiToolPermissionPolicy(settings);

        assertTrue(policy.isGranted(AiToolPermission.WORKSPACE_READ));
        assertFalse(policy.isGranted(AiToolPermission.WORKSPACE_WRITE));
    }

    @Test
    public void confirmationRequiresRuntimeApprovalEvenForSavedGrant() {
        AppSettings settings = AppSettings.inMemory();
        settings.aiEnabled(true);
        settings.aiRequireConfirmation(true);

        SettingsAiToolPermissionPolicy policy = new SettingsAiToolPermissionPolicy(settings);

        assertFalse(policy.isGranted(AiToolPermission.WORKSPACE_READ));
        policy.grant(AiToolPermission.WORKSPACE_READ);
        assertTrue(policy.isGranted(AiToolPermission.WORKSPACE_READ));
        assertTrue(policy.isSessionGranted(AiToolPermission.WORKSPACE_READ));
        assertFalse("approval must not rewrite preferences",
                settings.aiPermissionGranted(AiToolPermission.WORKSPACE_READ.getId()));

        policy.revoke(AiToolPermission.WORKSPACE_READ);
        assertFalse(policy.isGranted(AiToolPermission.WORKSPACE_READ));
    }

    @Test
    public void unsupportedPermissionsStayDeniedEvenWhenSavedOrGranted() {
        AppSettings settings = AppSettings.inMemory();
        settings.aiEnabled(true);
        settings.aiRequireConfirmation(false);
        for (AiToolPermission permission : AiToolPermission.values()) {
            settings.aiPermissionGranted(permission.getId(), true);
        }

        SettingsAiToolPermissionPolicy policy = new SettingsAiToolPermissionPolicy(settings);

        assertTrue(policy.isGranted(AiToolPermission.WORKSPACE_READ));
        for (AiToolPermission permission : new AiToolPermission[]{
                AiToolPermission.WORKSPACE_WRITE,
                AiToolPermission.WORKSPACE_CREATE,
                AiToolPermission.WORKSPACE_DELETE,
                AiToolPermission.TERMINAL_EXECUTE,
                AiToolPermission.NETWORK_ACCESS}) {
            assertFalse("unsupported: " + permission, policy.isGranted(permission));
            policy.grant(permission);
            assertFalse("grant must not enable unsupported: " + permission,
                    policy.isGranted(permission));
        }
    }

    @Test
    public void switchingAiOffClearsRuntimeApprovals() {
        AppSettings settings = AppSettings.inMemory();
        settings.aiEnabled(true);
        settings.aiRequireConfirmation(true);
        SettingsAiToolPermissionPolicy policy = new SettingsAiToolPermissionPolicy(settings);

        policy.grant(AiToolPermission.WORKSPACE_READ);
        assertTrue(policy.isGranted(AiToolPermission.WORKSPACE_READ));

        settings.aiEnabled(false);
        assertFalse(policy.isGranted(AiToolPermission.WORKSPACE_READ));

        settings.aiEnabled(true);
        assertFalse("re-enabling must start deny-by-default again",
                policy.isGranted(AiToolPermission.WORKSPACE_READ));
    }

    @Test
    public void runtimeApprovalIsScopedToOneTask() {
        AppSettings settings = AppSettings.inMemory();
        settings.aiEnabled(true);
        settings.aiRequireConfirmation(true);

        // Each agent task builds its own policy instance over the same settings.
        SettingsAiToolPermissionPolicy taskOne =
                new SettingsAiToolPermissionPolicy(settings);
        taskOne.grant(AiToolPermission.WORKSPACE_READ);
        assertTrue(taskOne.isGranted(AiToolPermission.WORKSPACE_READ));

        SettingsAiToolPermissionPolicy taskTwo =
                new SettingsAiToolPermissionPolicy(settings);
        assertFalse("an approval in one task must not authorise the next",
                taskTwo.isGranted(AiToolPermission.WORKSPACE_READ));
    }

    @Test
    public void runnerSkipsDeniedToolCode() {
        FakeTool tool = new FakeTool("write_file",
                Collections.singleton(AiToolPermission.WORKSPACE_WRITE));
        AiToolRunner runner = new AiToolRunner(registryWith(tool));

        AppSettings settings = AppSettings.inMemory();
        settings.aiEnabled(true);
        settings.aiRequireConfirmation(false);
        settings.aiPermissionGranted(AiToolPermission.WORKSPACE_WRITE.getId(), true);

        AiToolResult result = runner.invoke(AiToolInvocation.of("write_file"),
                new SettingsAiToolPermissionPolicy(settings));

        assertFalse(result.isSuccess());
        assertEquals(AiErrorCode.PERMISSION_DENIED, result.getError().getCode());
        assertEquals("tool code must never run for an unsupported permission",
                0, tool.executions);
    }

    @Test
    public void runnerExecutesReadToolOnlyAfterAllowedGrant() {
        FakeTool tool = new FakeTool("read_file",
                Collections.singleton(AiToolPermission.WORKSPACE_READ));
        AiToolRunner runner = new AiToolRunner(registryWith(tool));

        AppSettings settings = AppSettings.inMemory();
        settings.aiEnabled(true);
        settings.aiRequireConfirmation(false);
        settings.aiPermissionGranted(AiToolPermission.WORKSPACE_READ.getId(), true);
        SettingsAiToolPermissionPolicy policy = new SettingsAiToolPermissionPolicy(settings);

        AiToolResult result = runner.invoke(AiToolInvocation.of("read_file"), policy);

        assertTrue(result.isSuccess());
        assertEquals("file contents", result.getOutput());
        assertEquals(1, tool.executions);
    }

    @Test
    public void runnerWaitsForApprovalWhenConfirmationIsRequired() {
        FakeTool tool = new FakeTool("read_file",
                Collections.singleton(AiToolPermission.WORKSPACE_READ));
        AiToolRunner runner = new AiToolRunner(registryWith(tool));

        AppSettings settings = AppSettings.inMemory();
        settings.aiEnabled(true);
        settings.aiRequireConfirmation(true);
        settings.aiPermissionGranted(AiToolPermission.WORKSPACE_READ.getId(), true);
        SettingsAiToolPermissionPolicy policy = new SettingsAiToolPermissionPolicy(settings);

        AiToolResult denied = runner.invoke(AiToolInvocation.of("read_file"), policy);
        assertEquals(AiErrorCode.PERMISSION_DENIED, denied.getError().getCode());
        assertEquals(0, tool.executions);

        // The agent approval flow calls grant() only after the user accepts.
        policy.grant(AiToolPermission.WORKSPACE_READ);
        AiToolResult allowed = runner.invoke(AiToolInvocation.of("read_file"), policy);
        assertTrue(allowed.isSuccess());
        assertEquals(1, tool.executions);
    }

    // ------------------------------------------------------------------ helpers

    private static AiToolRegistry registryWith(AiTool tool) {
        AiToolRegistry registry = new AiToolRegistry();
        assertTrue(registry.register(tool));
        return registry;
    }

    private static final class FakeTool implements AiTool {

        private final String id;
        private final Set<AiToolPermission> required;
        volatile int executions;

        FakeTool(String id, Set<AiToolPermission> required) {
            this.id = id;
            this.required = required;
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
            return true;
        }

        @Override
        public AiToolResult execute(AiToolInvocation invocation) {
            executions++;
            return AiToolResult.success("file contents");
        }
    }
}
