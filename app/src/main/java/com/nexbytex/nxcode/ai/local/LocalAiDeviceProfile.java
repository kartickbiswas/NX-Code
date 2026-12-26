package com.nexbytex.nxcode.ai.local;

import android.app.ActivityManager;
import android.content.Context;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * Device memory signals used for the local provider's graceful low-memory
 * gating. Kept as an interface so unit tests can pin deterministic values;
 * the production implementation reads {@link ActivityManager}.
 *
 * <p>The numbers are heuristics, not guarantees: a device passing these
 * checks can still fail to load a model (kernel, zram and other apps all
 * take a cut). The provider treats any runtime-side failure as a structured
 * error regardless.</p>
 */
public interface LocalAiDeviceProfile {

    /** Whether Android classifies this device as low-RAM. */
    boolean isLowRamDevice();

    /** Approximate bytes of memory currently available to the system. */
    long availableMemoryBytes();

    /** Production profile backed by {@link ActivityManager}. */
    @NonNull
    static LocalAiDeviceProfile forContext(@NonNull Context context) {
        Objects.requireNonNull(context, "context");
        ActivityManager manager =
                (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (manager == null) {
            // No ActivityManager: fall back to "unknown" — the size-based gate
            // is skipped rather than failing closed on a working device.
            return new LocalAiDeviceProfile() {
                @Override
                public boolean isLowRamDevice() {
                    return false;
                }

                @Override
                public long availableMemoryBytes() {
                    return Long.MAX_VALUE;
                }
            };
        }
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        manager.getMemoryInfo(info);
        boolean lowRamDevice = manager.isLowRamDevice();
        return new LocalAiDeviceProfile() {
            @Override
            public boolean isLowRamDevice() {
                return lowRamDevice;
            }

            @Override
            public long availableMemoryBytes() {
                manager.getMemoryInfo(info);
                return info.availMem;
            }
        };
    }
}
