package com.nexbytex.nxcode.ui.editor;

import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ToggleButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.nexbytex.nxcode.NavArgs;
import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.editor.EditorLanguage;
import com.nexbytex.nxcode.ui.ide.IdeSessionViewModel;
import com.nexbytex.nxcode.ui.ide.IdeWorkspaceFragment;
import com.nexbytex.nxcode.ui.run.RunTarget;
import com.nexbytex.nxcode.ui.run.RunTargetResolver;
import com.nexbytex.nxcode.ui.run.RunViewModel;
import com.nexbytex.nxcode.ui.run.RunViewModelFactory;

import java.util.Collections;
import java.util.List;

public class CodeEditorFragment extends Fragment {

    private EditorTabsViewModel tabsViewModel;
    @Nullable
    private EditorSurfaceView surface;

    /** True while the fragment is pushing VM text into the surface, to ignore echo edits. */
    private boolean updatingSurface;
    /** Last rendered strip state, so typing doesn't re-inflate the tab strip per keystroke. */
    @Nullable
    private String renderKey;
    /**
     * Document currently rendered in the surface. Content-only emissions carry the same
     * object as the edit that produced them; rebinding those would call setText() and
     * reset the caret to the start of the file, which is the Enter-key regression.
     */
    @Nullable
    private EditorDocument boundDocument;
    private boolean hasBoundDocument;
    /** Tab whose buffer is bound; changes mark a real tab switch for history grouping. */
    @Nullable
    private String boundTabId;

    /** Accessible zoom entry point in the editor status bar. */
    @Nullable
    private ImageButton zoomButton;
    private int zoomSp = AppSettings.EDITOR_FONT_SIZE_DEFAULT;

    /** Run action in the status bar; enabled only for genuinely runnable contexts. */
    @Nullable
    private ImageButton runButton;
    @Nullable
    private RunViewModel runViewModel;
    /** True from Run tap until the preview opens or a failure is reported (launch guard). */
    private boolean launching;
    /** Target for the current record + active file, recomputed in refreshRunState(). */
    @Nullable
    private RunTarget runTarget;
    /** Key of the last "Run unavailable" explanation, so it is shown once per context. */
    @Nullable
    private String disabledMessageKey;
    /** Workspace this editor belongs to; Save As creates files under its root. */
    private String workspaceId = "";

    /** Find bar views; all null after onDestroyView. */
    @Nullable
    private View findBar;
    @Nullable
    private EditText findQuery;
    @Nullable
    private EditText replaceQuery;
    @Nullable
    private TextView findCount;
    @Nullable
    private ToggleButton findCase;
    @Nullable
    private ImageButton findPrev;
    @Nullable
    private ImageButton findNext;
    @Nullable
    private View replaceButton;
    @Nullable
    private View replaceAllButton;
    /** Matches for the current query, left to right; empty when the query has no hits. */
    private List<FindReplaceEngine.Match> findMatches = Collections.emptyList();
    /** Index of the highlighted match in {@link #findMatches}, or -1. */
    private int findCandidateIndex = -1;
    /**
     * True while the find bar itself edits the buffer. The edit still reaches the tab
     * ViewModel (dirty tracking), but find overlays are left for the caller to rebuild.
     */
    private boolean applyingFindEdit;

    /** Undo/redo entry points in the tab strip, enabled from the selected tab's history. */
    @Nullable
    private ImageButton undoButton;
    @Nullable
    private ImageButton redoButton;
    /** True while a history step rewrites the buffer, so that rewrite is not recorded again. */
    private boolean applyingHistoryEdit;
    /** Change captured by beforeTextChanged/onTextChanged until afterTextChanged records it. */
    @Nullable
    private String pendingRemovedText;
    @Nullable
    private String pendingInsertedText;
    private int pendingEditStart;
    private int pendingSelectionBeforeStart;
    private int pendingSelectionBeforeEnd;

