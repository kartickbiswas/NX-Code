package com.nexbytex.nxcode.ui.editor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.Layout;
import android.text.Selection;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.TabStopSpan;
import android.text.style.UpdateLayout;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.inputmethod.EditorInfo;
import android.widget.ScrollView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.widget.AppCompatEditText;
import androidx.core.content.ContextCompat;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.ai.context.EditorSelectionView;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.editor.EditorLanguage;
import com.nexbytex.nxcode.editor.SyntaxHighlighter;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The editable code surface: a line-number gutter beside a monospace text area, with
 * syntax colouring applied on a debounce.
 *
 * <p>The gutter and the text share one paint so their line boxes always align. Highlighting
 * runs off the UI thread on a short debounce and is applied only when the source text is
 * unchanged, so typing never waits on it and stale results are dropped.
 *
 * <p>The text area is an {@link AppCompatEditText}, so the soft keyboard, caret, selection
 * and clipboard behave like a native Android text field. Highlighting only ever mutates
 * spans — never the text itself — so IME composition and the cursor survive re-colouring.
 */
public class EditorSurfaceView extends ScrollView implements EditorSelectionView {

    private static final long HIGHLIGHT_DELAY_MS = 180L;

    private final AppCompatEditText body = new BodyEditText(getContext());
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService highlightExecutor = Executors.newSingleThreadExecutor();
    private final TextPaint gutterPaint;
    private final ScaleGestureDetector zoomDetector;

    private int textInset;
    private int gutterLeftInset;
    private int gutterMinWidth;
    private int gutterWidth;
    /**
     * Narrowest the text field may measure to, in px: the width of the visible line area. A
     * {@code WRAP_CONTENT} child inside a vertical {@link ScrollView} is measured AT_MOST the
     * viewport and only stretches as far as its longest line, so the empty columns to the right
     * of the code would belong to this view rather than the field — a tap there can neither
     * place a caret nor raise the keyboard. The floor only ever widens the field, never narrows
     * a field that a long line already made wider.
     */
    private int bodyMinWidth;
    /** True while a gesture that began in the gutter strip owns the whole stream. */
    private boolean gutterGesture;
    /** True once a gutter gesture has moved far enough to be a scroll rather than a tap. */
    private boolean gutterDragging;
    private float gutterDownY;
    private float gutterLastY;
    private int gutterTouchSlop;
    /** Current editor text size in sp; zoom and Settings both go through applyFontSize(). */
    private int fontSizeSp;
    /** Accumulated pinch scale since the gesture began, so tiny spans don't jitter size. */
    private float pinchScale = 1f;
    private int pinchStartSp;
    private boolean pinchChangedSize;
    /** True while a two-finger gesture is being consumed by the zoom detector. */
    private boolean pinchClaimed;
    @Nullable
    private OnZoomFinishedListener zoomFinishedListener;
    @Nullable
    private OnSelectionChangedListener selectionChangedListener;
    /** Live display preferences; defaults match the pre-preference behaviour. */
    private boolean lineNumbersVisible = true;
    private boolean wordWrapEnabled;
    private boolean syntaxHighlightEnabled = true;
    /** Behaviour preferences; defaults match the pre-preference behaviour. */
    private EditorBehaviorEngine.Config behaviorConfig = EditorBehaviorEngine.Config.none();
    private boolean currentLineHighlightEnabled;
    private boolean showWhitespaceEnabled;
    /** Indent width, also used to place the stops that give every '\t' its displayed width. */
    private int tabSize = EditorTabStops.DEFAULT_TAB_SIZE;
    /** Edit range captured in onTextChanged so a keystroke only touches the lines it changed. */
    private int pendingTabStart = -1;
    private int pendingTabEnd = -1;
    private boolean pendingTabRemoval;
    /** Set when pinch zoom changes the font size mid-gesture; stops are rebuilt on release. */
    private boolean tabStopsStaleDuringZoom;
    /** True while setContent() replaces the buffer; it rebuilds every stop once afterwards. */
    private boolean suppressTabRefresh;
    /**
     * Set by the behavior filter when it lengthened an insertion, and consumed by the
     * watcher below to pull the caret back inside the pair it just opened. The IME
     * positions the caret at the end of the <em>filtered</em> text, so without this the
     * caret would sit after the auto-inserted closer.
     */
    private int pendingCaretAdjust;
    /** True while a programmatic edit (load, undo/redo, Find &amp; Replace) mutates text. */
    private boolean suppressBehaviorFilter;
    @Nullable
    private SyntaxHighlighter highlighter;
    /** Bumped whenever new text or a new language arrives, to drop stale highlight work. */
    private int generation;

    /**
     * Reports the font size a pinch settled on. Zoom changes presentation only, so the
     * listener persists the choice; it is never asked to rewrite the buffer.
     */
    public interface OnZoomFinishedListener {
        void onZoomFinished(int fontSizeSp);
    }

    /** Reports caret and selection moves so draft recovery can reopen at the same spot. */
    public interface OnSelectionChangedListener {
        void onSelectionChanged(int start, int end);
    }

    public EditorSurfaceView(@NonNull Context context) {
        this(context, null);
    }

