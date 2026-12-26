package com.nexbytex.nxcode.ai.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

/**
 * Step 19C: the request-metrics record is numeric/enum-only, never estimates
 * unavailable values, and the XNNPACK cache probe distinguishes
 * present/absent/unreadable rather than guessing.
 */
public class LocalAiRequestMetricsTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void builderDefaultsDescribeAnUnmeasuredWarmRequest() {
        LocalAiRequestMetrics metrics = LocalAiRequestMetrics.builder(
                LocalAiRequestMetrics.Mode.WARM).build();

        assertEquals(LocalAiRequestMetrics.Mode.WARM, metrics.getMode());
        assertEquals(LocalAiRequestMetrics.CacheAtLoad.NOT_PROBED, metrics.getCacheAtLoad());
        assertEquals(LocalAiRequestMetrics.NOT_MEASURED, metrics.getIntegrityMillis());
        assertEquals(LocalAiRequestMetrics.NOT_MEASURED, metrics.getLoadMillis());
        assertEquals(LocalAiRequestMetrics.NOT_MEASURED, metrics.getPromptPrepMillis());
        assertEquals(LocalAiRequestMetrics.NOT_MEASURED, metrics.getConversationMillis());
        assertEquals(LocalAiRequestMetrics.NOT_MEASURED, metrics.getFirstCallbackMillis());
        assertEquals(-1, metrics.getChannelMessageCount());
        assertEquals(-1, metrics.getConversationTokens());
        assertEquals(LocalAiRequestMetrics.NOT_MEASURED, metrics.getFirstTokenMillis());
        assertEquals(0, metrics.getTotalMillis());
        assertEquals(0, metrics.getOutputChars());
        assertEquals(0, metrics.getDeltaCount());
        assertFalse(metrics.hasFirstToken());
        assertFalse(metrics.hasChannelOutput());
        assertFalse(metrics.hasTokenMetrics());
        String line = metrics.toString();
        assertTrue(line.contains("loadMs=-"));
        assertTrue(line.contains("firstCallbackMs=-"));
        assertTrue(line.contains("channelMsgs=-"));
        assertTrue(line.contains("convTokens=-"));
        assertTrue(line.contains("firstTokenMs=-"));
        assertTrue(line.contains("tokens=-"));
        assertTrue(line.contains("tokensPerSecond=-"));
    }

    @Test
    public void channelDiagnosticsDescribeHiddenOutputNumerically() {
        LocalAiRequestMetrics metrics = LocalAiRequestMetrics.builder(
                        LocalAiRequestMetrics.Mode.COLD)
                .setFirstCallbackMillis(900)
                .setChannelMessageCount(37)
                .setConversationTokens(640)
                .build();

        assertTrue(metrics.hasChannelOutput());
        assertFalse("hidden channels are not visible output", metrics.hasFirstToken());
        String line = metrics.toString();
        assertTrue(line.contains("firstCallbackMs=900"));
        assertTrue(line.contains("channelMsgs=37"));
        assertTrue(line.contains("convTokens=640"));
    }

    @Test
    public void tokenMetricsRequireBothCountAndRate() {
        LocalAiRequestMetrics missingCount = LocalAiRequestMetrics.builder(
                        LocalAiRequestMetrics.Mode.WARM)
                .setTokenMetrics(null, 9.5)
                .build();
        LocalAiRequestMetrics missingRate = LocalAiRequestMetrics.builder(
                        LocalAiRequestMetrics.Mode.WARM)
                .setTokenMetrics(12, null)
                .build();

        assertFalse(missingCount.hasTokenMetrics());
        assertNull(missingCount.getTokenCount());
        assertNull(missingCount.getTokensPerSecond());
        assertFalse(missingRate.hasTokenMetrics());
        assertNull(missingRate.getTokenCount());
        assertNull(missingRate.getTokensPerSecond());
    }

    @Test
    public void toStringPrintsOnlyNumbersEnumsAndDashes() {
        LocalAiRequestMetrics metrics = LocalAiRequestMetrics.builder(
                        LocalAiRequestMetrics.Mode.COLD)
                .setCacheAtLoad(LocalAiRequestMetrics.CacheAtLoad.PRESENT)
                .setIntegrityMillis(3)
                .setLoadMillis(1204)
                .setPromptPrepMillis(1)
                .setConversationMillis(5)
                .setFirstCallbackMillis(910)
                .setChannelMessageCount(11)
                .setConversationTokens(512)
                .setFirstTokenMillis(8100)
                .setTotalMillis(12000)
                .setOutputChars(123)
                .setDeltaCount(45)
                .setTokenMetrics(67, 12.3456)
                .build();

        String line = metrics.toString();
        assertTrue(line.contains("mode=COLD"));
        assertTrue(line.contains("cache=PRESENT"));
        assertTrue(line.contains("integrityMs=3"));
        assertTrue(line.contains("loadMs=1204"));
        assertTrue(line.contains("promptPrepMs=1"));
        assertTrue(line.contains("conversationMs=5"));
        assertTrue(line.contains("firstCallbackMs=910"));
        assertTrue(line.contains("channelMsgs=11"));
        assertTrue(line.contains("convTokens=512"));
        assertTrue(line.contains("firstTokenMs=8100"));
        assertTrue(line.contains("totalMs=12000"));
        assertTrue(line.contains("chars=123"));
        assertTrue(line.contains("deltas=45"));
        assertTrue(line.contains("tokens=67"));
        assertTrue("two-decimal rate", line.contains("tokensPerSecond=12.35"));
    }

    @Test
    public void cacheProbeReportsAbsentThenPresent() throws Exception {
        File directory = folder.newFolder("models");
        File modelFile = new File(directory, "model.litertlm");

        assertEquals(LocalAiRequestMetrics.CacheAtLoad.ABSENT,
                XnnpackCacheProbe.probe(modelFile));

        assertTrue(new File(directory, "model_1_2.xnnpack_cache").createNewFile());

        assertEquals(LocalAiRequestMetrics.CacheAtLoad.PRESENT,
                XnnpackCacheProbe.probe(modelFile));
    }

    @Test
    public void cacheProbeReportsUnknownWhenDirectoryIsUnreadable() {
        File modelFile = new File(new File(folder.getRoot(), "missing-dir"), "model.litertlm");

        assertEquals(LocalAiRequestMetrics.CacheAtLoad.UNKNOWN,
                XnnpackCacheProbe.probe(modelFile));
    }
}