    /**
     * Current text selection in the editor surface, or {@code ""} when nothing
     * is selected or the view is gone. Read-only: it never changes the
     * selection or editing state. Used by the AI assistant's "selected code"
     * context action.
     */
    @NonNull
    public String getSelectedText() {
        EditorSurfaceView current = surface;
        return current == null ? "" : current.getSelectedText();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_code_editor, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        Bundle runArgs = getArguments();
        workspaceId = runArgs == null ? "" : runArgs.getString(NavArgs.WORKSPACE_ID, "");
        if (workspaceId == null) {
            workspaceId = "";
        }
        tabsViewModel = new ViewModelProvider(
                requireParentFragment(),
                new EditorTabsViewModelFactory(requireContext(), workspaceId))
                .get(EditorTabsViewModel.class);

        surface = view.findViewById(R.id.editor_surface);
        wireZoomControls(view);
        wireFindReplace(view);
        wireHistoryControls(view);
        applyEditorPreferences();

        view.findViewById(R.id.editor_tab_add).setOnClickListener(v ->
                tabsViewModel.addUntitledTab(getString(R.string.editor_untitled_prefix)));

        ImageButton save = view.findViewById(R.id.editor_save);
        save.setOnClickListener(v -> tabsViewModel.saveSelected(
                new EditorTabsViewModel.SaveCallback() {
                    @Override
                    public void onSaved() {
                        showSavedToast();
                    }

                    @Override
                    public void onSaveFailed() {
                        // The failure message event already tells the user; nothing to add.
                    }
                }));

        runViewModel = new ViewModelProvider(
                requireParentFragment(), new RunViewModelFactory(requireContext()))
                .get(RunViewModel.class);
        runViewModel.initialize(workspaceId);

        runButton = view.findViewById(R.id.editor_run);
        runButton.setOnClickListener(v -> requestRun());

        attachSurfaceWatcher();
        attachSelectionWatcher();

        tabsViewModel.getTabs().observe(getViewLifecycleOwner(), tabs -> render(view));
        tabsViewModel.getSelectedTabId().observe(getViewLifecycleOwner(), id -> {
            onSelectedTabChanged(id);
            render(view);
        });
        tabsViewModel.getSelectedDocument().observe(getViewLifecycleOwner(), document -> {
            // Content-only emissions carry the same document object and the surface
            // already shows that text. Rebinding them would push the buffer through
            // setContent()/setText() again — and setText() resets the caret to offset 0
            // whenever the two strings briefly disagree. Only a different document
            // (tab switch, first load, Save As) needs the surface text replaced.
            if (!hasBoundDocument || document != boundDocument) {
                bindDocument(document);
            }
            refreshRunState();
        });
        runViewModel.getRecord().observe(getViewLifecycleOwner(), record -> refreshRunState());
        runViewModel.getEntryEvent().observe(getViewLifecycleOwner(), event -> {
            if (event == null) {
                return;
            }
            runViewModel.clearEntryEvent();
            if (event.isSuccess()) {
                openPreview(event.getBaseTreeUri(), event.getEntryPath());
            } else {
                Toast.makeText(requireContext(), event.getErrorRes(),
                        Toast.LENGTH_SHORT).show();
                finishLaunch();
            }
        });
        tabsViewModel.getMessageEvent().observe(getViewLifecycleOwner(), message -> {
            if (message != null) {
                Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
                tabsViewModel.clearMessageEvent();
            }
        });
        tabsViewModel.getSaveAsRequestEvent().observe(getViewLifecycleOwner(), tabId -> {
            if (tabId != null) {
                tabsViewModel.clearSaveAsRequestEvent();
                showSaveAsDialog(tabId);
            }
        });
        render(view);
    }

    @Override
    public void onResume() {
        super.onResume();
        // Settings can be changed while this editor sits on the back stack; re-apply so
        // an already-open session picks them up without waiting for a view rebuild.
        applyEditorPreferences();
    }

    @Override
    public void onPause() {
        super.onPause();
        // The app may be killed in the background: push the debounced draft write now.
        flushDrafts();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (hidden) {
            // Switching IDE panels hides this fragment without stopping it, so this is
            // the only lifecycle signal before the editor leaves the screen.
            flushDrafts();
        }
    }

    private void flushDrafts() {
        if (tabsViewModel != null) {
            tabsViewModel.flushDraftsNow();
        }
    }

    /**
     * Pushes the persisted editor preferences into the surface. Display preferences only
     * change presentation, and behaviour preferences only change what future keystrokes
     * insert — applying either never rewrites a buffer, so selections and dirty state are
     * untouched.
     */
    private void applyEditorPreferences() {
        if (surface == null) {
            return;
        }
        AppSettings settings = AppSettings.persisted(requireContext());
        surface.applyPreferences(settings.editorFontSize(), settings.editorLineNumbers(),
                settings.editorWordWrap(), settings.editorSyntaxHighlight());
        surface.applyBehaviorPreferences(
                new EditorBehaviorEngine.Config(settings.editorTabSize(),
                        settings.editorIndentWithTabs(), settings.editorAutoIndent(),
                        settings.editorAutoCloseBrackets(), settings.editorAutoCloseQuotes()),
                settings.editorHighlightCurrentLine(), settings.editorShowWhitespace());
        zoomSp = surface.getFontSizeSp();
        renderZoom();
    }

    // ------------------------------------------------------------------ zoom

    private void wireZoomControls(@NonNull View view) {
        zoomButton = view.findViewById(R.id.editor_zoom);
        zoomButton.setOnClickListener(this::showZoomMenu);
        if (surface != null) {
            surface.setOnZoomFinishedListener(this::applyZoom);
        }
    }

    /** Zoom In, Zoom Out and Reset, with the current size shown and limits disabled. */
    private void showZoomMenu(@NonNull View anchor) {
        PopupMenu popup = new PopupMenu(requireContext(), anchor);
        popup.getMenuInflater().inflate(R.menu.editor_zoom_menu, popup.getMenu());

        MenuItem current = popup.getMenu().findItem(R.id.editor_zoom_current);
        current.setTitle(getString(R.string.editor_zoom_current, zoomSp));
        popup.getMenu().findItem(R.id.editor_zoom_in)
                .setEnabled(zoomSp < AppSettings.EDITOR_FONT_SIZE_MAX);
        popup.getMenu().findItem(R.id.editor_zoom_out)
                .setEnabled(zoomSp > AppSettings.EDITOR_FONT_SIZE_MIN);
        MenuItem reset = popup.getMenu().findItem(R.id.editor_zoom_reset);
        reset.setTitle(getString(R.string.editor_zoom_reset_to,
                AppSettings.EDITOR_FONT_SIZE_DEFAULT));
        reset.setEnabled(zoomSp != AppSettings.EDITOR_FONT_SIZE_DEFAULT);

        popup.setOnMenuItemClickListener(item -> {
            int itemId = item.getItemId();
            if (itemId == R.id.editor_zoom_in) {
                applyZoom(zoomSp + 1);
                return true;
            }
            if (itemId == R.id.editor_zoom_out) {
                applyZoom(zoomSp - 1);
                return true;
            }
            if (itemId == R.id.editor_zoom_reset) {
                applyZoom(AppSettings.EDITOR_FONT_SIZE_DEFAULT);
                return true;
            }
            return false;
        });
        popup.show();
    }