    public EditorSurfaceView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public EditorSurfaceView(@NonNull Context context, @Nullable AttributeSet attrs,
                             int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setFillViewport(true);
        setHorizontalScrollBarEnabled(true);
        setVerticalScrollBarEnabled(true);

        TextPaint paint = body.getPaint();
        paint.setAntiAlias(true);
        paint.setTypeface(android.graphics.Typeface.MONOSPACE);
        float textSizePx = getResources().getDimension(R.dimen.nx_editor_text_size);
        paint.setTextSize(textSizePx);
        fontSizeSp = Math.round(textSizePx / getResources().getDisplayMetrics().scaledDensity);

        // Separate paint for the gutter: same metrics so the two columns stay aligned.
        gutterPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        gutterPaint.setTypeface(android.graphics.Typeface.MONOSPACE);
        gutterPaint.setTextSize(textSizePx);
        gutterPaint.setTextAlign(Paint.Align.RIGHT);
        gutterPaint.setColor(ContextCompat.getColor(
                context, R.color.editor_palette_line_number));

        body.setTypeface(android.graphics.Typeface.MONOSPACE);
        // The dimension resolves to px already, so hand it over as px instead of the
        // deprecated scaledDensity round-trip back through sp.
        body.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, textSizePx);
        body.setTextColor(ContextCompat.getColor(
                context, R.color.editor_palette_foreground));
        // The framework default (0x99FFFFFF) is a white wash that disappears on
        // the light editor. Selection uses the palette's translucent accent blue
        // so the selected range stays visible in both themes.
        body.setHighlightColor(ContextCompat.getColor(
                context, R.color.editor_selection_highlight));
        body.setIncludeFontPadding(false);
        body.setGravity(Gravity.TOP | Gravity.START);
        // Real editing: an EditText brings the IME, caret, selection and clipboard.
        // The default EditText frame and its derived padding are dropped so the flat
        // editor design stays exactly as it was, and the keyboard types newlines
        // instead of firing an editor action. NO_SUGGESTIONS keeps autocorrect out
        // of source code.
        body.setBackground(null);
        body.setPadding(0, 0, 0, 0);
        body.setFocusable(true);
        body.setFocusableInTouchMode(true);
        body.setLongClickable(true);
        body.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        body.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        body.setHorizontallyScrolling(true);
        body.setVerticalScrollBarEnabled(false);
        // Optional editor behaviour (auto indent, auto close) runs as an InputFilter so it
        // happens inside the very same edit pass as the keystroke: one keystroke stays one
        // change, one history step, and one capture for the fragment's dirty tracking.
        // Installed last, after every other input configuration above.
        body.setFilters(new InputFilter[]{this::expandBehavior});

