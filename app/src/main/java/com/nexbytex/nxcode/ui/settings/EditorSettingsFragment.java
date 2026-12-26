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
 * Editor preferences screen. Every control here persists through {@link AppSettings}
 * and is consumed by {@code EditorSurfaceView} when a session is (re)opened — display
 * preferences (word wrap, line numbers, syntax colouring, font size) plus the tab size,
 * indentation and behaviour rules the editor applies to new keystrokes.
 */
public class EditorSettingsFragment extends BaseSettingsFragment {

    private AppSettings settings;
    private int fontSize;
    private TextView fontSizeView;

    @Override
    protected int getLayoutId() {
        return R.layout.fragment_settings_editor;
    }

    @Override
    protected int getTitleId() {
        return R.string.screen_editor_settings;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        settings = AppSettings.persisted(requireContext());

        wireFontStepper(view);
        wireSwitch(view, R.id.editor_word_wrap, settings.editorWordWrap(),
                settings::editorWordWrap);
        wireSwitch(view, R.id.editor_line_numbers, settings.editorLineNumbers(),
                settings::editorLineNumbers);
        wireSwitch(view, R.id.editor_syntax_highlight, settings.editorSyntaxHighlight(),
                settings::editorSyntaxHighlight);
        wireTabSize(view);
        wireIndentation(view);
        wireSwitch(view, R.id.editor_auto_indent, settings.editorAutoIndent(),
                settings::editorAutoIndent);
        wireSwitch(view, R.id.editor_auto_close_brackets, settings.editorAutoCloseBrackets(),
                settings::editorAutoCloseBrackets);
        wireSwitch(view, R.id.editor_auto_close_quotes, settings.editorAutoCloseQuotes(),
                settings::editorAutoCloseQuotes);
        wireSwitch(view, R.id.editor_highlight_current_line,
                settings.editorHighlightCurrentLine(), settings::editorHighlightCurrentLine);
        wireSwitch(view, R.id.editor_show_whitespace, settings.editorShowWhitespace(),
                settings::editorShowWhitespace);
    }

    private void wireFontStepper(@NonNull View view) {
        fontSize = settings.editorFontSize();
        fontSizeView = view.findViewById(R.id.editor_font_size_value);
        renderFontSize();
        view.findViewById(R.id.editor_font_size_minus).setOnClickListener(v -> {
            if (fontSize > AppSettings.EDITOR_FONT_SIZE_MIN) {
                fontSize--;
                settings.editorFontSize(fontSize);
                renderFontSize();
            }
        });
        view.findViewById(R.id.editor_font_size_plus).setOnClickListener(v -> {
            if (fontSize < AppSettings.EDITOR_FONT_SIZE_MAX) {
                fontSize++;
                settings.editorFontSize(fontSize);
                renderFontSize();
            }
        });
    }

    /** Tab size is a closed set of offered widths, so the choice is a radio group. */
    private void wireTabSize(@NonNull View view) {
        RadioGroup group = view.findViewById(R.id.editor_tab_size_group);
        group.check(tabSizeOptionId(settings.editorTabSize()));
        group.setOnCheckedChangeListener((radioGroup, checkedId) -> {
            int spaces = tabSizeOptionValue(checkedId);
            if (spaces > 0) {
                settings.editorTabSize(spaces);
            }
        });
    }

    private static int tabSizeOptionId(int spaces) {
        switch (spaces) {
            case AppSettings.EDITOR_TAB_SIZE_MIN:
                return R.id.editor_tab_size_2;
            case AppSettings.EDITOR_TAB_SIZE_MAX:
                return R.id.editor_tab_size_8;
            case AppSettings.EDITOR_TAB_SIZE_DEFAULT:
            default:
                return R.id.editor_tab_size_4;
        }
    }

    private static int tabSizeOptionValue(int checkedId) {
        if (checkedId == R.id.editor_tab_size_2) {
            return AppSettings.EDITOR_TAB_SIZE_MIN;
        }
        if (checkedId == R.id.editor_tab_size_8) {
            return AppSettings.EDITOR_TAB_SIZE_MAX;
        }
        if (checkedId == R.id.editor_tab_size_4) {
            return AppSettings.EDITOR_TAB_SIZE_DEFAULT;
        }
        return 0;
    }

    private void wireIndentation(@NonNull View view) {
        RadioGroup group = view.findViewById(R.id.editor_indentation_group);
        group.check(settings.editorIndentWithTabs()
                ? R.id.editor_indentation_tabs : R.id.editor_indentation_spaces);
        group.setOnCheckedChangeListener((radioGroup, checkedId) ->
                settings.editorIndentWithTabs(checkedId == R.id.editor_indentation_tabs));
    }

    private void wireSwitch(@NonNull View view, int rowId, boolean current,
                            BooleanConsumer consumer) {
        SettingsSwitchRowView row = view.findViewById(rowId);
        if (row == null) {
            return;
        }
        row.setChecked(current);
        row.setOnCheckedChangeListener((button, isChecked) -> consumer.accept(isChecked));
    }

    private void renderFontSize() {
        fontSizeView.setText(getString(R.string.editor_font_size_value, fontSize));
    }

    /** Small helper so switch wiring stays a one-liner per preference. */
    private interface BooleanConsumer {
        void accept(boolean value);
    }
}
