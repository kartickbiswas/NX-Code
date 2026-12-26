package com.nexbytex.nxcode.ai.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiCancellationToken;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** SSE field splitting, multi-line data, comment handling, stop/cancel and body caps. */
public class SseReaderTest {

    @Test
    public void dispatchesOneEventPerBlankLineAndJoinsDataLines() throws IOException {
        FakeCall call = new FakeCall(
                "event: message",
                "data: first line",
                "data: second line",
                "",
                "data: next",
                "");
        List<String> names = new ArrayList<>();
        List<String> payloads = new ArrayList<>();

        boolean endedNaturally = SseReader.read(call, new AiCancellationToken(),
                (name, data) -> {
                    names.add(name == null ? "<none>" : name);
                    payloads.add(data);
                    return true;
                });

        assertTrue(endedNaturally);
        assertEquals(Arrays.asList("message", "<none>"), names);
        assertEquals(Arrays.asList("first line\nsecond line", "next"), payloads);
    }

    @Test
    public void ignoresCommentsAndUnknownFields() throws IOException {
        FakeCall call = new FakeCall(
                ": keep-alive",
                "retry: 5000",
                "id: 42",
                "data: payload",
                "");
        List<String> payloads = new ArrayList<>();

        assertTrue(SseReader.read(call, new AiCancellationToken(), (name, data) -> {
            payloads.add(data);
            return true;
        }));

        assertEquals(Collections.singletonList("payload"), payloads);
    }

    @Test
    public void fieldWithoutColonCarriesAnEmptyValue() throws IOException {
        FakeCall call = new FakeCall("data", "");

        List<String> payloads = new ArrayList<>();
        SseReader.read(call, new AiCancellationToken(), (name, data) -> {
            payloads.add(data);
            return true;
        });

        assertEquals(Collections.singletonList(""), payloads);
    }

    @Test
    public void listenerCanStopTheReadAndRemainingLinesStayUnread() throws IOException {
        FakeCall call = new FakeCall("data: first", "", "data: second", "");
        List<String> payloads = new ArrayList<>();

        boolean endedNaturally = SseReader.read(call, new AiCancellationToken(),
                (name, data) -> {
                    payloads.add(data);
                    return false;
                });

        assertFalse(endedNaturally);
        assertEquals(Collections.singletonList("first"), payloads);
        assertEquals("reader stopped after the dispatched event", 2, call.reads);
    }

    @Test
    public void cancellationStopsBeforeTheNextRead() throws IOException {
        AiCancellationToken token = new AiCancellationToken();
        FakeCall call = new FakeCall(token, 2,
                "data: first", "", "data: second", "");
        List<String> payloads = new ArrayList<>();

        boolean endedNaturally = SseReader.read(call, token, (name, data) -> {
            payloads.add(data);
            return true;
        });

        assertFalse(endedNaturally);
        assertTrue(token.isCancelled());
        assertEquals(Collections.singletonList("first"), payloads);
        assertEquals("cancel is observed before the next line is read", 3, call.reads);
    }

    @Test
    public void endOfStreamDispatchesAPendingEvent() throws IOException {
        FakeCall call = new FakeCall("data: trailing");

        List<String> payloads = new ArrayList<>();
        boolean endedNaturally = SseReader.read(call, new AiCancellationToken(),
                (name, data) -> {
                    payloads.add(data);
                    return true;
                });

        assertTrue(endedNaturally);
        assertEquals(Collections.singletonList("trailing"), payloads);
    }

    @Test
    public void emptyStreamEndsWithoutEvents() throws IOException {
        List<String> payloads = new ArrayList<>();

        boolean endedNaturally = SseReader.read(new FakeCall(), new AiCancellationToken(),
                (name, data) -> {
                    payloads.add(data);
                    return true;
                });

        assertTrue(endedNaturally);
        assertTrue(payloads.isEmpty());
    }

    @Test
    public void readBodyJoinsLinesAndCapsTheResult() throws IOException {
        FakeCall call = new FakeCall("abcdefghij", "klmnopqrst", "ignored");

        assertEquals("abcdefghij\nklmn", SseReader.readBody(call, 15));
    }

    @Test
    public void readBodyReturnsTheWholeBodyWhenWithinTheCap() throws IOException {
        FakeCall call = new FakeCall("line one", "line two");

        assertEquals("line one\nline two", SseReader.readBody(call, 1024));
    }

    @Test
    public void readBodyReturnsEmptyForAnEmptyBody() throws IOException {
        assertEquals("", SseReader.readBody(new FakeCall(), 1024));
    }

    @Test
    public void readBodyRejectsANonPositiveCap() {
        try {
            SseReader.readBody(new FakeCall("x"), 0);
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("positive"));
        } catch (IOException unexpected) {
            fail("unexpected I/O failure: " + unexpected);
        }
    }

    /** Line-oriented in-memory call mirroring the transport's CRLF stripping. */
    private static final class FakeCall implements HttpCall {

        private final String[] lines;
        @Nullable
        private final AiCancellationToken cancelToken;
        private final int cancelAtReadIndex;
        private int index;
        int reads;
        boolean closed;

        FakeCall(String... lines) {
            this(null, -1, lines);
        }

        FakeCall(AiCancellationToken token, int cancelAtReadIndex, String... lines) {
            this.lines = lines;
            this.cancelToken = token;
            this.cancelAtReadIndex = cancelAtReadIndex;
        }

        @Override
        public int getStatusCode() {
            return 200;
        }

        @Nullable
        @Override
        public String getHeaderField(@NonNull String name) {
            return null;
        }

        @Nullable
        @Override
        public String readLine() {
            if (index >= lines.length) {
                return null;
            }
            if (cancelAtReadIndex >= 0 && index == cancelAtReadIndex && cancelToken != null) {
                cancelToken.cancel();
            }
            reads++;
            return lines[index++];
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
