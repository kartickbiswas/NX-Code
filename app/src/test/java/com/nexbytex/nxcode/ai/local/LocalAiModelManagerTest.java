package com.nexbytex.nxcode.ai.local;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.nexbytex.nxcode.ai.AiProviderRegistry;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Step 19A: the model manager is the only place a user-supplied model becomes
 * a registered provider. These tests pin registration, integrity pinning,
 * sanitized rejection and single-model replacement.
 */
public class LocalAiModelManagerTest {

    private static final Pattern SAFE_FILE_NAME =
            Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final Map<String, String> backing = new HashMap<>();
    private final List<LocalAiTestFakes.FakeRuntime> runtimes = new ArrayList<>();

    private File modelDirectory;
    private LocalModelPreferences preferences;
    private AiProviderRegistry registry;
    private LocalAiTestFakes.FakeProfile profile;
    private LocalAiModelManager manager;

    @Before
    public void setUp() throws Exception {
        modelDirectory = folder.newFolder("models");
        preferences = LocalModelPreferences.inMemory(backing);
        registry = new AiProviderRegistry();
        profile = LocalAiTestFakes.FakeProfile.healthy();
        manager = newManager(registry);
    }

    private LocalAiModelManager newManager(AiProviderRegistry target) {
        return new LocalAiModelManager(modelDirectory, preferences, target, profile, () -> {
            LocalAiTestFakes.FakeRuntime runtime = new LocalAiTestFakes.FakeRuntime();
            runtimes.add(runtime);
            return runtime;
        });
    }

    @Test
    public void importRegistersProviderAndPinsIntegrity() throws Exception {
        byte[] content = LocalAiTestFakes.bytes("not a real model, but bytes");

        LocalModelDescriptor installed = manager.importModel(
                new ByteArrayInputStream(content), "my-model.litertlm", content.length);

        assertEquals("my-model", installed.getId());
        assertEquals("my-model.litertlm", installed.getFileName());
        assertEquals(LocalAiTestFakes.sha256Hex(content), installed.getExpectedSha256());
        assertEquals(Long.valueOf(content.length), installed.getExpectedSizeBytes());

        File stored = new File(modelDirectory, installed.getFileName());
        assertTrue("model must be copied into the app-owned store", stored.isFile());
        assertEquals(content.length, stored.length());

        assertNotNull("provider must be registered after import",
                registry.find(LocalAiProvider.ID));
        assertNotNull(manager.getProvider());
        assertEquals(installed.getId(), manager.getModel().getId());
        assertTrue(manager.availability().isReady());
    }

    @Test
    public void importPersistsMetadataForTheNextProcess() throws Exception {
        byte[] content = LocalAiTestFakes.bytes("weights");
        LocalModelDescriptor installed = manager.importModel(
                new ByteArrayInputStream(content), "saved.litertlm", content.length);

        AiProviderRegistry restartedRegistry = new AiProviderRegistry();
        LocalAiModelManager restarted = newManager(restartedRegistry);

        assertNotNull(restarted.getModel());
        assertEquals(installed.getFileName(), restarted.getModel().getFileName());
        assertEquals(installed.getExpectedSha256(),
                restarted.getModel().getExpectedSha256());
        assertNotNull(restartedRegistry.find(LocalAiProvider.ID));
    }

    @Test
    public void rejectsDocumentsWithoutTheSupportedExtension() {
        assertRejected("notes.txt", LocalAiTestFakes.bytes("x"), 1,
                LocalModelImportException.Reason.UNSUPPORTED_FORMAT);
        assertRejected(null, LocalAiTestFakes.bytes("x"), 1,
                LocalModelImportException.Reason.UNSUPPORTED_FORMAT);
        assertRejected("model", LocalAiTestFakes.bytes("x"), 1,
                LocalModelImportException.Reason.UNSUPPORTED_FORMAT);
        assertRejected("model.litertlm.exe", LocalAiTestFakes.bytes("x"), 1,
                LocalModelImportException.Reason.UNSUPPORTED_FORMAT);
        assertNull(manager.getModel());
        assertTrue("a rejected import must not register a provider",
                registry.getProviders().isEmpty());
    }

