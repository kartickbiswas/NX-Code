package com.nexbytex.nxcode.ai.remote;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import androidx.annotation.NonNull;

import com.nexbytex.nxcode.ai.AiNetworkStatus;

/**
 * Platform reachability check used by the remote providers. Reports online
 * only when an active network advertises internet capability; it makes no
 * request of its own.
 */
public final class AndroidAiNetworkStatus implements AiNetworkStatus {

    private final ConnectivityManager connectivityManager;

    public AndroidAiNetworkStatus(@NonNull Context context) {
        this.connectivityManager = (ConnectivityManager) context.getApplicationContext()
                .getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    @Override
    public boolean isOnline() {
        if (connectivityManager == null) {
            return false;
        }
        Network active = connectivityManager.getActiveNetwork();
        if (active == null) {
            return false;
        }
        NetworkCapabilities capabilities =
                connectivityManager.getNetworkCapabilities(active);
        return capabilities != null
                && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }
}
