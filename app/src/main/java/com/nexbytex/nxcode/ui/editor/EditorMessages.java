package com.nexbytex.nxcode.ui.editor;

import androidx.annotation.StringRes;

import com.nexbytex.nxcode.R;

/**
 * English fallbacks for the editor's user-facing messages, used when the editor state is
 * exercised without a live Application to resolve resources. The literals mirror the
 * defaults in {@code res/values/strings.xml} one-to-one, so a message read on the JVM
 * matches what the app shows. Translated resources still win whenever a Context exists.
 */
final class EditorMessages {

    private EditorMessages() {
    }

    static String textFor(@StringRes int resId) {
        if (resId == R.string.toast_op_failed) {
            return "That didn't work. Check storage access and try again.";
        }
        if (resId == R.string.explorer_error_unreadable) {
            return "This folder can't be read. Storage access may have been revoked.";
        }
        if (resId == R.string.toast_save_failed) {
            return "Couldn't save this file. Check storage access and try again.";
        }
        if (resId == R.string.editor_drafts_recovered) {
            return "Recovered %1$d unsaved draft(s).";
        }
        if (resId == R.string.editor_drafts_recovered_conflicts) {
            return "Unsaved drafts were recovered. Files that changed on disk were reopened "
                    + "separately so they cannot be overwritten.";
        }
        if (resId == R.string.editor_drafts_corrupted) {
            return "Some saved drafts were damaged and could not be recovered.";
        }
        if (resId == R.string.editor_drafts_not_persisted) {
            return "Couldn't save your unsaved drafts locally.";
        }
        if (resId == R.string.editor_drafts_limit_reached) {
            return "Some unsaved drafts exceeded the recovery limit and may not survive a "
                    + "restart. Save your work to keep it.";
        }
        if (resId == R.string.editor_draft_file_conflict) {
            return "%1$s changed on disk. Your unsaved edits were kept in a separate tab "
                    + "instead of overwriting the file.";
        }
        if (resId == R.string.editor_file_too_large) {
            return "This file is too large to open in the editor (limit 4 MB). Use another "
                    + "tool for large or binary files.";
        }
        if (resId == R.string.editor_file_binary) {
            return "This looks like a binary file, so it can't be opened as text.";
        }
        return "";
    }

    static String textFor(@StringRes int resId, Object... args) {
        String template = textFor(resId);
        return args.length == 0
                ? template : String.format(java.util.Locale.getDefault(), template, args);
    }
}
