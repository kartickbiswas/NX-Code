package com.nexbytex.nxcode.ui.common;

import android.content.Context;
import android.view.View;
import android.view.animation.AnimationUtils;

import androidx.annotation.AnimRes;
import androidx.annotation.NonNull;

import com.nexbytex.nxcode.data.AppSettings;

/**
 * Gates NX Code's own decorative animations behind the Reduce Motion preference.
 *
 * <p>This never touches system animation scales; the platform accessibility
 * "Remove animations" setting continues to work independently.</p>
 */
public final class MotionPolicy {

    private MotionPolicy() {
    }

    public static boolean isReduced(@NonNull Context context) {
        return AppSettings.persisted(context).reduceMotion();
    }

    /**
     * Starts {@code animationRes} unless motion is reduced, in which case the
     * view is placed directly in its final visual state.
     */
    public static void playEnter(@NonNull View view, @AnimRes int animationRes, boolean reduced) {
        view.clearAnimation();
        if (reduced) {
            view.setAlpha(1f);
            view.setTranslationY(0f);
            view.setScaleX(1f);
            view.setScaleY(1f);
            return;
        }
        view.startAnimation(AnimationUtils.loadAnimation(view.getContext(), animationRes));
    }
}
