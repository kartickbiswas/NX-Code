package com.nexbytex.nxcode.ai;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Shared hand-rolled fakes for the AI core tests — this project uses no
 * mocking library (mirrors the nested-fake style of the terminal tests).
 */
final class AiTestFakes {

    private AiTestFakes() {
    }

    /** Configurable provider: counts executions, runs the injected behavior. */
    static final class FakeProvider implements AiProvider {

        interface Behavior {
            void run(AiRequest request, AiProviderObserver observer, AiCancellationToken cancellation);
        }

        private final String id;
        private final boolean available;
        private final Behavior behavior;

        volatile int executions;

        FakeProvider(String id, boolean available, Behavior behavior) {
            this.id = id;
            this.available = available;
            this.behavior = behavior;
        }

        /** Provider that immediately reports a successful empty-stream result. */
        static FakeProvider completing(String id) {
            return new FakeProvider(id, true,
                    (request, observer, cancellation) -> observer.onCompleted("ok", AiFinishReason.STOP));
        }

        /** Provider that does nothing and returns — a contract violation. */
        static FakeProvider silent(String id) {
            return new FakeProvider(id, true, (request, observer, cancellation) -> { });
        }

        @NonNull
        @Override
        public String getId() {
            return id;
        }

        @NonNull
        @Override
        public String getDisplayName() {
            return "Fake " + id;
        }

        @NonNull
        @Override
        public AiProviderCapabilities getCapabilities() {
            return AiProviderCapabilities.of(true, true);
        }

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public void execute(@NonNull AiRequest request,
                            @NonNull AiProviderObserver observer,
                            @NonNull AiCancellationToken cancellation) {
            executions++;
            behavior.run(request, observer, cancellation);
        }
    }

    /** Records listener events for order/terminal assertions. */
    static final class RecordingListener implements AiStreamListener {

        final List<AiStreamEvent> events = new CopyOnWriteArrayList<>();

        @Override
        public void onEvent(@NonNull AiStreamEvent event) {
            events.add(event);
        }

        List<AiStreamEvent.Kind> kinds() {
            List<AiStreamEvent.Kind> result = new ArrayList<>();
            for (AiStreamEvent event : events) {
                result.add(event.getKind());
            }
            return result;
        }
    }
}