    /**
     * Applies and persists one zoom level. Presentation only: the surface resizes its
     * text and gutter, while the buffer, caret, selection and dirty flag are untouched.
     */
    private void applyZoom(int fontSizeSp) {
        if (surface == null) {
            return;
        }
        surface.setFontSizeSp(fontSizeSp);
        zoomSp = surface.getFontSizeSp();
        AppSettings.persisted(requireContext()).editorFontSize(zoomSp);
        renderZoom();
        if (zoomButton != null) {
            zoomButton.announceForAccessibility(
                    getString(R.string.cd_editor_zoom_value, zoomSp));
        }
    }

    private void renderZoom() {
        if (zoomButton != null) {
            zoomButton.setContentDescription(
                    getString(R.string.cd_editor_zoom_value, zoomSp));
        }
    }

    // -------------------------------------------------------- find & replace

    private void wireFindReplace(@NonNull View view) {
        findBar = view.findViewById(R.id.editor_find_bar);
        findQuery = view.findViewById(R.id.editor_find_query);
        replaceQuery = view.findViewById(R.id.editor_replace_query);
        findCount = view.findViewById(R.id.editor_find_count);
        findCase = view.findViewById(R.id.editor_find_case);
        findPrev = view.findViewById(R.id.editor_find_previous);
        findNext = view.findViewById(R.id.editor_find_next);
        replaceButton = view.findViewById(R.id.editor_replace);
        replaceAllButton = view.findViewById(R.id.editor_replace_all);

        view.findViewById(R.id.editor_find).setOnClickListener(v -> toggleFindBar());
        view.findViewById(R.id.editor_find_close).setOnClickListener(v ->
                dismissFindBar(true));
        findPrev.setOnClickListener(v -> findPrevious());
        findNext.setOnClickListener(v -> findNext());
        replaceButton.setOnClickListener(v -> replaceCurrent());
        replaceAllButton.setOnClickListener(v -> replaceAllMatches());
        findCase.setOnCheckedChangeListener((button, checked) -> refreshFindMatches());

        findQuery.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable editable) {
                refreshFindMatches();
            }
        });
        findQuery.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || isEnterKey(event)) {
                findNext();
                return true;
            }
            return false;
        });
        replaceQuery.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE || isEnterKey(event)) {
                replaceCurrent();
                return true;
            }
            return false;
        });

        renderFindState("", Collections.emptyList());
    }

    private static boolean isEnterKey(@Nullable KeyEvent event) {
        return event != null
                && event.getAction() == KeyEvent.ACTION_DOWN
                && (event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                || event.getKeyCode() == KeyEvent.KEYCODE_NUMPAD_ENTER);
    }

    /** Shows or closes the bar. Opening with a one-line selection prefills the query. */
    private void toggleFindBar() {
        if (isFindBarVisible()) {
            dismissFindBar(true);
            return;
        }
        if (findBar == null || findQuery == null || surface == null) {
            return;
        }
        String selected = surface.getSelectedText();
        boolean seedable = !selected.isEmpty()
                && selected.indexOf('\n') < 0 && selected.indexOf('\r') < 0;
        if (textOf(findQuery).isEmpty() && seedable) {
            findQuery.setText(selected);
            findQuery.setSelection(findQuery.getText().length());
        } else {
            findQuery.selectAll();
        }
        findBar.setVisibility(View.VISIBLE);
        showKeyboard(findQuery);
        refreshFindMatches();
    }

    /**
     * Hides the bar and removes only the find overlays. The buffer, its caret/selection
     * and the dirty flag are untouched; focus optionally returns to the text so typing
     * can continue where the user left off.
     */
    private void dismissFindBar(boolean returnFocus) {
        if (findBar == null) {
            return;
        }
        findBar.setVisibility(View.GONE);
        findMatches = Collections.emptyList();
        findCandidateIndex = -1;
        if (surface != null) {
            surface.clearFindMatches();
        }
        if (returnFocus && surface != null) {
            // The IME follows the focus into the buffer, so typing continues immediately.
            surface.focusEditor();
        } else if (findQuery != null) {
            hideKeyboard(findQuery);
        }
        renderFindState("", findMatches);
    }

    private boolean isFindBarVisible() {
        return findBar != null && findBar.getVisibility() == View.VISIBLE;
    }

    private boolean isCaseSensitiveFind() {
        return findCase != null && findCase.isChecked();
    }

    /**
     * Recomputes matches for the current query and repaints the highlights. The
     * highlighted candidate is the exact selection when it is a match, otherwise the
     * first match at or after the caret (wrapping), so opening Find over a selection
     * does not jump away from it.
     */
    private void refreshFindMatches() {
        if (!isFindBarVisible() || surface == null || findQuery == null) {
            return;
        }
        String query = textOf(findQuery);
        findMatches = FindReplaceEngine.findAll(
                surface.getContent(), query, isCaseSensitiveFind());
        findCandidateIndex = FindReplaceEngine.candidateIndex(
                findMatches, surface.getSelectionStart(), surface.getSelectionEnd());
        surface.setFindMatches(findMatches, findCandidateIndex);
        renderFindState(query, findMatches);
    }

    private void renderFindState(@NonNull String query,
                                 @NonNull List<FindReplaceEngine.Match> matches) {
        if (findCount == null) {
            return;
        }
        if (query.isEmpty()) {
            findCount.setText("");
        } else if (matches.isEmpty()) {
            findCount.setText(R.string.editor_find_no_matches);
        } else {
            int active = findCandidateIndex < 0 ? 1 : findCandidateIndex + 1;
            findCount.setText(getString(R.string.editor_find_count, active, matches.size()));
        }
        boolean canNavigate = !matches.isEmpty();
        if (findPrev != null) {
            findPrev.setEnabled(canNavigate);
        }
        if (findNext != null) {
            findNext.setEnabled(canNavigate);
        }
        if (replaceButton != null) {
            replaceButton.setEnabled(canNavigate);
        }
        if (replaceAllButton != null) {
            replaceAllButton.setEnabled(canNavigate);
        }
    }

    /**
     * Next: selects the highlighted candidate unless it is already the selection, in
     * which case it advances past that match and wraps. The query field keeps focus, so
     * navigating never dismisses the keyboard or moves the editing position.
     */
    private void findNext() {
        if (surface == null) {
            return;
        }
        refreshFindMatches();
        if (findMatches.isEmpty() || findCandidateIndex < 0) {
            return;
        }
        FindReplaceEngine.Match active = findMatches.get(findCandidateIndex);
        int index = findCandidateIndex;
        if (surface.getSelectionStart() == active.getStart()
                && surface.getSelectionEnd() == active.getEnd()) {
            index = FindReplaceEngine.nextIndex(findMatches, active.getEnd());
        }
        showFindMatch(index);
    }

    /** Previous: mirror of Next, landing on the match before the selection or candidate. */
    private void findPrevious() {
        if (surface == null) {
            return;
        }
        refreshFindMatches();
        if (findMatches.isEmpty() || findCandidateIndex < 0) {
            return;
        }
        FindReplaceEngine.Match active = findMatches.get(findCandidateIndex);
        int index;
        if (surface.getSelectionStart() == active.getStart()
                && surface.getSelectionEnd() == active.getEnd()) {
            index = FindReplaceEngine.previousIndex(findMatches, active.getStart());
        } else {
            index = FindReplaceEngine.previousIndex(
                    findMatches, surface.getSelectionStart());
        }
        showFindMatch(index);
    }

    private void showFindMatch(int index) {
        if (surface == null || index < 0 || index >= findMatches.size()) {
            return;
        }
        findCandidateIndex = index;
        FindReplaceEngine.Match match = findMatches.get(index);
        surface.selectRange(match.getStart(), match.getEnd());
        surface.setFindMatches(findMatches, index);
        renderFindState(textOf(findQuery), findMatches);
    }

    /**
     * Replaces the selected match (or the highlighted candidate) with the replacement
     * text. A single Editable.replace keeps the buffer, spans and dirty tracking on the
     * normal path; the caret lands after the inserted text and find refreshes from there.
     */
    private void replaceCurrent() {
        if (surface == null || findQuery == null) {
            return;
        }
        String query = textOf(findQuery);
        if (query.isEmpty()) {
            return;
        }
        String replacement = textOf(replaceQuery);
        List<FindReplaceEngine.Match> matches = FindReplaceEngine.findAll(
                surface.getContent(), query, isCaseSensitiveFind());
        int index = FindReplaceEngine.candidateIndex(
                matches, surface.getSelectionStart(), surface.getSelectionEnd());
        if (index < 0) {
            refreshFindMatches();
            return;
        }
        FindReplaceEngine.Match match = matches.get(index);
        String before = surface.getContent();
        breakHistoryGroup();
        applyingFindEdit = true;
        try {
            surface.replaceRange(match.getStart(), match.getEnd(), replacement);
        } finally {
            applyingFindEdit = false;
        }
        surface.setCaret(match.getStart() + replacement.length());
        if (!before.equals(surface.getContent())) {
            noteHistoryAfterSelection();
        }
        breakHistoryGroup();
        refreshFindMatches();
    }

    /**
     * Replaces every match in one edit, so the change is a single undo step and the tab
     * is marked dirty once. The caret is mapped through the length changes; the edit is
     * skipped when the replacement leaves the text identical (no phantom undo entry).
     */
    private void replaceAllMatches() {
        if (surface == null || findQuery == null) {
            return;
        }
        String query = textOf(findQuery);
        if (query.isEmpty()) {
            return;
        }
        String replacement = textOf(replaceQuery);
        String before = surface.getContent();
        FindReplaceEngine.ReplaceAllResult result = FindReplaceEngine.replaceAll(
                before, query, replacement, isCaseSensitiveFind());
        if (result.getCount() == 0) {
            refreshFindMatches();
            return;
        }
        String after = result.getText();
        breakHistoryGroup();
        if (!after.equals(before)) {
            int caret = FindReplaceEngine.mapOffset(
                    Math.max(0, surface.getSelectionEnd()),
                    result.getMatches(), replacement.length());
            applyingFindEdit = true;
            try {
                surface.replaceRange(0, before.length(), after);
            } finally {
                applyingFindEdit = false;
            }
            surface.setCaret(caret);
            noteHistoryAfterSelection();
            breakHistoryGroup();
        }
        refreshFindMatches();
        Toast.makeText(requireContext(),
                getString(R.string.editor_replace_all_done, result.getCount()),
                Toast.LENGTH_SHORT).show();
    }

    private void showKeyboard(@NonNull EditText field) {
        field.requestFocus();
        field.post(() -> {
            if (!isAdded() || findQuery != field || !isFindBarVisible()) {
                return;
            }
            InputMethodManager imm = (InputMethodManager)
                    requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    private void hideKeyboard(@NonNull View view) {
        Context context = getContext();
        if (context == null) {
            return;
        }
        InputMethodManager imm = (InputMethodManager)
                context.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
    }

    // -------------------------------------------------------------- undo / redo

    /**
     * Tracks real tab switches. A switch ends the incoming tab's typing run, so returning
     * to a tab inside the coalescing window cannot extend text typed before leaving; an
     * untitled tab materialising its first document keeps the same id and its run.
     */
    private void onSelectedTabChanged(@Nullable String tabId) {
        boolean tabChanged = boundTabId == null ? tabId != null : !boundTabId.equals(tabId);
        if (tabChanged && tabsViewModel != null && tabId != null) {
            EditHistory history = tabsViewModel.getEditHistory(tabId);
            if (history != null) {
                history.breakGroup();
            }
        }
        boundTabId = tabId;
        refreshHistoryButtons();
    }

    private void wireHistoryControls(@NonNull View view) {
        undoButton = view.findViewById(R.id.editor_undo);
        redoButton = view.findViewById(R.id.editor_redo);
        undoButton.setOnClickListener(v -> applyHistoryStep(true));
        redoButton.setOnClickListener(v -> applyHistoryStep(false));
        refreshHistoryButtons();
    }

    /**
     * Applies the selected tab's next undo or redo step through the surface, then restores
     * the selection the edit started from (undo) or left behind (redo). The write goes
     * through {@code replaceRange}, so syntax highlighting and dirty tracking run exactly
     * as they do for typing; {@link #applyingHistoryEdit} only keeps the step itself out of
     * the history. A tab with no steps leaves the buffer untouched.
     */
    private void applyHistoryStep(boolean undo) {
        if (surface == null || tabsViewModel == null) {
            return;
        }
        String id = tabsViewModel.getSelectedTabId().getValue();
        EditHistory history = id == null ? null : tabsViewModel.getEditHistory(id);
        if (history == null) {
            refreshHistoryButtons();
            return;
        }
        EditHistory.Entry entry = undo ? history.undo() : history.redo();
        if (entry == null) {
            refreshHistoryButtons();
            return;
        }
        applyingHistoryEdit = true;
        try {
            if (undo) {
                surface.replaceRange(entry.getStart(),
                        entry.getStart() + entry.getInserted().length(), entry.getRemoved());
                surface.selectRange(entry.getSelectionBeforeStart(),
                        entry.getSelectionBeforeEnd());
            } else {
                surface.replaceRange(entry.getStart(),
                        entry.getStart() + entry.getRemoved().length(), entry.getInserted());
                surface.selectRange(entry.getSelectionAfterStart(),
                        entry.getSelectionAfterEnd());
            }
        } finally {
            applyingHistoryEdit = false;
            resetPendingHistoryEdit();
        }
        if (isFindBarVisible()) {
            // Undo can bring matches back or remove them; rebuild against the new text.
            refreshFindMatches();
        }
        // Applying history ends any typing run, so the next keystroke starts a new step
        // instead of merging into the step a redo just restored.
        history.breakGroup();
        refreshHistoryButtons();
    }

    /** Enables Undo/Redo only when the selected tab has a step in that direction. */
    private void refreshHistoryButtons() {
        if (undoButton == null || redoButton == null) {
            return;
        }
        EditHistory history = null;
        if (tabsViewModel != null) {
            String id = tabsViewModel.getSelectedTabId().getValue();
            if (id != null) {
                history = tabsViewModel.getEditHistory(id);
            }
        }
        undoButton.setEnabled(history != null && history.canUndo());
        redoButton.setEnabled(history != null && history.canRedo());
    }

    /** Records the edit captured by the watcher under the selected tab's own history. */
    private void recordHistoryEdit(@NonNull String tabId) {
        if (surface == null || pendingRemovedText == null || pendingInsertedText == null) {
            return;
        }
        EditHistory history = tabsViewModel.getEditHistory(tabId);
        if (history == null) {
            return;
        }
        int afterStart = surface.getSelectionStart();
        int afterEnd = surface.getSelectionEnd();
        if (caretFollowsEdit()) {
            // Redo should land after the inserted text, not on the partial selection
            // Editable.replace can leave inside the replaced range.
            int caret = pendingEditStart + pendingInsertedText.length();
            afterStart = caret;
            afterEnd = caret;
        }
        history.record(pendingEditStart, pendingRemovedText, pendingInsertedText,
                pendingSelectionBeforeStart, pendingSelectionBeforeEnd,
                afterStart, afterEnd, System.currentTimeMillis());
    }

    /**
     * True when the edit started from a caret at the edit offset or from a selection that
     * exactly covered the replaced range — the two cases where a text editor leaves the
     * caret after the inserted text.
     */
    private boolean caretFollowsEdit() {
        if (pendingRemovedText == null || pendingInsertedText == null
                || pendingSelectionBeforeStart < 0 || pendingSelectionBeforeEnd < 0) {
            return false;
        }
        return pendingSelectionBeforeStart == pendingEditStart
                && (pendingSelectionBeforeEnd == pendingSelectionBeforeStart
                || pendingSelectionBeforeEnd
                == pendingEditStart + pendingRemovedText.length());
    }

    private void resetPendingHistoryEdit() {
        pendingRemovedText = null;
        pendingInsertedText = null;
        pendingEditStart = 0;
        pendingSelectionBeforeStart = -1;
        pendingSelectionBeforeEnd = -1;
    }

    /**
     * Ends the selected tab's current typing run so a Find &amp; Replace edit can never
     * extend text typed immediately before or after it.
     */
    private void breakHistoryGroup() {
        if (tabsViewModel == null) {
            return;
        }
        String id = tabsViewModel.getSelectedTabId().getValue();
        EditHistory history = id == null ? null : tabsViewModel.getEditHistory(id);
        if (history != null) {
            history.breakGroup();
        }
    }

    /**
     * Stores the caret a Find &amp; Replace edit moved to after the watcher already recorded
     * the step, so Redo restores the real post-edit caret instead of the pre-move one.
     */
    private void noteHistoryAfterSelection() {
        if (surface == null || tabsViewModel == null) {
            return;
        }
        String id = tabsViewModel.getSelectedTabId().getValue();
        EditHistory history = id == null ? null : tabsViewModel.getEditHistory(id);
        if (history != null) {
            history.updateLastAfterSelection(surface.getSelectionStart(),
                    surface.getSelectionEnd());
        }
    }

    /** Feeds surface edits back into the VM so the dirty flag tracks real typing. */
    private void attachSurfaceWatcher() {
        if (surface == null) {
            return;
        }
        surface.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                resetPendingHistoryEdit();
                if (surface == null || updatingSurface || applyingHistoryEdit
                        || tabsViewModel == null) {
                    return;
                }
                String id = tabsViewModel.getSelectedTabId().getValue();
                if (id == null) {
                    return;
                }
                pendingEditStart = start;
                pendingRemovedText = count == 0
                        ? "" : s.subSequence(start, start + count).toString();
                pendingSelectionBeforeStart = surface.getSelectionStart();
                pendingSelectionBeforeEnd = surface.getSelectionEnd();
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (updatingSurface || applyingHistoryEdit || pendingRemovedText == null) {
                    return;
                }
                pendingEditStart = start;
                pendingInsertedText = count == 0
                        ? "" : s.subSequence(start, start + count).toString();
            }

            @Override
            public void afterTextChanged(Editable editable) {
                if (updatingSurface) {
                    return;
                }
                String id = tabsViewModel.getSelectedTabId().getValue();
                if (id == null) {
                    resetPendingHistoryEdit();
                    return;
                }
                if (!applyingHistoryEdit) {
                    // Record before the dirty update: publishing content can synchronously
                    // bind an untitled tab's first document, and that rebind clears the
                    // capture fields this record needs.
                    recordHistoryEdit(id);
                }
                tabsViewModel.updateContent(id, editable.toString());
                if (!applyingHistoryEdit) {
                    refreshHistoryButtons();
                }
                if (!applyingFindEdit && !applyingHistoryEdit && isFindBarVisible()) {
                    // The buffer moved under the highlights: recompute them, but never
                    // for the find bar's own replacements (their caller repaints).
                    refreshFindMatches();
                }
                resetPendingHistoryEdit();
            }
        });
    }

    /** Pushes a newly selected document into the surface and the status bar. */
    private void bindDocument(@Nullable EditorDocument document) {
        if (surface == null || getView() == null) {
            return;
        }
        updatingSurface = true;
        try {
            if (document == null) {
                surface.setContent("");
                surface.setLanguage(null);
            } else {
                surface.setContent(document.getContent());
                surface.setLanguage(EditorLanguage.fromFileName(document.getFileName()));
                applyRestoredSelection();
            }
        } finally {
            updatingSurface = false;
        }
        boundDocument = document;
        hasBoundDocument = true;
        // A rebind still drops any half-captured edit; the tab boundary itself is handled
        // by onSelectedTabChanged, which also sees switches between empty tabs.
        resetPendingHistoryEdit();
        refreshHistoryButtons();

        TextView statusFile = getView().findViewById(R.id.editor_active_file);
        TextView statusLanguage = getView().findViewById(R.id.editor_language);
        String name = document == null ? "" : document.getFileName();
        statusFile.setText(name);
        EditorLanguage language = document == null
                ? null : EditorLanguage.fromFileName(document.getFileName());
        statusLanguage.setText(language == null ? "" : language.getDisplayName());

        if (isFindBarVisible()) {
            // A tab switch changes the searched document; keep the query and highlight
            // its matches in the new text instead of leaving stale ranges behind.
            refreshFindMatches();
        }
    }

    /** Keeps the ViewModel's per-tab caret/selection in step with the surface. */
    private void attachSelectionWatcher() {
        if (surface == null) {
            return;
        }
        surface.setOnSelectionChangedListener((start, end) -> {
            if (updatingSurface || tabsViewModel == null) {
                // Programmatic rebinds restore a saved position; it is already known.
                return;
            }
            String id = tabsViewModel.getSelectedTabId().getValue();
            if (id != null) {
                tabsViewModel.updateSelection(id, start, end);
            }
        });
    }

    /**
     * Applies a one-shot selection captured by draft recovery. Runs while the surface is
     * being rebound, so the selection watcher does not echo it back to the ViewModel.
     */
    private void applyRestoredSelection() {
        if (surface == null || tabsViewModel == null) {
            return;
        }
        String tabId = tabsViewModel.getSelectedTabId().getValue();
        int[] restored = tabId == null ? null : tabsViewModel.takeRestoredSelection(tabId);
        if (restored == null) {
            return;
        }
        if (restored[0] > 0 || restored[1] > 0) {
            surface.selectRange(restored[0], restored[1]);
        }
    }

    /**
     * Run: gate on the saved version of the active file, then resolve the target.
     * Saving dirty content happens first; a failed save aborts the run so stale content
     * is never executed or previewed. {@link #launching} makes repeat taps no-ops while
     * a launch is in flight.
     */
    private void requestRun() {
        if (launching) {
            return;
        }
        String tabId = tabsViewModel.getSelectedTabId().getValue();
        EditorDocument document = tabsViewModel.getSelectedDocument().getValue();
        RunTarget target = runTarget;
        if (tabId == null || document == null || target == null || !target.isRunnable()) {
            // Defensive only: the button is disabled in this state.
            return;
        }
        launching = true;
        refreshRunState();

        Runnable afterSave = () -> {
            if (target.getKind() == RunTarget.Kind.HTML_FILE) {
                openPreview(document.getParentTreeUri(), document.getFileName());
            } else {
                // Entry discovery runs after the confirmed save; serving later reads
                // fresh bytes from storage per request.
                runViewModel.discoverEntry(document.getWorkspaceId());
            }
        };
        if (tabsViewModel.hasUnsavedChanges(tabId)) {
            tabsViewModel.saveTabWithOutcome(tabId, new EditorTabsViewModel.SaveCallback() {
                @Override
                public void onSaved() {
                    afterSave.run();
                }

                @Override
                public void onSaveFailed() {
                    // The save-failed toast is already on its way; never run stale content.
                    finishLaunch();
                }
            });
        } else {
            afterSave.run();
        }
    }

    /** Recomputes Run enablement and explains an unavailable context once per change. */
    private void refreshRunState() {
        if (runButton == null || runViewModel == null || getView() == null) {
            return;
        }
        EditorDocument document = tabsViewModel.getSelectedDocument().getValue();
        WorkspaceRecord record = runViewModel.getRecord().getValue();
        runTarget = document == null
                ? null
                : RunTargetResolver.resolve(
                        record == null ? null : record.getType(),
                        record == null ? null : record.getConfiguration(),
                        document.getFileName());

        if (runTarget == null || runTarget.isRunnable()) {
            runButton.setContentDescription(getString(R.string.cd_editor_run));
            disabledMessageKey = null;
        } else {
            // Not runnable: expose the reason to accessibility and surface it once per
            // selection or record arrival, so the disabled state is never a mystery.
            String reason = getString(runTarget.getMessageRes());
            runButton.setContentDescription(
                    getString(R.string.cd_editor_run_unavailable, reason));
            String key = tabsViewModel.getSelectedTabId().getValue()
                    + "|" + runTarget.getMessageRes();
            if (document != null && record != null && !key.equals(disabledMessageKey)) {
                disabledMessageKey = key;
                Toast.makeText(requireContext(), reason, Toast.LENGTH_SHORT).show();
            }
        }
        runButton.setEnabled(runTarget != null && runTarget.isRunnable() && !launching);
    }

    /** Hands the preview off to the IDE shell, which owns panel switching. */
    private void openPreview(@Nullable String baseTreeUri, @Nullable String entryPath) {
        Fragment parent = getParentFragment();
        if (baseTreeUri == null || entryPath == null
                || !(parent instanceof IdeWorkspaceFragment)) {
            finishLaunch();
            return;
        }
        finishLaunch();
        ((IdeWorkspaceFragment) parent).openPreview(baseTreeUri, entryPath);
    }

    private void finishLaunch() {
        launching = false;
        refreshRunState();
    }

    private void render(@NonNull View view) {
        // Undo/Redo follow the selected tab, so refresh even when the strip itself is
        // unchanged (a tab switch does not alter the tab list).
        refreshHistoryButtons();
        List<EditorTab> tabs = tabsViewModel.getTabs().getValue();
        String selectedId = tabsViewModel.getSelectedTabId().getValue();
        if (tabs == null) {
            tabs = java.util.Collections.emptyList();
        }

        // Everything this method draws derives from the tab list and the selection.
        // Rebuild only when one of them visibly changed, so the dirty marker that
        // appears on the first keystroke doesn't re-inflate the strip on every key
        // after it.
        StringBuilder key = new StringBuilder(selectedId == null ? "" : selectedId);
        for (EditorTab tab : tabs) {
            key.append('\n').append(tab.getId()).append('=').append(tab.getDisplayName());
        }
        String nextKey = key.toString();
        if (nextKey.equals(renderKey)) {
            return;
        }
        renderKey = nextKey;

        LinearLayout container = view.findViewById(R.id.editor_tab_container);
        container.removeAllViews();

        LayoutInflater inflater = LayoutInflater.from(container.getContext());
        View selectedView = null;
        for (EditorTab tab : tabs) {
            boolean active = tab.getId().equals(selectedId);
            View item = inflater.inflate(R.layout.view_editor_tab, container, false);
            item.setBackgroundResource(active
                    ? R.drawable.bg_editor_tab_active
                    : R.drawable.bg_editor_tab_inactive);
            setSelectedRecursive(item, active);

            TextView name = item.findViewById(R.id.tab_name);
            name.setText(tab.getDisplayName());

            item.setOnClickListener(v -> tabsViewModel.selectTab(tab.getId()));
            item.findViewById(R.id.tab_close).setOnClickListener(v ->
                    requestClose(tab.getId()));

            container.addView(item);
            if (active) {
                selectedView = item;
            }
        }

        boolean empty = tabs.isEmpty();
        if (empty && isFindBarVisible()) {
            // No buffer left to search: close the bar without stealing focus to a
            // surface that is about to be hidden.
            dismissFindBar(false);
        }
        view.findViewById(R.id.editor_empty_state)
                .setVisibility(empty ? View.VISIBLE : View.GONE);
        view.findViewById(R.id.editor_placeholder)
                .setVisibility(empty ? View.GONE : View.VISIBLE);
        if (!empty) {
            TextView activeFile = view.findViewById(R.id.editor_active_file);
            String displayName = tabsViewModel.findSelectedDisplayName();
            activeFile.setText(displayName == null ? "" : displayName);
        }

        if (selectedView != null) {
            View scroll = selectedView;
            HorizontalScrollView strip = view.findViewById(R.id.editor_tab_strip);
            int offset = getResources().getDimensionPixelSize(R.dimen.nx_spacing_xs);
            strip.post(() -> strip.scrollTo(Math.max(0, scroll.getLeft() - offset), 0));
        }
    }

    /**
     * Closing a tab with unsaved edits asks first; the other tabs and the selected tab are
     * left untouched until the user decides.
     */
    private void requestClose(@NonNull String tabId) {
        if (!tabsViewModel.hasUnsavedChanges(tabId)) {
            tabsViewModel.closeTab(tabId);
            return;
        }
        String name = tabsViewModel.findSelectedDisplayNameFor(tabId);
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.editor_unsaved_title)
                .setMessage(getString(R.string.editor_unsaved_message,
                        name == null ? "" : name))
                .setPositiveButton(R.string.editor_unsaved_save, (d, w) -> {
                    tabsViewModel.saveTab(tabId, () -> tabsViewModel.closeTab(tabId));
                })
                .setNegativeButton(R.string.editor_unsaved_discard, (d, w) ->
                        tabsViewModel.closeTab(tabId))
                .setNeutralButton(R.string.editor_unsaved_keep_open, null)
                .show();
    }

    /**
     * Confirms a completed save exactly once. Both explicit Save and Save As call this
     * from their single success callback, after the write or file creation is confirmed.
     */
    private void showSavedToast() {
        if (!isAdded()) {
            return;
        }
        Toast.makeText(requireContext(), R.string.toast_file_saved, Toast.LENGTH_SHORT).show();
    }

    /**
     * Save As for a tab that has no file on storage yet (a "+" tab). The destination is
     * the folder currently selected in the explorer, including nested folders, so a new
     * editor file does not always land in the workspace root. The buffer stays in the
     * ViewModel the whole time: cancelling the dialog or a failed write loses nothing,
     * and a successful save rebinds the tab to the created document so later saves
     * update that same file. Invalid and duplicate names show an in-dialog error using
     * the explorer's validation rules.
     */
    private void showSaveAsDialog(@NonNull String tabId) {
        WorkspaceRecord record = runViewModel == null ? null : runViewModel.getRecord().getValue();
        String rootUri = record == null ? null : record.getRootUri();
        String shellWorkspaceId = workspaceId == null ? "" : workspaceId;
        Fragment parent = getParentFragment();
        IdeSessionViewModel session = parent == null
                ? null : new ViewModelProvider(parent).get(IdeSessionViewModel.class);
        SaveAsDestination destination = SaveAsDestination.resolve(
                session == null ? null : session.getFolderContext().getValue(),
                shellWorkspaceId,
                rootUri);
        if (!destination.isAvailable() || destination.getParentTreeUri() == null) {
            // No usable folder: either the shell has no storage root yet, or the folder
            // the user selected is gone. Never fall back to a different folder silently.
            Toast.makeText(requireContext(), destination.getErrorRes(), Toast.LENGTH_SHORT)
                    .show();
            return;
        }
        String destinationUri = destination.getParentTreeUri();
        View content = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_explorer_create, null);
        TextInputLayout field = content.findViewById(R.id.create_item_field);
        TextInputEditText input = content.findViewById(R.id.create_item_input);
        TextView destinationLabel = content.findViewById(R.id.create_item_destination);
        field.setHint(getString(R.string.explorer_new_file_hint));
        if (destination.getPath().isEmpty()) {
            destinationLabel.setText(R.string.editor_save_as_root);
        } else {
            destinationLabel.setText(
                    getString(R.string.editor_save_as_destination, destination.getPath()));
        }
        destinationLabel.setVisibility(View.VISIBLE);
        String suggested = tabsViewModel.findTabNameFor(tabId);
        if (suggested != null) {
            input.setText(suggested);
        }

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.editor_save_as_title)
                .setView(content)
                .setPositiveButton(R.string.editor_save_as_action, null)
                .setNegativeButton(R.string.confirm_cancel, null)
                .create();
        dialog.setOnShowListener(d -> dialog
                .getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String name = textOf(input).trim();
                    tabsViewModel.saveDocumentAs(
                            tabId,
                            shellWorkspaceId,
                            destinationUri,
                            name,
                            new EditorTabsViewModel.SaveAsCallback() {
                                @Override
                                public void onSaved() {
                                    if (isAdded()) {
                                        dialog.dismiss();
                                        showSavedToast();
                                    }
                                }

                                @Override
                                public void onNameError(int messageRes) {
                                    if (isAdded()) {
                                        field.setError(getString(messageRes));
                                    }
                                }

                                @Override
                                public void onFailed() {
                                    if (isAdded()) {
                                        field.setError(getString(R.string.toast_save_failed));
                                    }
                                }
                            });
                }));
        dialog.show();
    }

    @NonNull
    private static String textOf(@NonNull EditText input) {
        return input.getText() == null ? "" : input.getText().toString();
    }

    private static void setSelectedRecursive(@Nullable View view, boolean selected) {
        if (view == null) {
            return;
        }
        view.setSelected(selected);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                setSelectedRecursive(group.getChildAt(i), selected);
            }
        }
    }

    @Override
    public void onDestroyView() {
        // A fresh view starts with an empty strip; forget the last rendered state so
        // the next render() rebuilds it. The next surface must also rebind the selected
        // document because it starts empty.
        renderKey = null;
        boundDocument = null;
        hasBoundDocument = false;
        boundTabId = null;
        zoomButton = null;
        findBar = null;
        findQuery = null;
        replaceQuery = null;
        findCount = null;
        findCase = null;
        findPrev = null;
        findNext = null;
        replaceButton = null;
        replaceAllButton = null;
        findMatches = Collections.emptyList();
        findCandidateIndex = -1;
        applyingFindEdit = false;
        undoButton = null;
        redoButton = null;
        applyingHistoryEdit = false;
        resetPendingHistoryEdit();
        if (surface != null) {
            surface.setOnZoomFinishedListener(null);
            surface.setOnSelectionChangedListener(null);
            surface.dispose();
            surface = null;
        }
        super.onDestroyView();
    }
}
