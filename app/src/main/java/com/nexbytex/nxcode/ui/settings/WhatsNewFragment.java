package com.nexbytex.nxcode.ui.settings;

import android.os.Bundle;
import android.text.SpannableString;
import android.text.style.BulletSpan;
import android.util.TypedValue;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.R;

/**
 * Release notes for the build that is installed on this device. The list comes
 * from {@code R.array.whats_new_highlights} and the heading from the package
 * metadata, so the screen describes this build only and never reconstructs
 * history for versions that were never shipped.
 */
public class WhatsNewFragment extends BaseSettingsFragment {

    @Override
    protected int getLayoutId() {
        return R.layout.fragment_settings_whats_new;
    }

    @Override
    protected int getTitleId() {
        return R.string.screen_whats_new;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        AppBuildInfo buildInfo = AppBuildInfo.read(requireContext());
        String unknown = getString(R.string.about_value_unknown);
        TextView title = view.findViewById(R.id.whats_new_release_title);
        title.setText(getString(R.string.whats_new_release_title,
                orUnknown(buildInfo.getVersionName(), unknown),
                orUnknown(buildInfo.getBuildNumber(), unknown)));

        LinearLayout list = view.findViewById(R.id.whats_new_list);
        int gap = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 8f,
                getResources().getDisplayMetrics());
        for (String highlight : getResources().getStringArray(R.array.whats_new_highlights)) {
            TextView item = (TextView) getLayoutInflater()
                    .inflate(R.layout.item_whats_new_highlight, list, false);
            item.setText(bulleted(highlight, gap));
            list.addView(item);
        }
    }

    private static SpannableString bulleted(String text, int gapWidth) {
        SpannableString styled = new SpannableString(text);
        styled.setSpan(new BulletSpan(gapWidth), 0, text.length(),
                SpannableString.SPAN_INCLUSIVE_EXCLUSIVE);
        return styled;
    }

    private static String orUnknown(@Nullable String value, String unknown) {
        return value == null ? unknown : value;
    }
}
