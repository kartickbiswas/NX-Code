package com.nexbytex.nxcode.ai.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.nexbytex.nxcode.ai.AiErrorCode;
import com.nexbytex.nxcode.ai.AiToolInvocation;
import com.nexbytex.nxcode.ai.AiToolPermission;
import com.nexbytex.nxcode.ai.AiToolResult;
import com.nexbytex.nxcode.ai.agent.AgentTestFakes.FakeEditorDocument;
import com.nexbytex.nxcode.ai.agent.AgentTestFakes.FakeWorkspaceStorage;
import com.nexbytex.nxcode.ai.agent.tools.InspectOpenFileTool;
import com.nexbytex.nxcode.ai.agent.tools.ReadWorkspaceFileTool;
import com.nexbytex.nxcode.ai.agent.tools.WorkspaceInfoTool;
import com.nexbytex.nxcode.data.storage.TreeState;

import org.junit.Test;

import java.util.Collections;

/** Contracts of the three narrow, read-only agent tools. */
public class AgentToolsTest {

    private static AiToolInvocation withFile(String toolId, String fileName) {
        return new AiToolInvocation(toolId, Collections.singletonMap("file", fileName));
    }

    // ------------------------------------------------- InspectOpenFileTool

    @Test
    public void inspectReadsTheOpenDocumentSnapshot() {
        InspectOpenFileTool tool = new InspectOpenFileTool(
                new FakeEditorDocument("Main.java", "class Main {}"), 1000);
        assertTrue(tool.isAvailable());
        assertTrue(tool.getRequiredPermissions().isEmpty());

        AiToolResult result = tool.execute(AiToolInvocation.of(InspectOpenFileTool.ID));

        assertTrue(result.isSuccess());
        assertTrue(result.getOutput().contains("file=Main.java"));
        assertTrue(result.getOutput().contains("dirty=false"));
        assertTrue(result.getOutput().contains("class Main {}"));
    }

    @Test
    public void inspectReportsDirtyFlag() {
        InspectOpenFileTool tool = new InspectOpenFileTool(
                new FakeEditorDocument("Main.java", "x", true), 1000);

        AiToolResult result = tool.execute(AiToolInvocation.of(InspectOpenFileTool.ID));

        assertTrue(result.getOutput().contains("dirty=true"));
    }

    @Test
    public void inspectAcceptsMatchingFileArgument() {
        InspectOpenFileTool tool = new InspectOpenFileTool(
                new FakeEditorDocument("Main.java", "body"), 1000);

        AiToolResult result = tool.execute(withFile(InspectOpenFileTool.ID, "Main.java"));

        assertTrue(result.isSuccess());
        assertTrue(result.getOutput().contains("file=Main.java"));
    }

    @Test
    public void inspectRefusesAnyOtherFileName() {
        InspectOpenFileTool tool = new InspectOpenFileTool(
                new FakeEditorDocument("Main.java", "body"), 1000);

        AiToolResult result = tool.execute(withFile(InspectOpenFileTool.ID, "Other.java"));

        assertFalse(result.isSuccess());
        assertEquals(AiErrorCode.INVALID_REQUEST, result.getError().getCode());
        assertEquals("The open-file context contains a different file",
                result.getError().getMessage());
    }

    @Test
    public void inspectRejectsBlankFileArgument() {
        InspectOpenFileTool tool = new InspectOpenFileTool(
                new FakeEditorDocument("Main.java", "body"), 1000);

        AiToolResult result = tool.execute(withFile(InspectOpenFileTool.ID, "   "));

        assertFalse(result.isSuccess());
        assertEquals(AiErrorCode.INVALID_REQUEST, result.getError().getCode());
        assertEquals("The \"file\" argument is empty", result.getError().getMessage());
    }

    @Test
    public void inspectCapsLongOutput() {
        StringBuilder content = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            content.append('y');
        }
        InspectOpenFileTool tool = new InspectOpenFileTool(
                new FakeEditorDocument("Big.txt", content.toString()), 32);

        AiToolResult result = tool.execute(AiToolInvocation.of(InspectOpenFileTool.ID));

