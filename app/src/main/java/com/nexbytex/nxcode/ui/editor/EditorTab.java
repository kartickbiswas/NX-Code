package com.nexbytex.nxcode.ui.editor;

public final class EditorTab {

    private final String id;
    private final String displayName;

    public EditorTab(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }
}
