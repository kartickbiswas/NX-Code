package com.nexbytex.nxcode.ai.context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Pure list operations for the assistant's pending context attachments.
 * Adding an item with an id that is already present <b>replaces</b> it, so a
 * file can never appear twice and re-attaching an edited buffer refreshes the
 * source instead of stacking a stale duplicate copy.
 */
public final class AiContextAttachments {

    private AiContextAttachments() {
    }

    /** Appends, or replaces the existing attachment with the same id. */
    @NonNull
    public static List<AiContextAttachment> add(
            @NonNull List<AiContextAttachment> current,
            @NonNull AiContextAttachment attachment) {
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(attachment, "attachment");
        List<AiContextAttachment> next = new ArrayList<>(current.size() + 1);
        boolean replaced = false;
        for (AiContextAttachment existing : current) {
            if (existing.getId().equals(attachment.getId())) {
                next.add(attachment);
                replaced = true;
            } else {
                next.add(existing);
            }
        }
        if (!replaced) {
            next.add(attachment);
        }
        return Collections.unmodifiableList(next);
    }

    /** Returns a list without the attachment with this id. */
    @NonNull
    public static List<AiContextAttachment> remove(
            @NonNull List<AiContextAttachment> current,
            @NonNull String id) {
        List<AiContextAttachment> next = new ArrayList<>(current.size());
        for (AiContextAttachment existing : current) {
            if (!existing.getId().equals(id)) {
                next.add(existing);
            }
        }
        return Collections.unmodifiableList(next);
    }

    public static boolean contains(@NonNull List<AiContextAttachment> current,
                                   @NonNull String id) {
        for (AiContextAttachment existing : current) {
            if (existing.getId().equals(id)) {
                return true;
            }
        }
        return false;
    }

    /** Sources in attachment order; the assembler keeps that order deterministically. */
    @NonNull
    public static List<AssemblableContextSource> sourcesOf(
            @NonNull List<AiContextAttachment> attachments) {
        List<AssemblableContextSource> sources = new ArrayList<>(attachments.size());
        for (AiContextAttachment attachment : attachments) {
            sources.add(attachment.getSource());
        }
        return sources;
    }

    @Nullable
    public static AiContextAttachment find(@NonNull List<AiContextAttachment> current,
                                           @NonNull String id) {
        for (AiContextAttachment existing : current) {
            if (existing.getId().equals(id)) {
                return existing;
            }
        }
        return null;
    }
}
