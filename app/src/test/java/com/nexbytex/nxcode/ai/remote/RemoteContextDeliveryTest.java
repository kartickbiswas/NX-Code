package com.nexbytex.nxcode.ai.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.ai.AiCancellationToken;
import com.nexbytex.nxcode.ai.AiContextKind;
import com.nexbytex.nxcode.ai.AiRequest;
import com.nexbytex.nxcode.ai.context.AiContextAssembler;
import com.nexbytex.nxcode.ai.context.AssemblableContextSource;
import com.nexbytex.nxcode.ai.context.AssembledAiContext;
import com.nexbytex.nxcode.ai.context.ContextReadResult;
import com.nexbytex.nxcode.ai.context.DocumentContextSource;
import com.nexbytex.nxcode.ai.context.EditorDocumentView;
import com.nexbytex.nxcode.ai.context.EditorSelectionView;
import com.nexbytex.nxcode.ai.context.OpenFileContextSource;
import com.nexbytex.nxcode.ai.context.SelectedCodeContextSource;
import com.nexbytex.nxcode.ai.context.TerminalOutputContextSource;
import com.nexbytex.nxcode.ai.http.HttpRequest;
import com.nexbytex.nxcode.ai.remote.RemoteTestFakes.MemoryCredentialStore;
import com.nexbytex.nxcode.ai.remote.RemoteTestFakes.Network;
import com.nexbytex.nxcode.ai.remote.RemoteTestFakes.Observer;
import com.nexbytex.nxcode.ai.remote.RemoteTestFakes.Response;
import com.nexbytex.nxcode.ai.remote.RemoteTestFakes.Transport;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/**
 * End-to-end request-path proof for Phase 5: content selected through the four
 * assistant actions is assembled and appears <b>verbatim</b> in the outgoing
 * provider payload — not just as a label or filename. Uses the deterministic
 * transport and an in-memory key; nothing touches the network.
 */
public class RemoteContextDeliveryTest {

    private static final String WORKSPACE = "ws-1";

    @Test
    public void openAiRequestCarriesUnsavedFileSelectionAndTerminalText() throws Exception {
        MemoryCredentialStore credentials = new MemoryCredentialStore()
                .put(OpenAiProvider.PROVIDER_ID, RemoteTestFakes.API_KEY);
        Transport transport = new Transport();
        transport.token = new AiCancellationToken();
        OpenAiProvider provider = new OpenAiProvider(
                credentials, transport, new Network());

        AssembledAiContext context = assembleContext();
        AiRequest request = AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addUser("Explain what this project is doing.")
                .context(context)
                .build();

        transport.enqueue(Response.sse(sse(delta("ok", "stop"), "[DONE]")));
        provider.execute(request, new Observer(), transport.token);

        HttpRequest sent = transport.lastRequest();
        JSONObject body = new JSONObject(sent.getBody());
        String system = body.getJSONArray("messages")
                .getJSONObject(0).getString("content");

        assertEquals("context arrives as one leading system message",
                "system", body.getJSONArray("messages").getJSONObject(0).getString("role"));
        assertTrue("unsaved buffer text reaches the provider",
                system.contains("String greeting = \"hi\"; // unsaved edit"));
        assertTrue("selected code reaches the provider",
                system.contains("int sum = a + b;"));
        assertTrue("terminal output reaches the provider",
                system.contains("BUILD SUCCESSFUL"));
        assertTrue("labels describe each source",
                system.contains("Open file app/src/Main.java")
                        && system.contains("Selection in app/src/Main.java")
                        && system.contains("Terminal output (bash)"));
        assertTrue("the user message survives after the context",
                sent.getBody().contains("Explain what this project is doing."));
        assertFalse("no storage URIs are shared",
                system.contains("content://"));
    }

