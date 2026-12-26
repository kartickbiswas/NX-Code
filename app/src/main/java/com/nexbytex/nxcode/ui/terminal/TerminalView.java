package com.nexbytex.nxcode.ui.terminal;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.ActionMode;
import android.view.GestureDetector;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.terminal.KeySequences;
import com.nexbytex.nxcode.terminal.PtySession;
import com.termux.terminal.KeyHandler;
import com.termux.terminal.TerminalBuffer;
import com.termux.terminal.TerminalColors;
import com.termux.terminal.TerminalEmulator;
import com.termux.view.TerminalRenderer;
import com.termux.terminal.TerminalRow;
import com.termux.terminal.TextStyle;

/**
 * Renders one {@link PtySession} as a full terminal screen on a Canvas and
 * forwards keyboard/IME input to the PTY. No list, no TextView per line - the
 * grid is drawn by the vendored Termux {@link TerminalRenderer}.
 *
 * <p>Input path: IME commitText / key events -> key sequences -> session stdin.
 * The view never owns the process; it only writes bytes.</p>
 */
public final class TerminalView extends View {

    /** UI callbacks the fragment wires to the view model / toolbar. */
    public interface Callback {
        /** Grid size changed (new columns/rows after layout or keyboard). */
        void onGridSizeChanged(int columns, int rows);

        /** Ctrl/ALT latch state changed - sync the extra-key bar buttons. */
        void onModifiersChanged(boolean ctrl, boolean alt);
    }

    private static final int HANDLE_HIT_SLOP_DP = 24;
    private static final long LONG_PRESS_MS = 500;
    private static final long CURSOR_BLINK_INTERVAL_MS = 530L;

