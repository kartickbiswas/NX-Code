package com.nexbytex.nxcode.ui.settings;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.nexbytex.nxcode.R;

/**
 * Flat settings row with a trailing switch. Tapping anywhere on the row toggles it.
 */
public class SettingsSwitchRowView extends LinearLayout {

    private TextView titleView;
    private TextView subtitleView;
    private MaterialSwitch switchView;

    public SettingsSwitchRowView(Context context) {
        this(context, null);
    }

    public SettingsSwitchRowView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public SettingsSwitchRowView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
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

        View.inflate(context, R.layout.view_settings_switch_row, this);
        titleView = findViewById(R.id.settings_row_title);
        subtitleView = findViewById(R.id.settings_row_subtitle);
        switchView = findViewById(R.id.settings_row_switch);

        TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.SettingsSwitchRowView);
        try {
            CharSequence title = a.getText(R.styleable.SettingsSwitchRowView_rowTitle);
            if (title != null) {
                setRowTitle(title);
            }
            setRowSubtitle(a.getText(R.styleable.SettingsSwitchRowView_rowSubtitle));
            switchView.setChecked(a.getBoolean(R.styleable.SettingsSwitchRowView_rowChecked, false));
        } finally {
            a.recycle();
        }

        if (getBackground() == null) {
            setBackgroundResource(R.drawable.bg_ripple_row);
        }

        setOnClickListener(v -> {
            if (switchView.isEnabled()) {
                switchView.toggle();
            }
        });
    }

    public void setRowTitle(@Nullable CharSequence title) {
        titleView.setText(title);
        switchView.setContentDescription(title);
    }

    public void setRowSubtitle(@Nullable CharSequence subtitle) {
        if (subtitle == null || subtitle.length() == 0) {
            subtitleView.setVisibility(GONE);
        } else {
            subtitleView.setText(subtitle);
            subtitleView.setVisibility(VISIBLE);
        }
    }

    public boolean isChecked() {
        return switchView.isChecked();
    }

    public void setChecked(boolean checked) {
        switchView.setChecked(checked);
    }

    public void setOnCheckedChangeListener(android.widget.CompoundButton.OnCheckedChangeListener l) {
        switchView.setOnCheckedChangeListener(l);
    }

    public void setSwitchEnabled(boolean enabled) {
        switchView.setEnabled(enabled);
        setEnabled(enabled);
    }
}
