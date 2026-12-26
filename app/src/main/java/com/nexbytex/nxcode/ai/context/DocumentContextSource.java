package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.ai.AiContextKind;

import java.util.Locale;
import java.util.Objects;

/**
 * Context from one document the user attached through the system picker.
 *
 * <p>The text is a bounded snapshot taken while the picker grant was still
 * active: no persisted URI permission is kept, no file is re-read at send
 * time, and content only exists here after a successful, validated read. The
 * source is deliberately <b>unscoped</b> ({@link #getWorkspaceId()} is
 * {@code null}) because the user may attach a file from anywhere on the
 * device; the assistant still only sends what was explicitly picked.</p>
 *
 * <p>The id and description carry the display name (plus a URI hash for
 * deduplication), never the raw URI or the content.</p>
 */
public final class DocumentContextSource implements AssemblableContextSource {

    private final String id;
    private final String displayName;
    private final String detail;
    private final String text;

    /**
     * @param uri         picked document URI, used only to derive a stable id
     * @param displayName provider display name shown to the user
     * @param detail      short type/size summary shown next to the name
     * @param text        the successfully read, bounded document text
     */
    public DocumentContextSource(@NonNull String uri,
                                 @NonNull String displayName,
                                 @NonNull String detail,
                                 @NonNull String text) {
        Objects.requireNonNull(uri, "uri");
        this.displayName = Objects.requireNonNull(displayName, "displayName");
        this.detail = detail;
        this.text = Objects.requireNonNull(text, "text");
        this.id = "document:" + displayName + "@"
                + Integer.toHexString(uri.hashCode()).toLowerCase(Locale.ROOT);
    }

    @NonNull
    @Override
    public String getId() {
        return id;
    }

    @NonNull
    @Override
    public AiContextKind getKind() {
        return AiContextKind.DOCUMENT;
    }

    /** Documents are user-picked and not bound to the open workspace. */
    @Nullable
    @Override
    public String getWorkspaceId() {
        return null;
    }

    @NonNull
    @Override
    public String getDescription() {
        return detail.isEmpty()
                ? "Attached document " + displayName
                : "Attached document " + displayName + " (" + detail + ")";
    }

    @NonNull
    @Override
    public ContextReadResult readContent() {
        return ContextReadResult.ok(text);
    }

    /** Length of the snapshot, used to enforce the assistant's total budget. */
    public int getTextLength() {
        return text.length();
    }

    /** Summary only — no URI and no content. */
    @NonNull
    @Override
    public String toString() {
        return "DocumentContextSource{name=" + displayName
                + ", chars=" + text.length() + "}";
    }
}
