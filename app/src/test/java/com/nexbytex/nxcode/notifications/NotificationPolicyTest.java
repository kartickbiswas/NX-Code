package com.nexbytex.nxcode.notifications;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NotificationPolicyTest {

    @Test
    public void postsWhenBackgroundedAndEverySwitchIsOn() {
        assertTrue(NotificationPolicy.shouldPost(true, true, false, false, true));
    }

    @Test
    public void postsWhenForegroundButTheAiPanelIsHidden() {
        assertTrue(NotificationPolicy.shouldPost(true, true, false, true, true));
    }

    @Test
    public void suppressesWhileTheUserIsLookingAtTheAiPanel() {
        assertFalse(NotificationPolicy.shouldPost(true, true, true, true, true));
    }

    @Test
    public void masterSwitchBlocksEverything() {
        assertFalse(NotificationPolicy.shouldPost(false, true, false, false, true));
    }

    @Test
    public void categorySwitchBlocksOnlyItsCategory() {
        assertFalse(NotificationPolicy.shouldPost(true, false, false, false, true));
    }

    @Test
    public void systemDisablementBlocksPosting() {
        assertFalse(NotificationPolicy.shouldPost(true, true, false, false, false));
    }

    @Test
    public void sameSignatureWithinWindowIsADuplicate() {
        assertTrue(NotificationPolicy.isDuplicate(
                "ai_completed", "ai_completed", 1_000L, 1_000L + 4_999L));
    }

    @Test
    public void sameSignatureAfterWindowIsNotADuplicate() {
        assertFalse(NotificationPolicy.isDuplicate(
                "ai_completed", "ai_completed", 1_000L,
                1_000L + NotificationPolicy.DUPLICATE_WINDOW_MS));
    }

    @Test
    public void differentSignaturesAreNeverDuplicates() {
        assertFalse(NotificationPolicy.isDuplicate("ai_completed", "ai_failed", 1_000L, 1_500L));
        assertFalse(NotificationPolicy.isDuplicate(null, "ai_failed", 1_000L, 1_500L));
    }

    @Test
    public void clockGoingBackwardsIsNotADuplicate() {
        assertFalse(NotificationPolicy.isDuplicate("ai_completed", "ai_completed", 5_000L, 1_000L));
    }
}
