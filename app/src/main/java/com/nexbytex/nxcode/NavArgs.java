package com.nexbytex.nxcode;

public final class NavArgs {

    public static final String WORKSPACE_ID = "workspaceId";

    /** Opens the plugin management screen straight into the local package picker. */
    public static final String AUTO_INSTALL_PACKAGE = "autoInstallPackage";

    /** Preselects a development type when Create Project is opened from the Store. */
    public static final String PRESET_PROJECT_TYPE = "presetProjectType";

    /** IDE tool panel to show first, used when a notification opens the workspace. */
    public static final String INITIAL_TOOL = "initialTool";

    private NavArgs() {
    }
}