        assertTrue(result.isSuccess());
        assertEquals(32 + "\n… [truncated]".length(), result.getOutput().length());
        assertTrue(result.getOutput().endsWith("… [truncated]"));
    }

    @Test
    public void inspectUnavailableWithoutADocument() {
        InspectOpenFileTool tool = new InspectOpenFileTool(null, 100);
        assertFalse(tool.isAvailable());

        AiToolResult result = tool.execute(AiToolInvocation.of(InspectOpenFileTool.ID));

        assertFalse(result.isSuccess());
        assertEquals(AiErrorCode.TOOL_UNAVAILABLE, result.getError().getCode());
    }

    // ------------------------------------------------ ReadWorkspaceFileTool

    private ReadWorkspaceFileTool workspaceFileTool(FakeWorkspaceStorage storage) {
        return new ReadWorkspaceFileTool(storage, "tree://root", "ws-1", 1000);
    }

    @Test
    public void readWorkspaceFileReadsTheNamedFile() {
        FakeWorkspaceStorage storage = new FakeWorkspaceStorage();
        storage.files.put("a.txt", "hello file");
        ReadWorkspaceFileTool tool = workspaceFileTool(storage);
        assertTrue(tool.isAvailable());
        assertEquals(Collections.singleton(AiToolPermission.WORKSPACE_READ),
                tool.getRequiredPermissions());

        AiToolResult result =
                tool.execute(withFile(ReadWorkspaceFileTool.ID, "a.txt"));

        assertTrue(result.isSuccess());
        assertTrue(result.getOutput().contains("workspace=ws-1"));
        assertTrue(result.getOutput().contains("file=a.txt"));
        assertTrue(result.getOutput().contains("hello file"));
        assertEquals("a.txt", storage.lastReadFile);
    }

    @Test
    public void readWorkspaceFileRequiresTheFileArgument() {
        ReadWorkspaceFileTool tool = workspaceFileTool(new FakeWorkspaceStorage());

        AiToolResult result = tool.execute(AiToolInvocation.of(ReadWorkspaceFileTool.ID));

        assertFalse(result.isSuccess());
        assertEquals(AiErrorCode.INVALID_REQUEST, result.getError().getCode());
        assertEquals("The \"file\" argument is required", result.getError().getMessage());
    }

    @Test
    public void readWorkspaceFileRejectsPathSeparatorsAndTraversal() {
        FakeWorkspaceStorage storage = new FakeWorkspaceStorage();
        storage.files.put("a.txt", "x");
        ReadWorkspaceFileTool tool = workspaceFileTool(storage);

        for (String bad : new String[]{"sub/a.txt", "../a.txt", "..\\a.txt", ".", ".."}) {
            AiToolResult result = tool.execute(withFile(ReadWorkspaceFileTool.ID, bad));
            assertFalse("expected rejection for " + bad, result.isSuccess());
            assertEquals(AiErrorCode.INVALID_REQUEST, result.getError().getCode());
        }
        // Rejected before any storage call happened.
        assertEquals(0, storage.readFileCalls);
    }

    @Test
    public void readWorkspaceFileRefusesSensitiveNames() {
        FakeWorkspaceStorage storage = new FakeWorkspaceStorage();
        storage.files.put(".env", "SECRET=1");
        ReadWorkspaceFileTool tool = workspaceFileTool(storage);

        AiToolResult result = tool.execute(withFile(ReadWorkspaceFileTool.ID, ".env"));

        assertFalse(result.isSuccess());
        assertEquals(AiErrorCode.PERMISSION_DENIED, result.getError().getCode());
        assertEquals("Sensitive files cannot be shared with the AI",
                result.getError().getMessage());
        assertEquals(0, storage.readFileCalls);
    }

    @Test
    public void revokedTreePermissionMapsToPermissionDenied() {
        FakeWorkspaceStorage storage = new FakeWorkspaceStorage();
        storage.treeState = TreeState.NO_PERMISSION;
        ReadWorkspaceFileTool tool = workspaceFileTool(storage);

        AiToolResult result = tool.execute(withFile(ReadWorkspaceFileTool.ID, "a.txt"));

        assertFalse(result.isSuccess());
        assertEquals(AiErrorCode.PERMISSION_DENIED, result.getError().getCode());
        assertEquals(0, storage.readFileCalls);
    }

    @Test
    public void missingTreeMapsToStructuredFailure() {
        FakeWorkspaceStorage storage = new FakeWorkspaceStorage();
        storage.treeState = TreeState.MISSING;
        ReadWorkspaceFileTool tool = workspaceFileTool(storage);

        AiToolResult result = tool.execute(withFile(ReadWorkspaceFileTool.ID, "a.txt"));

        assertFalse(result.isSuccess());
        assertEquals(AiErrorCode.EXECUTION_FAILED, result.getError().getCode());
        assertEquals("The workspace folder is missing", result.getError().getMessage());
    }

    @Test
    public void missingFileMapsToStructuredFailure() {
        FakeWorkspaceStorage storage = new FakeWorkspaceStorage();
        ReadWorkspaceFileTool tool = workspaceFileTool(storage);

        AiToolResult result = tool.execute(withFile(ReadWorkspaceFileTool.ID, "gone.txt"));

        assertFalse(result.isSuccess());
        assertEquals(AiErrorCode.EXECUTION_FAILED, result.getError().getCode());
        assertEquals("The requested file does not exist", result.getError().getMessage());
    }

    @Test
    public void readWorkspaceFileCapsLongOutput() {
        StringBuilder content = new StringBuilder();
        for (int i = 0; i < 500; i++) {
            content.append('z');
        }
        FakeWorkspaceStorage storage = new FakeWorkspaceStorage();
        storage.files.put("big.txt", content.toString());
        ReadWorkspaceFileTool tool = new ReadWorkspaceFileTool(storage, "tree://root",
                "ws-1", 64);

        AiToolResult result = tool.execute(withFile(ReadWorkspaceFileTool.ID, "big.txt"));

        assertTrue(result.isSuccess());
        assertEquals(64 + "\n… [truncated]".length(), result.getOutput().length());
    }

    @Test
    public void readWorkspaceFileUnavailableWithoutStorage() {
        ReadWorkspaceFileTool tool = new ReadWorkspaceFileTool(null, null, "ws-1", 100);
        assertFalse(tool.isAvailable());

        AiToolResult result = tool.execute(withFile(ReadWorkspaceFileTool.ID, "a.txt"));

        assertFalse(result.isSuccess());
        assertEquals(AiErrorCode.TOOL_UNAVAILABLE, result.getError().getCode());
    }

    // --------------------------------------------------- WorkspaceInfoTool

    @Test
    public void workspaceInfoReturnsIdAndTreeStateOnly() {
        FakeWorkspaceStorage storage = new FakeWorkspaceStorage();
        WorkspaceInfoTool tool = new WorkspaceInfoTool(storage, "ws-1", "tree://root");
        assertTrue(tool.isAvailable());
        assertEquals(Collections.singleton(AiToolPermission.WORKSPACE_READ),
                tool.getRequiredPermissions());

        AiToolResult result = tool.execute(AiToolInvocation.of(WorkspaceInfoTool.ID));

        assertTrue(result.isSuccess());
        assertEquals("workspace=ws-1\ntree=OK", result.getOutput());
        // No paths, no URIs, no listings — ever.
        assertFalse(result.getOutput().contains("content://"));
        assertFalse(result.getOutput().contains("tree://"));
        assertFalse(result.getOutput().contains("/"));
    }

    @Test
    public void workspaceInfoReportsMissingTreeAsState() {
        FakeWorkspaceStorage storage = new FakeWorkspaceStorage();
        storage.treeState = TreeState.MISSING;
        WorkspaceInfoTool tool = new WorkspaceInfoTool(storage, "ws-1", "tree://root");

        AiToolResult result = tool.execute(AiToolInvocation.of(WorkspaceInfoTool.ID));

        assertTrue(result.isSuccess());
        assertEquals("workspace=ws-1\ntree=MISSING", result.getOutput());
    }

    @Test
    public void workspaceInfoUnavailableWithoutStorage() {
        WorkspaceInfoTool tool = new WorkspaceInfoTool(null, "ws-1", null);
        assertFalse(tool.isAvailable());

        AiToolResult result = tool.execute(AiToolInvocation.of(WorkspaceInfoTool.ID));

        assertFalse(result.isSuccess());
        assertEquals(AiErrorCode.TOOL_UNAVAILABLE, result.getError().getCode());
    }
}
