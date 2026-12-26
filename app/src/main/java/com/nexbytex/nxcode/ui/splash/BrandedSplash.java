package com.nexbytex.nxcode.ui.splash;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.ui.common.MotionPolicy;

/**
 * Cold-start branded splash overlay.
 *
 * <p>The platform splash screen is configured to show only the splash background
 * (no system app-logo icon). This overlay is added on top of the activity content
 * right after a cold start so the NX Code logo fades in on the same background,
 * holds briefly, then fades out into the launched screen. It is not clickable, so
 * content underneath remains interactive while it is visible.
 */
public final class BrandedSplash {

    private BrandedSplash() {
    }

    /**
     * Attaches the branded splash overlay for a cold start.
     * No-op when the activity is being recreated from saved state.
     */
    public static void attachIfColdStart(@NonNull Activity activity,
                                         @Nullable Bundle savedInstanceState) {
        if (savedInstanceState != null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null) {
            return;
        }
        View overlay = activity.getLayoutInflater()
                .inflate(R.layout.view_splash_logo, content, false);
        content.addView(overlay);

        int holdMs = activity.getResources().getInteger(R.integer.nx_splash_hold_ms);
        int fadeInMs = activity.getResources().getInteger(R.integer.nx_splash_fade_in_ms);
        int fadeOutMs = activity.getResources().getInteger(R.integer.nx_splash_fade_out_ms);

        View logo = overlay.findViewById(R.id.splash_logo);
        if (MotionPolicy.isReduced(activity)) {
            logo.setAlpha(1f);
            overlay.postDelayed(() -> removeOverlay(overlay), holdMs);
            return;
        }

        logo.setAlpha(0f);
        logo.animate().alpha(1f).setDuration(fadeInMs).start();

        overlay.postDelayed(() -> overlay.animate()
                .alpha(0f)
                .setDuration(fadeOutMs)
                .withEndAction(() -> removeOverlay(overlay))
                .start(), holdMs);
    }

    private static void removeOverlay(@NonNull View overlay) {
        if (overlay.getParent() instanceof ViewGroup) {
            ((ViewGroup) overlay.getParent()).removeView(overlay);
        }
    }
}
