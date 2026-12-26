package com.nexbytex.nxcode.ui.settings;

import android.os.Bundle;
import android.view.View;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.AppSettings;

/**
 * Terminal appearance and session preferences. Every control on this screen is
 * backed by a persisted setting; unsupported choices (alternate shells, clearing
 * history on new sessions) are shown as non-interactive explanations instead of
 * switches that would do nothing.
 */
public class TerminalSettingsFragment extends BaseSettingsFragment {

    private AppSettings settings;
    private int fontSize;
    private TextView fontSizeView;

    @Override
    protected int getLayoutId() {
        return R.layout.fragment_settings_terminal;
    }

    @Override
    protected int getTitleId() {
        return R.string.screen_terminal_settings;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        settings = AppSettings.persisted(requireContext());

        fontSize = settings.terminalFontSize();
        fontSizeView = view.findViewById(R.id.terminal_settings_font_value);
        renderFontSize();
        view.findViewById(R.id.terminal_settings_font_minus)
                .setOnClickListener(v -> changeFontSize(-1));
        view.findViewById(R.id.terminal_settings_font_plus)
                .setOnClickListener(v -> changeFontSize(1));

        bindCursorStyle(view);
        bindCursorBlink(view);
        bindScrollback(view);
    }

    private void changeFontSize(int delta) {
        int next = Math.max(AppSettings.TERMINAL_FONT_SIZE_MIN,
                Math.min(AppSettings.TERMINAL_FONT_SIZE_MAX, fontSize + delta));
        if (next == fontSize) {
            return;
        }
        fontSize = next;
        settings.terminalFontSize(fontSize);
        renderFontSize();
    }

    private void renderFontSize() {
        fontSizeView.setText(getString(R.string.terminal_settings_font_size_value, fontSize));
    }

    private void bindCursorStyle(@NonNull View view) {
        RadioGroup group = view.findViewById(R.id.terminal_settings_cursor_group);
        int style = settings.terminalCursorStyle();
        if (style == AppSettings.TERMINAL_CURSOR_STYLE_UNDERLINE) {
            group.check(R.id.terminal_settings_cursor_underline);
        } else if (style == AppSettings.TERMINAL_CURSOR_STYLE_BAR) {
            group.check(R.id.terminal_settings_cursor_bar);
        } else {
            group.check(R.id.terminal_settings_cursor_block);
        }
        group.setOnCheckedChangeListener((radioGroup, checkedId) -> {
            if (checkedId == R.id.terminal_settings_cursor_underline) {
                settings.terminalCursorStyle(AppSettings.TERMINAL_CURSOR_STYLE_UNDERLINE);
            } else if (checkedId == R.id.terminal_settings_cursor_bar) {
                settings.terminalCursorStyle(AppSettings.TERMINAL_CURSOR_STYLE_BAR);
            } else if (checkedId == R.id.terminal_settings_cursor_block) {
                settings.terminalCursorStyle(AppSettings.TERMINAL_CURSOR_STYLE_BLOCK);
            }
        });
    }

    private void bindCursorBlink(@NonNull View view) {
        SettingsSwitchRowView row = view.findViewById(R.id.terminal_settings_blink);
        row.setChecked(settings.terminalCursorBlink());
        row.setOnCheckedChangeListener((button, checked) ->
                settings.terminalCursorBlink(checked));
    }

    private void bindScrollback(@NonNull View view) {
        RadioGroup group = view.findViewById(R.id.terminal_settings_scrollback_group);
        group.check(scrollbackOptionId(settings.terminalScrollbackRows()));
        group.setOnCheckedChangeListener((radioGroup, checkedId) -> {
            int rows = scrollbackOptionRows(checkedId);
            if (rows > 0) {
                settings.terminalScrollbackRows(rows);
            }
        });
    }

    private static int scrollbackOptionId(int rows) {
        switch (rows) {
            case 500:
                return R.id.terminal_settings_scrollback_500;
            case 1000:
                return R.id.terminal_settings_scrollback_1000;
            case 10000:
                return R.id.terminal_settings_scrollback_10000;
            case 5000:
            default:
                return R.id.terminal_settings_scrollback_5000;
        }
    }

    private static int scrollbackOptionRows(int checkedId) {
        if (checkedId == R.id.terminal_settings_scrollback_500) {
            return 500;
        }
        if (checkedId == R.id.terminal_settings_scrollback_1000) {
            return 1000;
        }
        if (checkedId == R.id.terminal_settings_scrollback_5000) {
            return 5000;
        }
        if (checkedId == R.id.terminal_settings_scrollback_10000) {
            return 10000;
        }
        return 0;
    }
}
