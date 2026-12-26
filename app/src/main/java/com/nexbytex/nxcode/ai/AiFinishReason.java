package com.nexbytex.nxcode.ai;

/** Why a provider stopped producing output for a request. */
public enum AiFinishReason {
    /** The provider considers the answer complete. */
    STOP,
    /** The provider hit its output-length limit. */
    LENGTH
}