    private final GestureDetector gestures;
    private final float handleRadiusPx;
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] scrollRemainder = new float[1];

    /** Recreated when the persisted font size changes; metrics follow the renderer. */
    private TerminalRenderer renderer;
    private float fontWidth;
    private float lineHeight;

    @Nullable
    private PtySession session;
    @Nullable
    private Callback callback;

    private int topRow;
    private boolean followOutput = true;

    private boolean hasSelection;
    private boolean selectionAnchorFirst;
    private int selAnchorX;
    private int selAnchorY;
    private int selFocusX;
    private int selFocusY;
    private int draggedHandle;
    private ActionMode selectionActionMode;

    private boolean ctrlLatch;
    private boolean altLatch;

    private int columns;
    private int rows;
    private long downTime;
    private boolean scrolledSinceDown;
    private boolean longPressedSinceDown;

    private boolean lightPaletteResolved;
    private int lightPaletteFg;
    private int lightPaletteBg;
    private int lightPaletteCursor;

    /** Current renderer text size, in px and in the persisted sp unit. */
    private int textSizePx;
    private int textSizeSp;

    private boolean cursorBlinkEnabled;
    private boolean cursorBlinkVisible = true;

    private final Runnable cursorBlinkTicker = new Runnable() {
        @Override
        public void run() {
            PtySession current = session;
            if (!cursorBlinkEnabled || current == null) {
                return;
            }
            cursorBlinkVisible = !cursorBlinkVisible;
            current.setCursorBlinkState(cursorBlinkVisible);
            invalidate();
            postDelayed(this, CURSOR_BLINK_INTERVAL_MS);
        }
    };

    public TerminalView(@NonNull Context context, @Nullable android.util.AttributeSet attrs) {
        super(context, attrs);
        textSizePx = (int) context.getResources()
                .getDimension(R.dimen.nx_terminal_text_size);
        textSizeSp = Math.max(1, Math.round(textSizePx
                / context.getResources().getDisplayMetrics().scaledDensity));
        renderer = new TerminalRenderer(textSizePx, Typeface.MONOSPACE);
        fontWidth = renderer.getFontWidth();
        lineHeight = renderer.getFontLineSpacing();
        handleRadiusPx = dp(10);
        handlePaint.setStyle(Paint.Style.FILL);
        handlePaint.setColor(0xFF4DA1FF);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setClickable(true);
        gestures = new GestureDetector(context, new GestureListener());
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription(context.getString(R.string.cd_terminal_screen));
    }

    private float dp(float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics());
    }

    // ------------------------------------------------------------------ binding

    public void setCallback(@Nullable Callback callback) {
        this.callback = callback;
    }

    /** Binds the renderer to a session (new/switched/restored). */
    public void bind(@Nullable PtySession newSession) {
        if (session == newSession) {
            return;
        }
        session = newSession;
        topRow = 0;
        followOutput = true;
        clearSelectionInternal();
        cursorBlinkVisible = true;
        removeCallbacks(cursorBlinkTicker);
        if (newSession != null) {
            if (columns > 0 && rows > 0) {
                newSession.resize(columns, rows);
            }
            newSession.setCursorBlinkingEnabled(cursorBlinkEnabled);
            newSession.setCursorBlinkState(true);
            if (cursorBlinkEnabled) {
                postDelayed(cursorBlinkTicker, CURSOR_BLINK_INTERVAL_MS);
            }
        }
        invalidate();
    }

    @Nullable
    public PtySession getBoundSession() {
        return session;
    }

    // ---------------------------------------------------------------- display

    /**
     * Applies the persisted terminal font size. Recreating the renderer is required:
     * it caches font width/line spacing, and the grid must be recomputed from them.
     */
    public void setFontSizeSp(int sp) {
        if (sp <= 0) {
            return;
        }
        int px = Math.max(1, Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, sp, getResources().getDisplayMetrics())));
        if (px == textSizePx && sp == textSizeSp) {
            return;
        }
        textSizePx = px;
        textSizeSp = sp;
        renderer = new TerminalRenderer(px, Typeface.MONOSPACE);
        fontWidth = renderer.getFontWidth();
        lineHeight = renderer.getFontLineSpacing();
        updateGrid(getWidth(), getHeight());
        invalidate();
    }

    public int getFontSizeSp() {
        return textSizeSp;
    }

    /**
     * Enables/disables cursor animation. The emulator itself only knows whether the
     * cursor is currently visible; this view supplies the blink cadence.
     */
    public void setCursorBlinkEnabled(boolean enabled) {
        cursorBlinkEnabled = enabled;
        removeCallbacks(cursorBlinkTicker);
        cursorBlinkVisible = true;
        PtySession current = session;
        if (current != null) {
            current.setCursorBlinkingEnabled(enabled);
            current.setCursorBlinkState(true);
            if (enabled) {
                postDelayed(cursorBlinkTicker, CURSOR_BLINK_INTERVAL_MS);
            }
        }
        invalidate();
    }

    public boolean isCursorBlinkEnabled() {
        return cursorBlinkEnabled;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (cursorBlinkEnabled && session != null) {
            removeCallbacks(cursorBlinkTicker);
            postDelayed(cursorBlinkTicker, CURSOR_BLINK_INTERVAL_MS);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(cursorBlinkTicker);
        super.onDetachedFromWindow();
    }

    // ------------------------------------------------------------- grid sizing

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateGrid(w, h);
    }

    /** Recomputes the character grid from the current font metrics and view size. */
    private void updateGrid(int w, int h) {
        if (w <= 0 || h <= 0 || fontWidth <= 0 || lineHeight <= 0) {
            return;
        }
        int newColumns = Math.max(2, (int) (w / fontWidth));
        int newRows = Math.max(2, (int) (h / lineHeight));
        boolean changed = newColumns != columns || newRows != rows;
        columns = newColumns;
        rows = newRows;
        if (changed) {
            if (session != null) {
                session.resize(newColumns, newRows);
            }
            Callback cb = callback;
            if (cb != null) {
                cb.onGridSizeChanged(newColumns, newRows);
            }
        }
    }


    public int getColumns() {
        return columns;
    }

    public int getRows() {
        return rows;
    }

    // ------------------------------------------------------------------- draw

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        PtySession current = session;
        if (current == null || columns <= 0 || rows <= 0) {
            return;
        }
        TerminalEmulator emulator = current.getEmulator();
        applyScrollCounter(emulator);
        applyThemePalette(emulator);

        int[] palette = emulator.mColors.mCurrentColors;
        canvas.drawColor(palette[TextStyle.COLOR_INDEX_BACKGROUND]);

        int[] selection = normalizedSelection();
        renderer.render(emulator, canvas, topRow,
                selection[0], selection[1], selection[2], selection[3]);

        if (hasSelection) {
            drawHandle(canvas, selection[2], selection[0], true);
            drawHandle(canvas, selection[3], selection[1], false);
        }
    }

    private void applyScrollCounter(@NonNull TerminalEmulator emulator) {
        int shift = emulator.getScrollCounter();
        if (shift > 0) {
            if (followOutput) {
                topRow = 0;
            } else {
                topRow -= shift;
                clampTopRow(emulator);
            }
            emulator.clearScrollCounter();
        }
    }

    private void clampTopRow(@NonNull TerminalEmulator emulator) {
        int min = -emulator.getScreen().getActiveTranscriptRows();
        if (topRow < min) {
            topRow = min;
        }
        if (topRow > 0) {
            topRow = 0;
        }
    }

    /**
     * The vendored Termux scheme is dark; in light mode replace default
     * foreground/background/cursor colors with the light palette. Colors the
     * application changed itself (OSC) are left untouched; if the terminal is
     * reset back to the defaults the light palette is reapplied next frame.
     */
    private void applyThemePalette(@NonNull TerminalEmulator emulator) {
        int nightMask = getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        if (nightMask == Configuration.UI_MODE_NIGHT_YES) {
            return;
        }
        if (!lightPaletteResolved) {
            lightPaletteFg = getResources().getColor(R.color.terminal_palette_foreground);
            lightPaletteBg = getResources().getColor(R.color.terminal_palette_background);
            lightPaletteCursor = getResources().getColor(R.color.terminal_palette_cursor);
            lightPaletteResolved = true;
        }
        int[] palette = emulator.mColors.mCurrentColors;
        int[] defaults = TerminalColors.COLOR_SCHEME.mDefaultColors;
        if (palette[TextStyle.COLOR_INDEX_FOREGROUND] == defaults[TextStyle.COLOR_INDEX_FOREGROUND]) {
            palette[TextStyle.COLOR_INDEX_FOREGROUND] = lightPaletteFg;
        }
        if (palette[TextStyle.COLOR_INDEX_BACKGROUND] == defaults[TextStyle.COLOR_INDEX_BACKGROUND]) {
            palette[TextStyle.COLOR_INDEX_BACKGROUND] = lightPaletteBg;
        }
        if (palette[TextStyle.COLOR_INDEX_CURSOR] == defaults[TextStyle.COLOR_INDEX_CURSOR]) {
            palette[TextStyle.COLOR_INDEX_CURSOR] = lightPaletteCursor;
        }
    }

    /**
     * Normalized selection as {y1, y2, x1, x2} in external screen coordinates
     * (rows: -transcript..rows-1), matching the renderer's expectation.
     */
    private int[] normalizedSelection() {
        if (!hasSelection) {
            return new int[]{-1, -1, -1, -1};
        }
        int y1;
        int y2;
        int x1;
        int x2;
        boolean anchorFirst = selectionAnchorFirst;
        if (anchorFirst) {
            y1 = selAnchorY;
            x1 = selAnchorX;
            y2 = selFocusY;
            x2 = selFocusX;
        } else {
            y1 = selFocusY;
            x1 = selFocusX;
            y2 = selAnchorY;
            x2 = selAnchorX;
        }
        if (y1 > y2) {
            int swap = y1;
            y1 = y2;
            y2 = swap;
            swap = x1;
            x1 = x2;
            x2 = swap;
        }
        return new int[]{y1, y2, x1, x2};
    }

    private void drawHandle(@NonNull Canvas canvas, int column, int row, boolean start) {
        float x = start ? column * fontWidth : (column + 1) * fontWidth;
        float y = (row - topRow) * lineHeight;
        y = start ? y : y + lineHeight;
        canvas.drawCircle(x, y, handleRadiusPx, handlePaint);
    }

    // ------------------------------------------------------------------ touch

    @Override
    public boolean onTouchEvent(@NonNull MotionEvent event) {
        if (session == null) {
            return super.onTouchEvent(event);
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downTime = SystemClock.uptimeMillis();
                scrollRemainder[0] = 0;
                scrolledSinceDown = false;
                longPressedSinceDown = false;
                if (hasSelection) {
                    int handle = hitHandle(event.getX(), event.getY());
                    if (handle != 0) {
                        draggedHandle = handle;
                        return true;
                    }
                }
                requestFocus();
                return gestures.onTouchEvent(event);
            case MotionEvent.ACTION_MOVE:
                if (draggedHandle != 0) {
                    updateDraggedHandle(event.getX(), event.getY());
                    return true;
                }
                return gestures.onTouchEvent(event);
            case MotionEvent.ACTION_UP:
                if (draggedHandle != 0) {
                    draggedHandle = 0;
                    return true;
                }
                gestures.onTouchEvent(event);
                if (!scrolledSinceDown && !longPressedSinceDown) {
                    performClick();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                draggedHandle = 0;
                return gestures.onTouchEvent(event);
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        if (hasSelection) {
            clearSelection();
        }
        showIme();
        return super.performClick();
    }

    private void showIme() {
        InputMethodManager imm = (InputMethodManager)
                getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private int hitHandle(float x, float y) {
        float slop = dp(HANDLE_HIT_SLOP_DP);
        int[] sel = normalizedSelection();
        float startX = sel[2] * fontWidth;
        float startY = (sel[0] - topRow) * lineHeight;
        float endX = sel[3] * fontWidth;
        float endY = (sel[1] - topRow) * lineHeight + lineHeight;
        if (Math.abs(x - startX) <= slop && Math.abs(y - startY) <= slop) {
            return 1;
        }
        if (Math.abs(x - endX) <= slop && Math.abs(y - endY) <= slop) {
            return 2;
        }
        return 0;
    }

    private void updateDraggedHandle(float x, float y) {
        int column = clamp((int) Math.floor(x / fontWidth), 0, Math.max(0, columns - 1));
        int row = clamp((int) Math.floor(y / lineHeight) + topRow,
                minSelectionRow(), Math.max(0, rows - 1));
        if (draggedHandle == 1) {
            selAnchorX = column;
            selAnchorY = row;
        } else {
            selFocusX = column;
            selFocusY = row;
        }
        invalidate();
    }

    private int minSelectionRow() {
        if (session == null) {
            return 0;
        }
        return -session.getEmulator().getScreen().getActiveTranscriptRows();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private final class GestureListener extends GestureDetector.SimpleOnGestureListener {
        @Override
        public boolean onDown(@NonNull MotionEvent e) {
            return true;
        }

        @Override
        public boolean onScroll(@NonNull MotionEvent e1, @NonNull MotionEvent e2,
                                float distanceX, float distanceY) {
            scrolledSinceDown = true;
            if (hasSelection) {
                return false;
            }
            scrollRemainder[0] += distanceY;
            float rowsToScroll = scrollRemainder[0] / lineHeight;
            int whole = (int) rowsToScroll;
            if (whole != 0) {
                scrollRemainder[0] -= whole * lineHeight;
                topRow += whole;
                TerminalEmulator emulator = session == null ? null : session.getEmulator();
                if (emulator != null) {
                    clampTopRow(emulator);
                }
                followOutput = topRow == 0;
                invalidate();
            }
            return true;
        }

        @Override
        public void onLongPress(@NonNull MotionEvent e) {
            longPressedSinceDown = true;
            startSelectionAt(e.getX(), e.getY());
        }

        @Override
        public boolean onSingleTapUp(@NonNull MotionEvent e) {
            return true;
        }

        @Override
        public boolean onFling(@NonNull MotionEvent e1, @NonNull MotionEvent e2,
                               float velocityX, float velocityY) {
            // Scroll continues with drag only; fling is intentionally omitted.
            return false;
        }
    }

    // -------------------------------------------------------------- selection

    private void startSelectionAt(float x, float y) {
        if (session == null || columns <= 0) {
            return;
        }
        int column = clamp((int) Math.floor(x / fontWidth), 0, columns - 1);
        int row = clamp((int) Math.floor(y / lineHeight) + topRow, minSelectionRow(), rows - 1);
        int[] word = wordAt(row, column);
        // Start the mode first: finishing a previous mode runs
        // onDestroyActionMode synchronously, which clears selection state.
        startSelectionActionMode();
        hasSelection = true;
        selectionAnchorFirst = true;
        selAnchorX = word[0];
        selAnchorY = row;
        selFocusX = word[1];
        selFocusY = row;
        invalidate();
    }

    /** Word boundaries {x1, x2} on the given row for the char at column. */
    private int[] wordAt(int row, int column) {
        TerminalBuffer screen = session.getEmulator().getScreen();
        int internal = screen.externalToInternalRow(
                clamp(row, minSelectionRow(), screen.getActiveRows() - 1));
        TerminalRow rowObject = screen.allocateFullLineIfNecessary(internal);
        char[] text = rowObject.mText;
        int used = Math.min(rowObject.getSpaceUsed(), columns);
        int col = clamp(column, 0, Math.max(0, used - 1));
        if (used == 0) {
            return new int[]{0, 0};
        }
        if (col >= used) {
            col = used - 1;
        }
        if (!isWordChar(text[col])) {
            return new int[]{col, col};
        }
        int start = col;
        while (start > 0 && isWordChar(text[start - 1])) {
            start--;
        }
        int end = col;
        while (end < used - 1 && isWordChar(text[end + 1])) {
            end++;
        }
        return new int[]{start, end};
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c)
                || c == '_' || c == '-' || c == '.' || c == '/' || c == '~'
                || c == '@' || c == ':' || c == '+' || c == '%' || c > 127;
    }

    private void startSelectionActionMode() {
        if (selectionActionMode != null) {
            selectionActionMode.finish();
        }
        selectionActionMode = startActionMode(new SelectionCallback(),
                ActionMode.TYPE_FLOATING);
    }

    public void clearSelection() {
        if (!hasSelection) {
            return;
        }
        clearSelectionInternal();
        if (selectionActionMode != null) {
            selectionActionMode.finish();
            selectionActionMode = null;
        }
        invalidate();
    }

    private void clearSelectionInternal() {
        hasSelection = false;
        draggedHandle = 0;
    }

    private final class SelectionCallback implements ActionMode.Callback {
        @Override
        public boolean onCreateActionMode(@NonNull ActionMode mode, @NonNull Menu menu) {
            mode.setTitle(R.string.terminal_selection_title);
            menu.add(0, 1, 0, R.string.terminal_action_copy);
            menu.add(0, 2, 1, R.string.terminal_action_select_all);
            menu.add(0, 3, 2, R.string.terminal_action_paste);
            return true;
        }

        @Override
        public boolean onPrepareActionMode(@NonNull ActionMode mode, @NonNull Menu menu) {
            return false;
        }

        @Override
        public boolean onActionItemClicked(@NonNull ActionMode mode,
                                           @NonNull MenuItem item) {
            switch (item.getItemId()) {
                case 1:
                    copySelectionToClipboard();
                    mode.finish();
                    return true;
                case 2:
                    selectAll();
                    return true;
                case 3:
                    pasteFromClipboard();
                    mode.finish();
                    return true;
                default:
                    return false;
            }
        }

        @Override
        public void onDestroyActionMode(@NonNull ActionMode mode) {
            selectionActionMode = null;
            if (hasSelection) {
                clearSelectionInternal();
                invalidate();
            }
        }
    }

    private void copySelectionToClipboard() {
        if (session == null || !hasSelection) {
            return;
        }
        int[] sel = normalizedSelection();
        String text = session.getSelectedText(sel[2], sel[0], sel[3], sel[1]);
        ClipboardManager clipboard = clipboard();
        if (clipboard != null && text != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("terminal", text));
        }
    }

    private void selectAll() {
        if (session == null) {
            return;
        }
        hasSelection = true;
        selectionAnchorFirst = true;
        selAnchorX = 0;
        selAnchorY = minSelectionRow();
        selFocusX = Math.max(0, columns - 1);
        selFocusY = Math.max(0, rows - 1);
        invalidate();
    }

    private void pasteFromClipboard() {
        ClipboardManager clipboard = clipboard();
        if (clipboard == null || session == null || !clipboard.hasPrimaryClip()) {
            return;
        }
        ClipData clip = clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            return;
        }
        CharSequence text = clip.getItemAt(0).coerceToText(getContext());
        if (text != null && text.length() > 0) {
            session.paste(text.toString());
        }
    }

    @Nullable
    private ClipboardManager clipboard() {
        return (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
    }

    // ------------------------------------------------------------------- input

    @Override
    public boolean onKeyDown(int keyCode, @NonNull KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK || session == null) {
            // System back stays available for panel navigation; ESC is on the bar.
            return false;
        }
        int keyMode = 0;
        if (ctrlLatch || event.isCtrlPressed()) {
            keyMode |= KeyHandler.KEYMOD_CTRL;
        }
        if (altLatch || event.isAltPressed()) {
            keyMode |= KeyHandler.KEYMOD_ALT;
        }
        if (event.isShiftPressed()) {
            keyMode |= KeyHandler.KEYMOD_SHIFT;
        }
        TerminalEmulator emulator = session.getEmulator();
        String sequence = KeyHandler.getCode(keyCode, keyMode,
                emulator.isCursorKeysApplicationMode(), emulator.isKeypadApplicationMode());
        if (sequence != null) {
            writeBytes(sequence.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            consumeLatches();
            return true;
        }
        int unicode = event.getUnicodeChar(event.getMetaState());
        if (unicode != 0) {
            writeComposed((char) unicode);
            consumeLatches();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Nullable
    @Override
    public InputConnection onCreateInputConnection(@NonNull android.view.inputmethod.EditorInfo outAttrs) {
        // TYPE_NULL asks the IME to send each character immediately instead of
        // composing words with suggestions - a terminal must see keystrokes as
        // they happen. IMEs that compose anyway are handled below.
        outAttrs.inputType = InputType.TYPE_NULL;
        outAttrs.imeOptions = 0;
        // fullEditor=true disables BaseInputConnection's fallback mode, which would
        // re-dispatch buffered text as synthetic key events on top of our own send.
        return new BaseInputConnection(this, true) {
            @Override
            public boolean commitText(@NonNull CharSequence text, int newCursorPosition) {
                super.commitText(text, newCursorPosition);
                flushComposedText();
                return true;
            }

            @Override
            public boolean finishComposingText() {
                super.finishComposingText();
                flushComposedText();
                return true;
            }

            @Override
            public boolean deleteSurroundingText(int beforeLength, int afterLength) {
                if (session != null && beforeLength > 0) {
                    byte[] backspace = KeySequences.forKey(KeySequences.Key.BACKSPACE, false);
                    for (int i = 0; i < beforeLength; i++) {
                        writeBytes(backspace);
                    }
                    consumeLatches();
                }
                return super.deleteSurroundingText(beforeLength, afterLength);
            }

            @Override
            public boolean clearMetaKeyStates(int states) {
                return true;
            }

            /**
             * Sends buffered text to the shell exactly once. Intermediate composing
             * states stay in this connection's buffer (never in the shell), so a
             * composing/autocorrect IME can no longer duplicate input or leave
             * stray characters behind - previously every setComposingText update
             * was forwarded to the PTY verbatim.
             */
            private void flushComposedText() {
                Editable content = getEditable();
                if (content == null || content.length() == 0) {
                    return;
                }
                sendTextToSession(content.toString());
                content.clear();
            }
        };
    }

    private void sendTextToSession(@NonNull String text) {
        if (session == null || text.isEmpty()) {
            return;
        }
        if (text.length() == 1) {
            writeComposed(text.charAt(0));
            consumeLatches();
        } else {
            clearLatches();
            writeBytes(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private void writeComposed(char c) {
        writeBytes(KeySequences.composePrintable(c, ctrlLatch, altLatch));
    }

    private void writeBytes(@NonNull byte[] data) {
        PtySession current = session;
        if (current != null) {
            current.writeInput(data);
        }
    }

    // ----------------------------------------------------------- extra-key bar

    /** Sends a special key (ESC, TAB, arrows, ...) through the session. */
    public void sendKey(@NonNull KeySequences.Key key) {
        PtySession current = session;
        if (current == null) {
            return;
        }
        boolean appCursor = current.getEmulator().isCursorKeysApplicationMode();
        writeBytes(KeySequences.forKey(key, appCursor));
        consumeLatches();
    }

    /** Sends literal text (symbols row: / - _ | ~ ...). */
    public void sendLiteral(@NonNull String text) {
        PtySession current = session;
        if (current == null) {
            return;
        }
        if (text.length() == 1) {
            writeComposed(text.charAt(0));
        } else {
            writeBytes(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        consumeLatches();
    }

    public boolean isCtrlLatched() {
        return ctrlLatch;
    }

    public boolean isAltLatched() {
        return altLatch;
    }

    public void setCtrlLatched(boolean latched) {
        ctrlLatch = latched;
        notifyModifiers();
    }

    public void setAltLatched(boolean latched) {
        altLatch = latched;
        notifyModifiers();
    }

    private void consumeLatches() {
        if (ctrlLatch || altLatch) {
            ctrlLatch = false;
            altLatch = false;
            notifyModifiers();
        }
    }

    private void clearLatches() {
        consumeLatches();
    }

    private void notifyModifiers() {
        Callback cb = callback;
        if (cb != null) {
            cb.onModifiersChanged(ctrlLatch, altLatch);
        }
    }

    // ------------------------------------------------------------------ scroll

    /** Scrolls to the live edge (new output becomes visible). */
    public void scrollToBottom() {
        if (topRow != 0) {
            topRow = 0;
            followOutput = true;
            invalidate();
        }
    }

    public boolean isFollowingOutput() {
        return followOutput;
    }
}
