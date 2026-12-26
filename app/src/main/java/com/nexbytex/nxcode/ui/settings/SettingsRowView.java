package com.nexbytex.nxcode.ui.settings;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.nexbytex.nxcode.R;

/**
 * Flat settings row: optional icon, title, optional subtitle, optional chevron.
 */
public class SettingsRowView extends LinearLayout {

    private TextView titleView;
    private TextView subtitleView;
    private ImageView iconView;
    private ImageView chevronView;

    public SettingsRowView(Context context) {
        this(context, null);
    }

    public SettingsRowView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public SettingsRowView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context, attrs);
    }

    private void init(Context context, @Nullable AttributeSet attrs) {
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setMinimumHeight(context.getResources()
                .getDimensionPixelSize(R.dimen.settings_row_min_height));
        int paddingV = context.getResources()
                .getDimensionPixelSize(R.dimen.settings_row_padding_v);
        setPadding(getPaddingLeft(), paddingV, getPaddingRight(), paddingV);

        View.inflate(context, R.layout.view_settings_row, this);
        titleView = findViewById(R.id.settings_row_title);
        subtitleView = findViewById(R.id.settings_row_subtitle);
        iconView = findViewById(R.id.settings_row_icon);
        chevronView = findViewById(R.id.settings_row_chevron);

        TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.SettingsRowView);
        try {
            CharSequence title = a.getText(R.styleable.SettingsRowView_rowTitle);
            if (title != null) {
                setRowTitle(title);
            }
            CharSequence subtitle = a.getText(R.styleable.SettingsRowView_rowSubtitle);
            setRowSubtitle(subtitle);
            int iconRes = a.getResourceId(R.styleable.SettingsRowView_rowIcon, 0);
            setRowIcon(iconRes);
            boolean chevron = a.getBoolean(R.styleable.SettingsRowView_rowShowChevron, false);
            setChevronVisible(chevron);
        } finally {
            a.recycle();
        }

        if (getBackground() == null) {
            setBackgroundResource(R.drawable.bg_ripple_row);
        }
    }

    public void setRowTitle(@Nullable CharSequence title) {
        titleView.setText(title);
    }

    public void setRowSubtitle(@Nullable CharSequence subtitle) {
        if (subtitle == null || subtitle.length() == 0) {
            subtitleView.setVisibility(GONE);
        } else {
            subtitleView.setText(subtitle);
            subtitleView.setVisibility(VISIBLE);
        }
    }

    public void setRowIcon(int drawableRes) {
        if (drawableRes == 0) {
            iconView.setVisibility(GONE);
        } else {
            iconView.setImageResource(drawableRes);
            iconView.setVisibility(VISIBLE);
        }
    }

    public void setChevronVisible(boolean visible) {
        chevronView.setVisibility(visible ? VISIBLE : GONE);
    }
}
