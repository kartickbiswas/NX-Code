package com.nexbytex.nxcode.ui.settings;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.R;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shows the third-party notices shipped with this build. The document is
 * copied into assets from the repository's THIRD_PARTY_NOTICES.md, so the
 * screen never presents notices that were not part of the build.
 */
public class LicensesFragment extends BaseSettingsFragment {

    private static final String NOTICES_ASSET = "THIRD_PARTY_NOTICES.md";

    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private TextView body;

    @Override
    protected int getLayoutId() {
        return R.layout.fragment_settings_licenses;
    }

    @Override
    protected int getTitleId() {
        return R.string.screen_licenses;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        body = view.findViewById(R.id.licenses_body);
        body.setText(R.string.licenses_loading);

        Context context = requireContext().getApplicationContext();
        loader.execute(() -> {
            String notices;
            try {
                notices = readNotices(context);
            } catch (IOException | RuntimeException e) {
                notices = null;
            }
            String result = notices == null
                    ? context.getString(R.string.licenses_load_failed) : notices;
            view.post(() -> {
                if (isAdded() && body != null) {
                    body.setText(result);
                }
            });
        });
    }

    @Override
    public void onDestroyView() {
        body = null;
        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        loader.shutdownNow();
        super.onDestroy();
    }

    private static String readNotices(Context context) throws IOException {
        try (InputStream in = context.getAssets().open(NOTICES_ASSET);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
