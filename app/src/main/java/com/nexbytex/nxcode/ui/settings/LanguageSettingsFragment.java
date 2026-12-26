package com.nexbytex.nxcode.ui.settings;

import com.nexbytex.nxcode.R;

public class LanguageSettingsFragment extends BaseSettingsFragment {
    @Override
    protected int getLayoutId() {
        return R.layout.fragment_settings_language;
    }

    @Override
    protected int getTitleId() {
        return R.string.screen_language_settings;
    }
}