        addView(body, new LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));

        setBackgroundColor(ContextCompat.getColor(
                context, R.color.editor_palette_background));

        textInset = getResources().getDimensionPixelSize(R.dimen.nx_editor_gutter_padding);
        gutterLeftInset = getResources()
                .getDimensionPixelSize(R.dimen.nx_editor_gutter_left_padding);
        gutterMinWidth = getResources()
                .getDimensionPixelSize(R.dimen.nx_editor_gutter_min_width);
        gutterTouchSlop = android.view.ViewConfiguration.get(context).getScaledTouchSlop();
        updateGutterWidth();

        zoomDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScaleBegin(@NonNull ScaleGestureDetector detector) {
                        pinchStartSp = fontSizeSp;
                        pinchScale = 1f;
                        pinchChangedSize = false;
                        return true;
                    }

                    @Override
                    public boolean onScale(@NonNull ScaleGestureDetector detector) {
                        pinchScale *= detector.getScaleFactor();
                        int candidate = Math.round(pinchStartSp * pinchScale);
                        if (candidate != fontSizeSp) {
                            applyFontSize(candidate);
                            pinchChangedSize = true;
                        }
                        return true;
                    }

                    @Override
                    public void onScaleEnd(@NonNull ScaleGestureDetector detector) {
                        if (tabStopsStaleDuringZoom) {
                            tabStopsStaleDuringZoom = false;
                            rebuildTabStops();
                        }
                        if (pinchChangedSize && zoomFinishedListener != null) {
                            zoomFinishedListener.onZoomFinished(fontSizeSp);
                        }
                        pinchChangedSize = false;
                    }
                });

        body.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                // Remember the raw range of this change: tab stops depend on the columns
                // before each tab, so only the lines the edit touched need new stops.
                pendingTabStart = start;
                pendingTabEnd = start + Math.max(before, count);
                pendingTabRemoval = before > 0;
            }

            @Override
            public void afterTextChanged(Editable editable) {
                // This watcher is registered before the fragment's, so the caret fix for
                // an auto-inserted closer is in place before anything records the edit.
                applyPendingCaretAdjust();
                refreshTabStops(editable);
                // A new line can make the highest number wider; the call returns without
                // touching padding unless the width actually changed.
                updateGutterWidth();
                invalidate();
                scheduleHighlight(editable.toString());
            }
        });
    }

    /**
     * Registers a watcher for edits made in the surface. Used by the fragment to keep the
     * ViewModel's dirty state in sync with real typing.
     */
    public void addTextChangedListener(@NonNull TextWatcher watcher) {
        body.addTextChangedListener(watcher);
    }

    // --------------------------------------------------------------- pinch zoom

    /**
     * Pinch-to-zoom only claims gestures with two or more fingers. It is observed here,
     * above the child, because an EditText calls requestDisallowInterceptTouchEvent for
     * its own scrolling and would otherwise hide the second finger from the parent.
     * Single-finger taps, caret placement, selection, long-press and scrolling still go
     * straight to the EditText; the first two-finger event cancels that child gesture
     * cleanly so no half-finished selection survives the zoom. The accessible
     * Zoom In/Out/Reset controls are the primary path; pinch is an additive shortcut.
     *
     * <p>A gesture that starts inside the gutter strip is owned by the surface instead:
     * the whole visible gutter places the caret at the start of the line it numbers, and
     * dragging in it still scrolls the buffer. Text taps, selection drags, handles and
     * long-press are untouched because they never begin left of the divider.
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            pinchClaimed = false;
            gutterGesture = startsInGutter(event);
        }
        zoomDetector.onTouchEvent(event);

        if (pinchClaimed || event.getPointerCount() >= 2 || zoomDetector.isInProgress()) {
            if (gutterGesture) {
                // A second finger means zooming, not numbering: hand the stream over.
                gutterGesture = false;
            }
            if (!pinchClaimed) {
                pinchClaimed = true;
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                pinchClaimed = false;
            }
            return true;
        }
        if (gutterGesture) {
            return handleGutterTouchEvent(event);
        }
        return super.dispatchTouchEvent(event);
    }

    /** True when the touch began on the painted gutter, in the same coordinates it draws in. */
    private boolean startsInGutter(MotionEvent event) {
        if (!lineNumbersVisible || gutterWidth <= 0) {
            return false;
        }
        // The gutter is painted in content coordinates, so a horizontally scrolled buffer
        // shifts it left under the viewport edge and the strip the user sees moves with it.
        return getScrollX() + event.getX() < gutterWidth;
    }

    private boolean handleGutterTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                gutterDownY = event.getY();
                gutterLastY = event.getY();
                gutterDragging = false;
                placeCaretAtTouchedLine(event.getY());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!gutterDragging && Math.abs(event.getY() - gutterDownY) <= gutterTouchSlop) {
                    return true;
                }
                gutterDragging = true;
                scrollBy(0, (int) (gutterLastY - event.getY()));
                gutterLastY = event.getY();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
            default:
                gutterGesture = false;
                gutterDragging = false;
                return true;
        }
    }

    /**
     * Puts the caret at the start of the logical line under {@code viewY}. Rows come from
     * the text's own Layout, so wrapped lines, scrolled content and any font size map to the
     * same line the gutter is numbering at that moment.
     */
    private void placeCaretAtTouchedLine(float viewY) {
        Layout layout = body.getLayout();
        CharSequence text = body.getText();
        if (layout == null || text == null || layout.getLineCount() == 0) {
            return;
        }
        int contentTop = getPaddingTop() + body.getCompoundPaddingTop();
        int layoutY = Math.max(0, getScrollY() + (int) viewY - contentTop);
        int row = Math.min(layout.getLineForVertical(layoutY), layout.getLineCount() - 1);
        int offset = EditorGutter.lineStartAt(text, layout.getLineStart(row));
        body.requestFocus();
        body.setSelection(offset);
        // The band behind the current line belongs to this view, not to the text field.
        invalidate();
    }

    // ----------------------------------------------------------- preferences

    /**
     * Applies persisted display preferences. Only presentation changes here: the text
     * itself is never mutated, so buffers, selections and dirty state are untouched.
     */
    public void applyPreferences(int fontSizeSp, boolean showLineNumbers, boolean wordWrap,
                                 boolean syntaxHighlight) {
        applyFontSize(fontSizeSp);
        applyLineNumbers(showLineNumbers);
        applyWordWrap(wordWrap);
        applySyntaxHighlight(syntaxHighlight);
    }

    /**
     * Sets the editor text size in sp, clamped to the documented zoom bounds. This is a
     * presentation-only operation: the buffer, caret, selection and dirty state are not
     * touched, so a zoom can never alter what gets saved.
     */
    public void setFontSizeSp(int sp) {
        applyFontSize(sp);
    }

    /** Current editor text size in sp, after clamping. */
    public int getFontSizeSp() {
        return fontSizeSp;
    }

    /** Persists pinch-zoom choices; only completed gestures are reported. */
    public void setOnZoomFinishedListener(@Nullable OnZoomFinishedListener listener) {
        this.zoomFinishedListener = listener;
    }

    /** Observes caret/selection moves; the editor uses it to keep draft positions fresh. */
    public void setOnSelectionChangedListener(@Nullable OnSelectionChangedListener listener) {
        this.selectionChangedListener = listener;
    }

    private void applyFontSize(int sp) {
        int clamped = Math.max(AppSettings.EDITOR_FONT_SIZE_MIN,
                Math.min(AppSettings.EDITOR_FONT_SIZE_MAX, sp));
        float px = android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_SP, clamped,
                getResources().getDisplayMetrics());
        boolean changed = px != body.getTextSize();
        fontSizeSp = clamped;
        if (!changed) {
            return;
        }
        body.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px);
        gutterPaint.setTextSize(px);
        updateGutterWidth();
        // Tab stops are pixel offsets, so a new cell width invalidates all of them. Pinch
        // zoom fires this per scale step, so the rebuild waits for the gesture to end.
        if (zoomDetector != null && zoomDetector.isInProgress()) {
            tabStopsStaleDuringZoom = true;
        } else {
            rebuildTabStops();
        }
        invalidate();
    }

    private void applyLineNumbers(boolean showLineNumbers) {
        if (showLineNumbers == lineNumbersVisible) {
            return;
        }
        lineNumbersVisible = showLineNumbers;
        updateGutterWidth();
        invalidate();
    }

    private void applyWordWrap(boolean wordWrap) {
        if (wordWrap == wordWrapEnabled) {
            return;
        }
        wordWrapEnabled = wordWrap;
        body.setHorizontallyScrolling(!wordWrap);
        // Drop any horizontal offset left over from long unwrapped lines.
        scrollTo(0, getScrollY());
        requestLayout();
        invalidate();
    }

    private void applySyntaxHighlight(boolean enabled) {
        if (enabled == syntaxHighlightEnabled) {
            return;
        }
        syntaxHighlightEnabled = enabled;
        if (enabled) {
            applyHighlight(getContent());
            return;
        }
        CharSequence current = body.getText();
        if (current instanceof Editable) {
            clearHighlightSpans((Editable) current);
            invalidate();
        }
    }

    // -------------------------------------------------------- editor behaviour

    /**
     * Applies persisted behaviour preferences: what the editor inserts for the user and
     * what it paints around the text. Nothing here rewrites the buffer, so turning a
     * behaviour on or off never marks a file dirty.
     */
    public void applyBehaviorPreferences(@NonNull EditorBehaviorEngine.Config config,
                                         boolean highlightCurrentLine,
                                         boolean showWhitespace) {
        behaviorConfig = config;
        currentLineHighlightEnabled = highlightCurrentLine;
        showWhitespaceEnabled = showWhitespace;
        int requestedTabSize = EditorTabStops.sanitizedTabSize(config.tabSize);
        if (requestedTabSize != tabSize) {
            tabSize = requestedTabSize;
            rebuildTabStops();
        }
        invalidate();
    }

    /**
     * InputFilter hook for the optional behaviour rules. Returning the expanded text from
     * here keeps the whole keystroke — the typed characters plus anything the rules add —
     * as one change to the Editable, so undo, redo, the dirty flag and the fragment's
     * edit capture all treat it as a single step.
     */
    @Nullable
    private CharSequence expandBehavior(@NonNull CharSequence source, int start, int end,
                                        @NonNull Spanned dest, int dstart, int dend) {
        if (suppressBehaviorFilter) {
            return source;
        }
        pendingCaretAdjust = 0;
        if (!behaviorConfig.anyBehaviourEnabled()) {
            return source;
        }
        CharSequence typed = source.subSequence(start, end);
        String expanded = EditorBehaviorEngine.expandInsertion(
                dest, dstart, dend, typed, behaviorConfig);
        pendingCaretAdjust = typed.length() - expanded.length();
        return expanded;
    }

    /**
     * Pulls the caret back to the end of what the user actually typed when a behaviour
     * rule lengthened the insertion (auto close). The input connection places the caret
     * after the filtered text, which would leave it sitting beyond the auto-inserted
     * closer. Only a collapsed caret is moved; a selection is left alone.
     */
    private void applyPendingCaretAdjust() {
        int adjust = pendingCaretAdjust;
        pendingCaretAdjust = 0;
        if (adjust == 0) {
            return;
        }
        CharSequence text = body.getText();
        if (text == null) {
            return;
        }
        int start = Selection.getSelectionStart(text);
        int end = Selection.getSelectionEnd(text);
        if (start < 0 || end < 0 || start != end) {
            return;
        }
        int target = Math.max(0, Math.min(start + adjust, text.length()));
        body.setSelection(target);
    }

    // ---------------------------------------------------------------- tab width

    /**
     * Keeps the stops that give tab characters the configured width in step with an edit.
     * Only the paragraphs the edit touched are rebuilt, and an insertion to the right of a
     * line's last tab cannot move that tab, so ordinary typing after indentation does no
     * span work at all. Stops are paragraph spans, so the text, caret, selection, undo
     * history and dirty state are untouched.
     */
    private void refreshTabStops(@NonNull Editable text) {
        int start = pendingTabStart;
        int end = pendingTabEnd;
        boolean removed = pendingTabRemoval;
        pendingTabStart = -1;
        pendingTabEnd = -1;
        pendingTabRemoval = false;
        if (suppressTabRefresh || start < 0 || text.length() == 0) {
            return;
        }
        int length = text.length();
        int from = Math.min(start, length);
        int to = Math.min(Math.max(end, from), length);
        int regionStart = from;
        while (regionStart > 0 && text.charAt(regionStart - 1) != '\n') {
            regionStart--;
        }
        int regionEnd = to;
        while (regionEnd < length && text.charAt(regionEnd) != '\n') {
            regionEnd++;
        }
        if (regionStart >= regionEnd) {
            return;
        }
        // A pure insertion after the line's last tab leaves every tab column unchanged.
        // Removal is different: replacing text drops the paragraph spans it overlapped,
        // so even a deletion to the right of the tabs needs the line re-stopped.
        if (!removed && !hasTabBetween(text, Math.max(regionStart, from), regionEnd)) {
            return;
        }
        clearTabStops(text, regionStart, regionEnd);
        int budget = EditorTabStops.MAX_SPANS
                - text.getSpans(0, length, LineTabStop.class).length;
        applyTabStops(text, regionStart, regionEnd, budget);
        invalidate();
    }

    /** Recomputes every stop, for loads, tab-size changes and font-size changes. */
    private void rebuildTabStops() {
        CharSequence current = body.getText();
        if (!(current instanceof Editable)) {
            return;
        }
        Editable text = (Editable) current;
        clearTabStops(text, 0, text.length());
        if (text.length() == 0) {
            return;
        }
        applyTabStops(text, 0, text.length(), EditorTabStops.MAX_SPANS);
        invalidate();
    }

    /** Adds stops line by line over {@code [start, end)}; column targets never cross a '\n'. */
    private void applyTabStops(@NonNull Editable text, int start, int end, int budget) {
        if (budget <= 0 || start >= end) {
            return;
        }
        float spaceWidth = Math.max(1f, body.getPaint().measureText(" "));
        int position = start;
        int remaining = budget;
        while (position < end && remaining > 0) {
            int lineEnd = position;
            while (lineEnd < end && text.charAt(lineEnd) != '\n') {
                lineEnd++;
            }
            int[] columns = EditorTabStops.targetColumns(text, position, lineEnd, tabSize);
            int count = Math.min(columns.length, remaining);
            for (int i = 0; i < count; i++) {
                text.setSpan(new LineTabStop(
                                EditorTabStops.pixelOffset(columns[i], spaceWidth)),
                        position, lineEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            remaining -= count;
            if (lineEnd >= end) {
                break;
            }
            position = lineEnd + 1;
        }
    }

    private static boolean hasTabBetween(CharSequence text, int start, int end) {
        for (int i = Math.max(0, start); i < end; i++) {
            if (text.charAt(i) == '\t') {
                return true;
            }
        }
        return false;
    }

    private static void clearTabStops(@NonNull Editable text, int start, int end) {
        if (start >= end) {
            return;
        }
        for (LineTabStop span : text.getSpans(start, end, LineTabStop.class)) {
            text.removeSpan(span);
        }
    }

    /** Runs a programmatic edit (load, undo/redo, replace) with the behaviour rules off. */
    private void runWithoutBehavior(@NonNull Runnable edit) {
        boolean previous = suppressBehaviorFilter;
        suppressBehaviorFilter = true;
        try {
            edit.run();
        } finally {
            suppressBehaviorFilter = previous;
            pendingCaretAdjust = 0;
        }
    }

    /**
     * Gutter width follows the line-number preference and the widest number this buffer
     * needs. It is measured from the live font size, so zoom, an accessibility text scale
     * and a file that grows past 9, 99 or 999 lines each get exactly the room their digits
     * require — never a hardcoded column count, and never spare pixels taken from the code.
     */
    private void updateGutterWidth() {
        if (!lineNumbersVisible) {
            gutterWidth = 0;
        } else {
            int lines = EditorGutter.lineCount(body.getText());
            float widest = body.getPaint()
                    .measureText(EditorGutter.widestLabel(lines));
            gutterWidth = EditorGutter.width(widest, gutterLeftInset, textInset, gutterMinWidth);
        }
        // Park the text to the right of the gutter's divider so line numbers and code never
        // share pixels. The other three sides need the same inset: with none, the first line
        // sits on the top edge of the panel and a wrapped line runs off the right one.
        int left = gutterWidth > 0 ? gutterWidth : textInset;
        if (body.getPaddingLeft() == left) {
            return;
        }
        body.setPadding(left, textInset, textInset, textInset);
    }

    /**
     * The width the painted numbers and their tap strip currently occupy, 0 when line numbers
     * are hidden. Nothing in the app positions itself against it, so it stays package-private
     * and exists for the connected tests, which must tap inside the real strip rather than
     * re-deriving its size from a dimension.
     */
    @VisibleForTesting
    int getGutterWidth() {
        return gutterWidth;
    }

    /**
     * Records the width the text field must at least cover before measuring the child, using
     * the same arithmetic {@link ScrollView} applies to build the child's width spec. Reading it
     * here rather than from {@code getWidth()} keeps the floor correct on the very first pass,
     * so no second layout round is needed.
     */
    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int available = MeasureSpec.getSize(widthMeasureSpec)
                - getPaddingLeft() - getPaddingRight();
        if (available > 0) {
            bodyMinWidth = available;
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        drawCurrentLine(canvas);
        drawGutter(canvas);
        drawWhitespaceMarks(canvas);
    }

    private void drawGutter(@NonNull Canvas canvas) {
        if (!lineNumbersVisible) {
            return;
        }
        Layout layout = body.getLayout();
        if (layout == null) {
            return;
        }
        int lineCount = layout.getLineCount();

        Paint divider = new Paint();
        divider.setColor(ContextCompat.getColor(getContext(), R.color.nx_outline));
        divider.setStrokeWidth(1f);

        // The canvas handed to onDraw is already scrolled by this view's scroll offset —
        // it is the same coordinate system the children (the text) are drawn in. Painting
        // the gutter in content coordinates therefore needs no extra translation; shifting
        // by -getScrollY() on top of that would double the offset and push the numbers
        // off the top of the screen as soon as the file is scrolled.
        int top = getPaddingTop() + body.getCompoundPaddingTop();
        // With word wrap one logical line can occupy several layout rows, so the gutter
        // numbers by counting newlines instead of the row index. Unwrapped text keeps the
        // cheap index path (row i is always logical line i there).
        CharSequence text = wordWrapEnabled ? body.getText() : null;
        // Rows outside the viewport are measured but never drawn: a long file is scrolled
        // with the numbers following it, not repainted from line one every frame.
        int visibleTop = getScrollY() + getPaddingTop();
        int visibleBottom = getScrollY() + getHeight() - getPaddingBottom();
        int logicalLine = 1;
        int lastRowStart = 0;
        for (int i = 0; i < lineCount; i++) {
            // Metrics come from the text's own Layout, so the numbers line up with
            // the rendered lines exactly instead of drifting as font metrics differ
            // from the layout's per-line heights.
            float baseline = top + layout.getLineBaseline(i);
            int label;
            if (text != null) {
                int rowStart = layout.getLineStart(i);
                for (int c = lastRowStart; c < rowStart && c < text.length(); c++) {
                    if (text.charAt(c) == '\n') {
                        logicalLine++;
                    }
                }
                lastRowStart = rowStart;
                label = logicalLine;
            } else {
                label = i + 1;
            }
            int rowTop = top + layout.getLineTop(i);
            int rowBottom = top + layout.getLineBottom(i);
            if (rowBottom < visibleTop || rowTop > visibleBottom) {
                continue;
            }
            canvas.drawText(String.valueOf(label), gutterWidth - textInset, baseline,
                    gutterPaint);
        }
        float dividerTop = Math.max(top, visibleTop);
        float dividerBottom = Math.min(top + layout.getLineBottom(Math.max(1, lineCount) - 1),
                Math.max(dividerTop, visibleBottom));
        canvas.drawLine(gutterWidth, dividerTop, gutterWidth, dividerBottom, divider);
    }

    /**
     * Tints the band behind the line holding the caret. Like the gutter it is painted in
     * content coordinates, so it tracks the buffer when it scrolls, and before the
     * children, so it stays behind the text instead of washing it out.
     */
    private void drawCurrentLine(@NonNull Canvas canvas) {
        if (!currentLineHighlightEnabled) {
            return;
        }
        Layout layout = body.getLayout();
        CharSequence text = body.getText();
        if (layout == null || text == null || text.length() == 0) {
            return;
        }
        int caret = Selection.getSelectionStart(text);
        if (caret < 0) {
            return;
        }
        int top = getPaddingTop() + body.getCompoundPaddingTop();
        int line = layout.getLineForOffset(Math.min(caret, text.length()));
        Paint band = new Paint();
        band.setColor(ContextCompat.getColor(getContext(), R.color.editor_current_line));
        canvas.drawRect(gutterWidth, top + layout.getLineTop(line),
                Math.max(getWidth(), gutterWidth + 1),
                top + layout.getLineBottom(line), band);
    }

    /**
     * Marks spaces and tabs so indentation stays visible in plain files. Only the rows on
     * screen are walked, so the cost scales with the viewport rather than with the file.
     * Positions come from the body's own layout, shifted by its horizontal scroll, so the
     * marks stay glued to the characters on long unwrapped lines.
     */
    private void drawWhitespaceMarks(@NonNull Canvas canvas) {
        if (!showWhitespaceEnabled) {
            return;
        }
        Layout layout = body.getLayout();
        CharSequence text = body.getText();
        if (layout == null || text == null || text.length() == 0) {
            return;
        }
        Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG);
        mark.setColor(ContextCompat.getColor(getContext(), R.color.editor_whitespace_mark));
        mark.setStyle(Paint.Style.STROKE);
        mark.setStrokeWidth(Math.max(1f, getResources().getDisplayMetrics().density));

        int top = getPaddingTop() + body.getCompoundPaddingTop();
        int horizontalShift = body.getScrollX();
        // Visible rows only: the canvas is in content coordinates, so the viewport is the
        // band between this view's scroll offset and the offset plus its height.
        int firstRow = layout.getLineForVertical(Math.max(0, getScrollY() - top));
        int lastRow = layout.getLineForVertical(getScrollY() - top + getHeight());
        lastRow = Math.min(Math.max(firstRow, lastRow), layout.getLineCount() - 1);
        float cellWidth = Math.max(1f, body.getPaint().measureText("m"));
        float inset = cellWidth * 0.25f;
        float dotRadius = Math.max(1f, cellWidth * 0.07f);

        for (int row = firstRow; row <= lastRow; row++) {
            int start = layout.getLineStart(row);
            int end = layout.getLineEnd(row);
            float midY = top + (layout.getLineTop(row) + layout.getLineBottom(row)) / 2f;
            for (int i = start; i < end; i++) {
                char c = text.charAt(i);
                if (c == ' ') {
                    float x = layout.getPrimaryHorizontal(i) - horizontalShift;
                    canvas.drawCircle(x + inset, midY, dotRadius, mark);
                } else if (c == '\t') {
                    float x = layout.getPrimaryHorizontal(i) - horizontalShift;
                    canvas.drawLine(x + inset, midY, x + cellWidth * 0.8f, midY, mark);
                }
            }
        }
    }

    /** Sets the document text. Used to load a file; does not itself mark anything dirty. */
    public void setContent(@NonNull String content) {
        if (content.equals(getContent())) {
            return;
        }
        // Loading is never a keystroke: the behaviour rules must not rewrite a file that
        // merely contains brackets, quotes or indented braces. The buffer is replaced, so
        // its tab stops are rebuilt once here rather than through the watcher.
        boolean previous = suppressTabRefresh;
        suppressTabRefresh = true;
        try {
            runWithoutBehavior(() -> body.setText(content));
        } finally {
            suppressTabRefresh = previous;
        }
        rebuildTabStops();
    }

    @NonNull
    public String getContent() {
        CharSequence text = body.getText();
        return text == null ? "" : text.toString();
    }

    /**
     * The current selection, or "" when nothing is selected, for the AI context layer
     * (Step 9). The surface is a real editable field now, so this returns whatever the
     * user has actually selected — or "" when the selection is collapsed.
     */
    @NonNull
    @Override
    public String getSelectedText() {
        CharSequence text = body.getText();
        if (text == null || text.length() == 0) {
            return "";
        }
        int start = Selection.getSelectionStart(text);
        int end = Selection.getSelectionEnd(text);
        if (start < 0 || end < 0 || start == end) {
            return "";
        }
        if (start > end) {
            int swap = start;
            start = end;
            end = swap;
        }
        return text.subSequence(start, end).toString();
    }

    /**
     * Applies syntax highlighting for a language; null disables colouring. Re-applying
     * the language already in effect is a no-op: the document-change path schedules its
     * own highlight, so re-binding a tab must not re-colour on every keystroke.
     */
    public void setLanguage(@Nullable EditorLanguage language) {
        if (language == getLanguage()) {
            return;
        }
        this.highlighter = language == null ? null : new SyntaxHighlighter(language);
        applyHighlight(getContent());
    }

    // ----------------------------------------------------------- find matches

    /**
     * Paints every search match and gives the active one a stronger colour. Find spans
     * are independent of syntax spans, so a background recolor never drops either set,
     * and they never alter the text or the dirty flag. Invalid or stale ranges are
     * skipped rather than throwing.
     */
    public void setFindMatches(@NonNull List<FindReplaceEngine.Match> matches, int activeIndex) {
        CharSequence current = body.getText();
        if (!(current instanceof Editable)) {
            return;
        }
        Editable editable = (Editable) current;
        clearFindMatches();
        for (int i = 0; i < matches.size(); i++) {
            FindReplaceEngine.Match match = matches.get(i);
            if (match.getStart() < 0 || match.getEnd() > editable.length()
                    || match.getStart() >= match.getEnd()) {
                continue;
            }
            editable.setSpan(new FindMatchSpan(findMatchColor(i == activeIndex)),
                    match.getStart(), match.getEnd(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        invalidate();
    }

    /** Removes only this view's find spans; syntax colour and IME spans are untouched. */
    public void clearFindMatches() {
        CharSequence current = body.getText();
        if (!(current instanceof Editable)) {
            return;
        }
        Editable editable = (Editable) current;
        for (FindMatchSpan span : editable.getSpans(0, editable.length(), FindMatchSpan.class)) {
            editable.removeSpan(span);
        }
        invalidate();
    }

    public int getSelectionStart() {
        CharSequence text = body.getText();
        return text == null ? -1 : Selection.getSelectionStart(text);
    }

    public int getSelectionEnd() {
        CharSequence text = body.getText();
        return text == null ? -1 : Selection.getSelectionEnd(text);
    }

    /** Selects an exact range without taking focus away from the find query field. */
    public void selectRange(int start, int end) {
        CharSequence text = body.getText();
        if (text == null) {
            return;
        }
        int length = text.length();
        int from = Math.max(0, Math.min(start, length));
        int to = Math.max(0, Math.min(end, length));
        if (from > to) {
            int swap = from;
            from = to;
            to = swap;
        }
        body.setSelection(from, to);
        revealSelection();
    }

    /** Collapses the selection to one offset without changing focus. */
    public void setCaret(int offset) {
        CharSequence text = body.getText();
        if (text == null) {
            return;
        }
        int safe = Math.max(0, Math.min(offset, text.length()));
        body.setSelection(safe);
        revealSelection();
    }

    /**
     * Replaces a range in the live Editable. This keeps the caret, selection, scroll and
     * span machinery intact and routes through the normal text watchers, unlike setText,
     * which would reset all of them.
     */
    public void replaceRange(int start, int end, @NonNull String replacement) {
        CharSequence text = body.getText();
        if (!(text instanceof Editable)) {
            return;
        }
        int length = text.length();
        int from = Math.max(0, Math.min(start, length));
        int to = Math.max(0, Math.min(end, length));
        if (from > to) {
            int swap = from;
            from = to;
            to = swap;
        }
        final int replaceFrom = from;
        final int replaceTo = to;
        // Undo/redo and Find & Replace replay text exactly as recorded; letting the
        // behaviour rules expand it again would corrupt both the recorded step and the
        // file that eventually gets saved.
        runWithoutBehavior(() -> ((Editable) text).replace(replaceFrom, replaceTo, replacement));
    }

    /** Returns keyboard focus to the code buffer after the find bar closes. */
    public void focusEditor() {
        body.requestFocus();
    }

    private int findMatchColor(boolean active) {
        return ContextCompat.getColor(getContext(), active
                ? R.color.editor_find_active_background
                : R.color.editor_find_match_background);
    }

    /**
     * Scrolls the active selection into view after layout. The outer ScrollView owns the
     * vertical offset; the text body owns horizontal scrolling for unwrapped long lines.
     */
    private void revealSelection() {
        CharSequence text = body.getText();
        if (text == null) {
            return;
        }
        int start = Selection.getSelectionStart(text);
        int end = Selection.getSelectionEnd(text);
        if (start < 0 || end < 0) {
            return;
        }
        final int offset = Math.max(start, end);
        body.post(() -> {
            CharSequence current = body.getText();
            Layout layout = body.getLayout();
            if (layout == null || current == null) {
                return;
            }
            int safe = Math.max(0, Math.min(offset, current.length()));
            body.bringPointIntoView(safe);
            int line = layout.getLineForOffset(safe);
            int lineTop = body.getTop() + body.getPaddingTop() + layout.getLineTop(line);
            int lineBottom = body.getTop() + body.getPaddingTop() + layout.getLineBottom(line);
            int target = lineTop - Math.max(0, (getHeight() - (lineBottom - lineTop)) / 2);
            scrollTo(0, Math.max(0, target));
        });
    }

    @Nullable
    public EditorLanguage getLanguage() {
        return highlighter == null ? null : highlighter.getLanguage();
    }

    private void scheduleHighlight(@NonNull String source) {
        if (!syntaxHighlightEnabled) {
            return;
        }
        final int token = ++generation;
        mainHandler.postDelayed(() -> {
            if (token == generation) {
                applyHighlight(source, token);
            }
        }, HIGHLIGHT_DELAY_MS);
    }

    private void applyHighlight(@NonNull String source) {
        applyHighlight(source, ++generation);
    }

    private void applyHighlight(@NonNull String source, final int token) {
        final SyntaxHighlighter active = highlighter;
        if (!syntaxHighlightEnabled || active == null || source.isEmpty()) {
            return;
        }
        highlightExecutor.execute(() -> {
            List<SyntaxHighlighter.Span> spans = active.highlight(source);
            mainHandler.post(() -> {
                if (token != generation || active != highlighter) {
                    return;
                }
                CharSequence current = body.getText();
                if (current == null || !current.toString().equals(source)) {
                    return;
                }
                if (!(current instanceof Editable)) {
                    return;
                }
                Editable target = (Editable) current;
                clearHighlightSpans(target);
                for (SyntaxHighlighter.Span span : spans) {
                    if (span.getEnd() > target.length()) {
                        continue;
                    }
                    target.setSpan(new HighlightSpan(colorFor(span.getToken())),
                            span.getStart(), span.getEnd(),
                            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                invalidate();
            });
        });
    }

    /**
     * Marker for colour spans this view owns. Only they are cleared before a re-colour,
     * so the IME's composing underline (also a CharacterStyle) and the selection handles
     * survive highlighting while the user is mid-composition.
     */
    private static final class HighlightSpan extends ForegroundColorSpan {
        HighlightSpan(int color) {
            super(color);
        }
    }

    /**
     * One tab stop owned by this surface, scoped to a single line.
     *
     * <p>{@link TabStopSpan} alone is only a paragraph style, and DynamicLayout re-measures
     * a paragraph only for {@link UpdateLayout} spans. Without the second marker a new stop
     * would not move the tab until the next text change.
     */
    private static final class LineTabStop implements TabStopSpan, UpdateLayout {
        private final int offsetPx;

        LineTabStop(int offsetPx) {
            this.offsetPx = offsetPx;
        }

        @Override
        public int getTabStop() {
            return offsetPx;
        }
    }

    /** Marker for search highlights; cleared separately from syntax colour spans. */
    private static final class FindMatchSpan extends BackgroundColorSpan {
        FindMatchSpan(int color) {
            super(color);
        }
    }

    private static void clearHighlightSpans(@NonNull Editable target) {
        for (HighlightSpan span : target.getSpans(0, target.length(), HighlightSpan.class)) {
            target.removeSpan(span);
        }
    }

    private int colorFor(@NonNull SyntaxHighlighter.Token token) {
        Context context = getContext();
        switch (token) {
            case KEYWORD:
                return ContextCompat.getColor(context, R.color.editor_palette_keyword);
            case TYPE:
                return ContextCompat.getColor(context, R.color.editor_palette_type);
            case STRING:
                return ContextCompat.getColor(context, R.color.editor_palette_string);
            case COMMENT:
                return ContextCompat.getColor(context, R.color.editor_palette_comment);
            case NUMBER:
                return ContextCompat.getColor(context, R.color.editor_palette_number);
            case TAG:
                return ContextCompat.getColor(context, R.color.editor_palette_tag);
            case PLAIN:
            default:
                return ContextCompat.getColor(context, R.color.editor_palette_foreground);
        }
    }

    /** Releases the background highlight worker when the view is discarded. */
    public void dispose() {
        selectionChangedListener = null;
        highlightExecutor.shutdownNow();
        mainHandler.removeCallbacksAndMessages(null);
    }

    /** Real EditText that exposes selection changes without changing editing behaviour. */
    private final class BodyEditText extends AppCompatEditText {
        BodyEditText(Context context) {
            super(context);
        }

        /**
         * Covers every column of the visible line, not only the ones with characters in them.
         * The rest of the editing behaviour is untouched: a tap in the added area still resolves
         * through the same layout, which clamps the caret to the end of the touched line, and a
         * long line keeps whatever width it already needed because this only ever adds.
         */
        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            if (bodyMinWidth > getMeasuredWidth()) {
                setMeasuredDimension(bodyMinWidth, getMeasuredHeight());
            }
        }

        @Override
        protected void onSelectionChanged(int selStart, int selEnd) {
            super.onSelectionChanged(selStart, selEnd);
            if (currentLineHighlightEnabled) {
                // The band follows the caret, so every caret move repaints the surface.
                EditorSurfaceView.this.invalidate();
            }
            if (selectionChangedListener != null) {
                selectionChangedListener.onSelectionChanged(selStart, selEnd);
            }
        }
    }
}