    @Test
    public void rejectionMessagesNeverEchoTheDocumentName() {
        try {
            manager.importModel(new ByteArrayInputStream(LocalAiTestFakes.bytes("x")),
                    "private-project-notes.txt", 1);
            fail("expected rejection");
        } catch (LocalModelImportException rejected) {
            assertFalse(rejected.getMessage().contains("private-project-notes"));
        }
    }

    @Test
    public void rejectsEmptyDocumentsWithoutLeavingFiles() {
        assertRejected("empty.litertlm", new byte[0], 0,
                LocalModelImportException.Reason.EMPTY_FILE);
        assertRejected("empty.litertlm", new byte[0], -1,
                LocalModelImportException.Reason.EMPTY_FILE);

        assertTrue("an empty import must not leave a model file",
                modelDirectory.listFiles() == null || modelDirectory.listFiles().length == 0);
        assertNull(manager.getModel());
    }

    @Test
    public void sanitizesHostileDocumentNames() throws Exception {
        byte[] content = LocalAiTestFakes.bytes("bytes");
        LocalModelDescriptor installed = manager.importModel(
                new ByteArrayInputStream(content), "../../evil name.litertlm",
                content.length);

        assertTrue(SAFE_FILE_NAME.matcher(installed.getFileName()).matches());
        assertEquals(installed.getFileName(),
                new File(modelDirectory, installed.getFileName()).getName());
        assertTrue(new File(modelDirectory, installed.getFileName()).isFile());
        assertTrue(manager.availability().isReady());
    }

    @Test
    public void reimportReplacesTheSingleInstalledModel() throws Exception {
        byte[] first = LocalAiTestFakes.bytes("first");
        manager.importModel(new ByteArrayInputStream(first), "first.litertlm", first.length);
        LocalAiProvider previous = manager.getProvider();

        byte[] second = LocalAiTestFakes.bytes("second model");
        LocalModelDescriptor installed = manager.importModel(
                new ByteArrayInputStream(second), "second.litertlm", second.length);

        assertEquals("second", installed.getId());
        assertEquals(1, registry.getProviders().size());
        assertEquals(LocalAiProvider.ID, registry.getProviders().get(0).getId());
        assertNotEquals(previous, manager.getProvider());
        assertEquals(LocalAiAvailability.State.SHUT_DOWN,
                previous.getAvailability().getState());
        assertEquals(installed.getId(), manager.getModel().getId());
    }

    @Test
    public void availabilityReportsUnsupportedRuntimeAfterImport() throws Exception {
        profile = LocalAiTestFakes.FakeProfile.healthy();
        LocalAiTestFakes.FakeRuntime runtime = new LocalAiTestFakes.FakeRuntime();
        runtime.supportedOnDevice = false;
        LocalAiModelManager unsupported = new LocalAiModelManager(
                modelDirectory, preferences, new AiProviderRegistry(), profile, () -> runtime);

        byte[] content = LocalAiTestFakes.bytes("weights");
        unsupported.importModel(new ByteArrayInputStream(content), "model.litertlm",
                content.length);

        assertEquals(LocalAiAvailability.State.RUNTIME_UNSUPPORTED,
                unsupported.availability().getState());
        assertFalse(unsupported.availability().isReady());
    }

    @Test
    public void shutdownUnregistersTheProviderAndBlocksFurtherImports() throws Exception {
        byte[] content = LocalAiTestFakes.bytes("weights");
        manager.importModel(new ByteArrayInputStream(content), "model.litertlm",
                content.length);

        manager.shutdown();

        assertNull(registry.find(LocalAiProvider.ID));
        assertNull(manager.getProvider());
        try {
            manager.importModel(new ByteArrayInputStream(content), "again.litertlm",
                    content.length);
            fail("a shut-down manager must not import");
        } catch (LocalModelImportException rejected) {
            assertEquals(LocalModelImportException.Reason.UNAVAILABLE,
                    rejected.getReason());
        }
    }

    private void assertRejected(String name, byte[] content, long reportedSize,
                                LocalModelImportException.Reason expected) {
        try {
            manager.importModel(new ByteArrayInputStream(content), name, reportedSize);
            fail("expected " + expected);
        } catch (LocalModelImportException rejected) {
            assertEquals(expected, rejected.getReason());
        }
    }
}