    @Test
    public void geminiRequestCarriesTheSameAssembledContent() throws Exception {
        MemoryCredentialStore credentials = new MemoryCredentialStore()
                .put(GeminiProvider.PROVIDER_ID, RemoteTestFakes.API_KEY);
        Transport transport = new Transport();
        transport.token = new AiCancellationToken();
        GeminiProvider provider = new GeminiProvider(
                credentials, transport, new Network());

        transport.enqueue(Response.sse(sse(candidate("ok", "STOP"))));
        AiRequest request = AiRequest.builder(GeminiProvider.PROVIDER_ID)
                .addUser("Explain this.")
                .context(assembleContext())
                .build();
        provider.execute(request, new Observer(), transport.token);

        JSONObject body = new JSONObject(transport.lastRequest().getBody());
        String instruction = body.getJSONObject("systemInstruction")
                .getJSONArray("parts").getJSONObject(0).getString("text");

        assertTrue(instruction.contains("String greeting = \"hi\"; // unsaved edit"));
        assertTrue(instruction.contains("int sum = a + b;"));
        assertTrue(instruction.contains("BUILD SUCCESSFUL"));
        assertEquals("Explain this.", body.getJSONArray("contents")
                .getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text"));
    }

    @Test
    public void foreignWorkspaceContentNeverReachesTheRequest() throws Exception {
        MemoryCredentialStore credentials = new MemoryCredentialStore()
                .put(OpenAiProvider.PROVIDER_ID, RemoteTestFakes.API_KEY);
        Transport transport = new Transport();
        transport.token = new AiCancellationToken();
        OpenAiProvider provider = new OpenAiProvider(
                credentials, transport, new Network());

        AssemblableContextSource foreign = new AssemblableContextSource() {
            @NonNull
            @Override
            public String getWorkspaceId() {
                return "ws-OTHER";
            }

            @NonNull
            @Override
            public ContextReadResult readContent() {
                return ContextReadResult.ok("FOREIGN_WORKSPACE_SECRET");
            }

            @NonNull
            @Override
            public String getId() {
                return "workspace.file:Foreign.java";
            }

            @NonNull
            @Override
            public AiContextKind getKind() {
                return AiContextKind.WORKSPACE;
            }

            @NonNull
            @Override
            public String getDescription() {
                return "Workspace file Foreign.java";
            }
        };
        AssembledAiContext context = new AiContextAssembler()
                .assemble(Arrays.asList(contextSources()[0], foreign), WORKSPACE, null);

        transport.enqueue(Response.sse(sse(delta("ok", "stop"), "[DONE]")));
        provider.execute(AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addUser("hi")
                .context(context)
                .build(), new Observer(), transport.token);

        String body = transport.lastRequest().getBody();
        assertFalse("another workspace's text is excluded",
                body.contains("FOREIGN_WORKSPACE_SECRET"));
        assertTrue("the in-scope file is still delivered",
                body.contains("String greeting"));
    }

    @Test
    public void openAiPayloadCarriesPickedDocumentTextButNotItsUri() throws Exception {
        MemoryCredentialStore credentials = new MemoryCredentialStore()
                .put(OpenAiProvider.PROVIDER_ID, RemoteTestFakes.API_KEY);
        Transport transport = new Transport();
        transport.token = new AiCancellationToken();
        OpenAiProvider provider = new OpenAiProvider(
                credentials, transport, new Network());

        transport.enqueue(Response.sse(sse(delta("ok", "stop"), "[DONE]")));
        provider.execute(AiRequest.builder(OpenAiProvider.PROVIDER_ID)
                .addUser("Summarize the attached notes.")
                .context(assembleDocument())
                .build(), new Observer(), transport.token);

        String body = transport.lastRequest().getBody();
        JSONObject json = new JSONObject(body);
        String system = json.getJSONArray("messages")
                .getJSONObject(0).getString("content");

        assertTrue("document text reaches the provider",
                system.contains("PICKED_DOCUMENT_BODY_7"));
        assertTrue("the document is labelled by name and type",
                system.contains("Attached document notes.md")
                        && system.contains("text/markdown"));
        assertFalse("the picked URI never reaches the provider",
                system.contains("content://"));
        assertTrue("the user message survives after the document context",
                body.contains("Summarize the attached notes."));
    }

    @Test
    public void geminiPayloadCarriesPickedDocumentTextButNotItsUri() throws Exception {
        MemoryCredentialStore credentials = new MemoryCredentialStore()
                .put(GeminiProvider.PROVIDER_ID, RemoteTestFakes.API_KEY);
        Transport transport = new Transport();
        transport.token = new AiCancellationToken();
        GeminiProvider provider = new GeminiProvider(
                credentials, transport, new Network());

        transport.enqueue(Response.sse(sse(candidate("ok", "STOP"))));
        provider.execute(AiRequest.builder(GeminiProvider.PROVIDER_ID)
                .addUser("Summarize the attached notes.")
                .context(assembleDocument())
                .build(), new Observer(), transport.token);

        String body = transport.lastRequest().getBody();
        JSONObject json = new JSONObject(body);
        String instruction = json.getJSONObject("systemInstruction")
                .getJSONArray("parts").getJSONObject(0).getString("text");

        assertTrue(instruction.contains("PICKED_DOCUMENT_BODY_7"));
        assertTrue(instruction.contains("Attached document notes.md"));
        assertFalse(instruction.contains("content://"));
        assertEquals("Summarize the attached notes.", json.getJSONArray("contents")
                .getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text"));
    }

    // ------------------------------------------------------------------ helpers

    private static AssembledAiContext assembleDocument() {
        return new AiContextAssembler().assemble(
                Collections.singletonList(new DocumentContextSource(
                        "content://picked/notes", "notes.md",
                        "text/markdown, 1.2 KB",
                        "# Notes\nPICKED_DOCUMENT_BODY_7")),
                WORKSPACE, null);
    }

    private static AssembledAiContext assembleContext() {
        return new AiContextAssembler()
                .assemble(Arrays.asList(contextSources()), WORKSPACE, null);
    }

    private static AssemblableContextSource[] contextSources() {
        EditorDocumentView document = new EditorDocumentView() {
            @NonNull
            @Override
            public String getFileName() {
                return "Main.java";
            }

            @NonNull
            @Override
            public String getContent() {
                return "String greeting = \"hi\"; // unsaved edit";
            }

            @Override
            public boolean isDirty() {
                return true;
            }
        };
        EditorSelectionView selection = () -> "int sum = a + b;";
        return new AssemblableContextSource[]{
                new OpenFileContextSource(WORKSPACE, document,
                        "app/src/Main.java", "Java", true),
                new SelectedCodeContextSource(WORKSPACE, selection,
                        "Main.java", "app/src/Main.java", "Java"),
                new TerminalOutputContextSource(WORKSPACE, "bash",
                        "$ ./gradlew test\nBUILD SUCCESSFUL in 3s")
        };
    }

    @NonNull
    private static String sse(String... dataPayloads) {
        StringBuilder body = new StringBuilder();
        for (String payload : dataPayloads) {
            body.append("data: ").append(payload).append("\n\n");
        }
        return body.toString();
    }

    @NonNull
    private static String delta(String content, String finishReason) {
        return "{\"choices\":[{\"delta\":{\"content\":\"" + content + "\"},"
                + "\"finish_reason\":\"" + finishReason + "\"}]}";
    }

    @NonNull
    private static String candidate(String text, String finishReason) {
        return "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"" + text + "\"}]},"
                + "\"finishReason\":\"" + finishReason + "\"}]}";
    }
}
