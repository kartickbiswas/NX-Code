package com.nexbytex.nxcode.ai.remote;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiContextKind;
import com.nexbytex.nxcode.ai.context.AssemblableContextSource;
import com.nexbytex.nxcode.ai.context.ContextReadResult;

/** A fixed-content context source shared by the remote-provider payload tests. */
final class RemoteContextFakes {

    private RemoteContextFakes() {
    }

    static AssemblableContextSource source(String label, String content) {
        return new ControlledSource(label, content);
    }

    private static final class ControlledSource implements AssemblableContextSource {

        private final String label;
        private final String content;

        ControlledSource(String label, String content) {
            this.label = label;
            this.content = content;
        }

        @NonNull
        @Override
        public String getId() {
            return label;
        }

        @NonNull
        @Override
        public AiContextKind getKind() {
            return AiContextKind.EDITOR;
        }

        @Nullable
        @Override
        public String getWorkspaceId() {
            return null;
        }

        @NonNull
        @Override
        public String getDescription() {
            return label;
        }

        @NonNull
        @Override
        public ContextReadResult readContent() {
            return ContextReadResult.ok(content);
        }
    }
}
