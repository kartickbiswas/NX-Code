package com.nexbytex.nxcode.ui.settings;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.LayoutRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.navigation.Navigation;
import androidx.navigation.NavOptions;

import com.nexbytex.nxcode.R;

/**
 * Shared scaffolding for Settings screens: toolbar title, back navigation,
 * and bottom inset handling on the scrollable content.
 */
public abstract class BaseSettingsFragment extends Fragment {

    @LayoutRes
    protected abstract int getLayoutId();

    @StringRes
    protected abstract int getTitleId();

    protected boolean showBack() {
        return true;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(getLayoutId(), container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        setupToolbar(view);
        setupScrollInsets(view);
    }

    private void setupToolbar(@NonNull View view) {
        Toolbar toolbar = view.findViewById(R.id.screen_toolbar);
        toolbar.setTitle(getTitleId());
        toolbar.setTitleTextAppearance(requireContext(), R.style.TextAppearance_NXCode_Title);
        if (showBack()) {
            toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
            toolbar.setNavigationContentDescription(R.string.back_cd);
            toolbar.setNavigationOnClickListener(
                    v -> Navigation.findNavController(toolbar).navigateUp());
        } else {
            toolbar.setNavigationIcon(null);
        }
    }

    private void setupScrollInsets(@NonNull View view) {
        View scroll = view.findViewById(R.id.settings_scroll);
        if (scroll == null) {
            return;
        }
        ViewCompat.setOnApplyWindowInsetsListener(scroll, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), bars.bottom);
            return insets;
        });
    }

    protected void navigate(int destinationId) {
        // launchSingleTop: a double-tap on a settings row must not push the same
        // destination onto the back stack twice.
        Navigation.findNavController(requireView()).navigate(destinationId, null,
                new NavOptions.Builder().setLaunchSingleTop(true).build());
    }

    protected void bindRowClick(@NonNull View root, int rowId, int destinationId) {
        View row = root.findViewById(rowId);
        if (row != null) {
            row.setOnClickListener(v -> navigate(destinationId));
        }
    }

    protected void showToast(@StringRes int messageId) {
        Toast.makeText(requireContext(), messageId, Toast.LENGTH_SHORT).show();
    }
}
