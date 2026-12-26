package com.nexbytex.nxcode.ui.settings;

import android.os.Bundle;
import android.view.View;
import android.widget.RadioGroup;

import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.ThemePrefs;
import com.nexbytex.nxcode.ui.common.AppearanceTheme;

public class AppearanceSettingsFragment extends BaseSettingsFragment {
    @Override
    protected int getLayoutId() {
        return R.layout.fragment_settings_appearance;
    }

    @Override
    protected int getTitleId() {
        return R.string.screen_appearance;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        wireThemeGroup(view);
        wireAccentGroup(view);
        wireDynamicColor(view);
        wireReduceMotion(view);
    }

    private void wireThemeGroup(View view) {
        RadioGroup group = view.findViewById(R.id.appearance_theme_group);
        String mode = ThemePrefs.getThemeMode(requireContext());
        int checkedId;
        if (ThemePrefs.MODE_LIGHT.equals(mode)) {
            checkedId = R.id.appearance_theme_light;
        } else if (ThemePrefs.MODE_DARK.equals(mode)) {
            checkedId = R.id.appearance_theme_dark;
        } else {
            checkedId = R.id.appearance_theme_system;
        }
        group.check(checkedId);
        group.setOnCheckedChangeListener((g, id) -> {
            String selected;
            if (id == R.id.appearance_theme_light) {
                selected = ThemePrefs.MODE_LIGHT;
            } else if (id == R.id.appearance_theme_dark) {
                selected = ThemePrefs.MODE_DARK;
            } else {
                selected = ThemePrefs.MODE_SYSTEM;
            }
            if (selected.equals(ThemePrefs.getThemeMode(requireContext()))) {
                return;
            }
            ThemePrefs.setThemeMode(requireContext(), selected);
            ThemePrefs.apply(requireContext());
        });
    }

    private void wireAccentGroup(View view) {
        RadioGroup group = view.findViewById(R.id.appearance_accent_group);
        AppSettings settings = AppSettings.persisted(requireContext());
        group.check(accentViewId(settings.accentColor()));
        group.setOnCheckedChangeListener((g, id) -> {
            String selected = accentForViewId(id);
            if (selected.equals(settings.accentColor())) {
                return;
            }
            settings.accentColor(selected);
            // The accent is a theme overlay applied before content inflation.
            requireActivity().recreate();
        });
    }

    private void wireDynamicColor(View view) {
        SettingsSwitchRowView row = view.findViewById(R.id.appearance_dynamic_colors);
        boolean available = AppearanceTheme.isDynamicColorAvailable();
        boolean enabled = available && AppSettings.persisted(requireContext()).dynamicColor();

        row.setSwitchEnabled(available);
        row.setRowSubtitle(available
                ? getString(R.string.appearance_dynamic_colors_sub)
                : getString(R.string.appearance_dynamic_colors_unsupported));
        row.setChecked(enabled);
        setAccentControlsEnabled(view, !enabled);
        row.setOnCheckedChangeListener((button, checked) -> {
            AppSettings.persisted(requireContext()).dynamicColor(checked);
            setAccentControlsEnabled(view, !checked);
            requireActivity().recreate();
        });
    }

    private void wireReduceMotion(View view) {
        SettingsSwitchRowView row = view.findViewById(R.id.appearance_reduce_motion);
        AppSettings settings = AppSettings.persisted(requireContext());
        row.setChecked(settings.reduceMotion());
        row.setOnCheckedChangeListener((button, checked) -> settings.reduceMotion(checked));
    }

    private void setAccentControlsEnabled(View view, boolean enabled) {
        RadioGroup group = view.findViewById(R.id.appearance_accent_group);
        group.setEnabled(enabled);
        for (int i = 0; i < group.getChildCount(); i++) {
            group.getChildAt(i).setEnabled(enabled);
        }
        View note = view.findViewById(R.id.appearance_accent_dynamic_note);
        if (note != null) {
            note.setVisibility(enabled ? View.GONE : View.VISIBLE);
        }
    }

    private static String accentForViewId(@IdRes int id) {
        if (id == R.id.appearance_accent_teal) {
            return AppSettings.ACCENT_TEAL;
        }
        if (id == R.id.appearance_accent_green) {
            return AppSettings.ACCENT_GREEN;
        }
        if (id == R.id.appearance_accent_indigo) {
            return AppSettings.ACCENT_INDIGO;
        }
        if (id == R.id.appearance_accent_orange) {
            return AppSettings.ACCENT_ORANGE;
        }
        return AppSettings.ACCENT_BLUE;
    }

    @IdRes
    private static int accentViewId(@NonNull String accent) {
        switch (accent) {
            case AppSettings.ACCENT_TEAL:
                return R.id.appearance_accent_teal;
            case AppSettings.ACCENT_GREEN:
                return R.id.appearance_accent_green;
            case AppSettings.ACCENT_INDIGO:
                return R.id.appearance_accent_indigo;
            case AppSettings.ACCENT_ORANGE:
                return R.id.appearance_accent_orange;
            case AppSettings.ACCENT_BLUE:
            default:
                return R.id.appearance_accent_blue;
        }
    }
}
