package com.nexbytex.nxcode;

import static androidx.test.espresso.Espresso.closeSoftKeyboard;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.typeTextIntoFocusedView;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom;
import static androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.nexbytex.nxcode.ai.AiToolPermission;
import com.nexbytex.nxcode.ai.context.AiContextAttachment;
import com.nexbytex.nxcode.data.AppSettings;
import com.nexbytex.nxcode.data.LaunchPrefs;
import com.nexbytex.nxcode.ui.ai.AgentActivity;
import com.nexbytex.nxcode.ui.ai.AgentConfirmation;
import com.nexbytex.nxcode.ui.ai.AgentStatus;
import com.nexbytex.nxcode.ui.ai.AiMode;
import com.nexbytex.nxcode.ui.ai.AiUiState;
import com.nexbytex.nxcode.ui.ai.AiViewModel;
import com.nexbytex.nxcode.ui.ai.ChatMessage;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** UI architecture tests for the AI screen: modes, states and preservation. */
@RunWith(AndroidJUnit4.class)
public class AiAssistantScreenTest {

    private static final long TIMEOUT_MS = 5000L;

    private static final String TAG_FILES = "files";
    private static final String TAG_EDITOR = "editor";
    private static final String TAG_TERMINAL = "terminal";
    private static final String TAG_AI = "ai";

    @Test
    public void aiScreenCreatesWithChatModeEmptyStateSuggestionsAndContext() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAi(scenario);

            assertTrue(viewOf(scenario, R.id.ai_mode_chat).isSelected());
            assertFalse(viewOf(scenario, R.id.ai_mode_agent).isSelected());
            assertEquals(View.VISIBLE, viewOf(scenario, R.id.ai_chat_container).getVisibility());
            assertEquals(View.GONE, viewOf(scenario, R.id.ai_agent_container).getVisibility());

            assertEquals(context().getString(R.string.screen_ai_assistant),
                    textOf(scenario, R.id.ai_chat_empty_title));
            assertEquals(context().getString(R.string.ai_chat_empty_hint),
                    textOf(scenario, R.id.ai_chat_empty_hint));

            assertEquals(context().getString(R.string.ai_suggest_explain_project),
                    textOf(scenario, R.id.ai_suggest_explain_project));
            assertEquals(context().getString(R.string.ai_suggest_find_bug),
                    textOf(scenario, R.id.ai_suggest_find_bug));
            assertEquals(context().getString(R.string.ai_suggest_explain_selected),
                    textOf(scenario, R.id.ai_suggest_explain_selected));
            assertEquals(context().getString(R.string.ai_suggest_help_feature),
                    textOf(scenario, R.id.ai_suggest_help_feature));

            assertEquals(context().getString(R.string.cd_ai_mode_chat),
                    viewOf(scenario, R.id.ai_mode_chat).getContentDescription());
            assertEquals(context().getString(R.string.cd_ai_mode_agent),
                    viewOf(scenario, R.id.ai_mode_agent).getContentDescription());
            assertEquals(context().getString(R.string.cd_ai_send),
                    viewOf(scenario, R.id.ai_send).getContentDescription());
            assertEquals(context().getString(R.string.cd_ai_attach),
                    viewOf(scenario, R.id.ai_attach).getContentDescription());

            assertEquals(View.VISIBLE, viewOf(scenario, R.id.ai_context_row).getVisibility());
            awaitTextIn(scenario, R.id.ai_context_chips, "My Website");

            assertEquals(View.GONE, viewOf(scenario, R.id.ai_error_bar).getVisibility());
            assertEquals(View.VISIBLE, viewOf(scenario, R.id.ai_input).getVisibility());
        }
    }

    @Test
    public void modeSwitchChatAgentChatUpdatesContentImmediately() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAi(scenario);

            onView(withId(R.id.ai_mode_agent)).perform(click());
            assertFalse(viewOf(scenario, R.id.ai_mode_chat).isSelected());
            assertTrue(viewOf(scenario, R.id.ai_mode_agent).isSelected());
            assertEquals(View.GONE, viewOf(scenario, R.id.ai_chat_container).getVisibility());
            assertEquals(View.VISIBLE, viewOf(scenario, R.id.ai_agent_container).getVisibility());
            assertEquals(View.VISIBLE, viewOf(scenario, R.id.ai_agent_empty).getVisibility());
            assertEquals(context().getString(R.string.screen_ai_agent),
                    textOf(scenario, R.id.ai_agent_empty_title));
            assertEquals(context().getString(R.string.ai_agent_empty_hint),
                    textOf(scenario, R.id.ai_agent_empty_hint));
            assertEquals(context().getString(R.string.ai_task_fix_bug),
                    textOf(scenario, R.id.ai_task_fix_bug));
            assertEquals(context().getString(R.string.ai_task_run_tests),
                    textOf(scenario, R.id.ai_task_run_tests));
            assertEquals(View.GONE, viewOf(scenario, R.id.ai_agent_active).getVisibility());

            onView(withId(R.id.ai_mode_chat)).perform(click());
            assertTrue(viewOf(scenario, R.id.ai_mode_chat).isSelected());
            assertFalse(viewOf(scenario, R.id.ai_mode_agent).isSelected());
            assertEquals(View.VISIBLE, viewOf(scenario, R.id.ai_chat_container).getVisibility());
            assertEquals(View.GONE, viewOf(scenario, R.id.ai_agent_container).getVisibility());
            assertEquals(View.VISIBLE, viewOf(scenario, R.id.ai_chat_empty).getVisibility());
        }
    }

    @Test
    public void chatSuggestionFillsInputWithoutSending() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAi(scenario);

            onView(withId(R.id.ai_suggest_explain_project)).perform(click());
            assertEquals("Explain this project", textOf(scenario, R.id.ai_input));
            assertEquals(View.VISIBLE, viewOf(scenario, R.id.ai_chat_empty).getVisibility());
            assertEquals(View.GONE, viewOf(scenario, R.id.ai_chat_list).getVisibility());
            assertEquals(0, adapterCount(scenario, R.id.ai_chat_list));
        }
    }

    @Test
    public void chatSendWithAiDisabledShowsDisabledErrorAndNoMessage() {
        setSetupCompleted(true);
        AppSettings.persisted(context()).aiEnabled(false);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAi(scenario);

            scenario.onActivity(activity ->
                    ((TextView) activity.findViewById(R.id.ai_input))
                            .setText("Why is my login function failing?"));
            onView(withId(R.id.ai_send)).perform(click());

            awaitViewVisible(scenario, R.id.ai_error_bar);
            assertEquals(context().getString(R.string.ai_disabled_message),
                    textOf(scenario, R.id.ai_error_text));
            assertEquals("", textOf(scenario, R.id.ai_input));
            assertEquals(0, adapterCount(scenario, R.id.ai_chat_list));
            assertEquals(View.VISIBLE, viewOf(scenario, R.id.ai_chat_empty).getVisibility());
        }
    }

    @Test
    public void projectContextPreferenceControlsWorkspaceChip() {
        setSetupCompleted(true);
        AppSettings.persisted(context()).aiProjectContext(false);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAi(scenario);

            assertEquals(View.GONE, viewOf(scenario, R.id.ai_context_row).getVisibility());
        }
    }

    @Test
    public void savedDefaultModeSeedsAgentMode() {
        setSetupCompleted(true);
        AppSettings.persisted(context()).aiDefaultMode(AppSettings.AI_MODE_AGENT);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAi(scenario);

            assertFalse(viewOf(scenario, R.id.ai_mode_chat).isSelected());
            assertTrue(viewOf(scenario, R.id.ai_mode_agent).isSelected());
            assertEquals(View.GONE, viewOf(scenario, R.id.ai_chat_container).getVisibility());
            assertEquals(View.VISIBLE, viewOf(scenario, R.id.ai_agent_container).getVisibility());
        }
    }

    @Test
    public void chatSendAppendsUserMessageAndShowsProviderError() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAi(scenario);

            scenario.onActivity(activity ->
                    ((TextView) activity.findViewById(R.id.ai_input))
                            .setText("Why is my login function failing?"));
            onView(withId(R.id.ai_send)).perform(click());

            awaitAdapterCount(scenario, R.id.ai_chat_list, 1);
            awaitTextIn(scenario, R.id.ai_chat_list,
                    "Why is my login function failing?");
            awaitViewVisible(scenario, R.id.ai_error_bar);
            assertTrue("no provider is selected in this test environment",
                    textOf(scenario, R.id.ai_error_text)
                            .contains("No AI provider is selected"));
            assertEquals("", textOf(scenario, R.id.ai_input));
            assertEquals(View.GONE, viewOf(scenario, R.id.ai_chat_empty).getVisibility());
            assertEquals(View.VISIBLE, viewOf(scenario, R.id.ai_chat_list).getVisibility());

            onView(withId(R.id.ai_error_dismiss)).perform(click());
            awaitViewGone(scenario, R.id.ai_error_bar);
        }
    }

    @Test
    public void agentActivityRendersProgressAndStopTransitions() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAi(scenario);
            onView(withId(R.id.ai_mode_agent)).perform(click());

            scenario.onActivity(activity -> {
                AiViewModel vm = aiViewModel(activity);
                vm.setAgentTaskTitle("Fix the login error");
                vm.setAgentStatus(AgentStatus.RUNNING);
                vm.setAgentActivities(Arrays.asList(
                        new AgentActivity(AgentActivity.Type.INSPECTING,
                                "Inspecting project", null,
                                AgentActivity.Status.DONE, 1L),
                        new AgentActivity(AgentActivity.Type.READING_FILE,
                                "Reading authentication files", "src/AuthService.java",
                                AgentActivity.Status.RUNNING, 2L),
                        new AgentActivity(AgentActivity.Type.WRITING_FILE,
                                "Preparing changes", null,
                                AgentActivity.Status.PENDING, 3L)));
            });

            awaitViewVisible(scenario, R.id.ai_agent_active);
            assertEquals("Fix the login error",
                    textOf(scenario, R.id.ai_agent_task_title));
            assertEquals(context().getString(R.string.ai_status_running),
                    textOf(scenario, R.id.ai_agent_status));
            awaitTextIn(scenario, R.id.ai_agent_activities, "Inspecting project");
            awaitTextIn(scenario, R.id.ai_agent_activities, "Reading authentication files");
            awaitTextIn(scenario, R.id.ai_agent_activities, "Preparing changes");
            awaitTextIn(scenario, R.id.ai_agent_activities,
                    context().getString(R.string.ai_step_done));
            awaitTextIn(scenario, R.id.ai_agent_activities,
                    context().getString(R.string.ai_step_running));
            awaitViewVisible(scenario, R.id.ai_agent_stop);
            assertEquals(context().getString(R.string.cd_ai_stop_agent),
                    viewOf(scenario, R.id.ai_agent_stop).getContentDescription());

            onView(withId(R.id.ai_agent_stop)).perform(click());
            awaitTextEquals(scenario, R.id.ai_agent_status,
                    context().getString(R.string.ai_status_stopped));
            awaitViewGone(scenario, R.id.ai_agent_stop);
        }
    }

    @Test
    public void agentConfirmationShowsDetailsAndApplyDismisses() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAi(scenario);
            onView(withId(R.id.ai_mode_agent)).perform(click());

            scenario.onActivity(activity -> {
                AiViewModel vm = aiViewModel(activity);
                vm.setConfirmation(new AgentConfirmation(
                        "src/Login.java",
                        Arrays.asList("+ added validation",
                                "- removed duplicate condition"),
                        System.currentTimeMillis()));
            });

            awaitViewVisible(scenario, R.id.ai_agent_confirmation);
            assertEquals("src/Login.java", textOf(scenario, R.id.ai_confirmation_file));
            String changes = textOf(scenario, R.id.ai_confirmation_changes);
            assertTrue(changes.contains("+ added validation"));
            assertTrue(changes.contains("- removed duplicate condition"));
            assertEquals(context().getString(R.string.cd_ai_review_changes),
                    viewOf(scenario, R.id.ai_confirmation_review).getContentDescription());
            assertEquals(context().getString(R.string.cd_ai_reject_changes),
                    viewOf(scenario, R.id.ai_confirmation_reject).getContentDescription());
            assertEquals(context().getString(R.string.cd_ai_apply_changes),
                    viewOf(scenario, R.id.ai_confirmation_apply).getContentDescription());

            onView(withId(R.id.ai_confirmation_apply)).perform(click());
            awaitViewGone(scenario, R.id.ai_agent_confirmation);
            AiUiState state = aiViewModelState(scenario);
            assertNull(state.getConfirmation());
        }
    }

    @Test
    public void agentCommandOffersViewTerminalAndKeepsStateOnReturn() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAi(scenario);
            onView(withId(R.id.ai_mode_agent)).perform(click());

            scenario.onActivity(activity ->
                    aiViewModel(activity).setAgentCommand("./gradlew test"));

            awaitViewVisible(scenario, R.id.ai_agent_command_block);
            assertEquals(context().getString(R.string.ai_agent_command_format, "./gradlew test"),
                    textOf(scenario, R.id.ai_agent_command));
            assertEquals(context().getString(R.string.cd_ai_view_terminal),
                    viewOf(scenario, R.id.ai_agent_view_terminal).getContentDescription());

            onView(withId(R.id.ai_agent_view_terminal)).perform(click());
            awaitToolVisible(scenario, TAG_TERMINAL);

            onView(withId(R.id.ide_nav_ai)).perform(click());
            awaitToolVisible(scenario, TAG_AI);
            awaitViewVisible(scenario, R.id.ai_agent_command_block);
            assertTrue(viewOf(scenario, R.id.ai_mode_agent).isSelected());
        }
    }

    @Test
    public void aiStatePreservedAcrossTerminalAndEditorSwitches() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAi(scenario);
            onView(withId(R.id.ai_mode_agent)).perform(click());
            scenario.onActivity(activity ->
                    ((TextView) activity.findViewById(R.id.ai_input))
                            .setText("draft task"));

            onView(withId(R.id.ide_nav_terminal)).perform(click());
            awaitToolVisible(scenario, TAG_TERMINAL);
            onView(withId(R.id.ide_nav_ai)).perform(click());
            awaitToolVisible(scenario, TAG_AI);
            assertTrue(viewOf(scenario, R.id.ai_mode_agent).isSelected());
            assertEquals("draft task", textOf(scenario, R.id.ai_input));

            onView(withId(R.id.ide_nav_editor)).perform(click());
            awaitToolVisible(scenario, TAG_EDITOR);
            onView(withId(R.id.ide_nav_ai)).perform(click());
            awaitToolVisible(scenario, TAG_AI);
            assertTrue(viewOf(scenario, R.id.ai_mode_agent).isSelected());
            assertEquals("draft task", textOf(scenario, R.id.ai_input));
            assertEquals(View.VISIBLE, viewOf(scenario, R.id.ai_agent_empty).getVisibility());
        }
    }

    @Test
    public void conversationRendersAppendedMessagesAndGeneratingRow() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAi(scenario);

            scenario.onActivity(activity -> {
                AiViewModel vm = aiViewModel(activity);
                for (int i = 1; i <= 10; i++) {
                    vm.appendMessage(ChatMessage.user(i, "Conversation message " + i));
                }
                vm.appendMessage(ChatMessage.assistant(11L, "Here is the answer",
                        "int value = 42;"));
            });

            awaitAdapterCount(scenario, R.id.ai_chat_list, 11);
            awaitTextIn(scenario, R.id.ai_chat_list, "Conversation message 10");
            awaitTextIn(scenario, R.id.ai_chat_list, "int value = 42;");
            assertEquals(View.GONE, viewOf(scenario, R.id.ai_chat_empty).getVisibility());

            scenario.onActivity(activity -> aiViewModel(activity).setGenerating(true));
            awaitTextIn(scenario, R.id.ai_chat_list,
                    context().getString(R.string.ai_generating));

            scenario.onActivity(activity -> aiViewModel(activity).setGenerating(false));
            awaitAdapterCount(scenario, R.id.ai_chat_list, 11);
        }
    }

    @Test
    public void agentTaskSubmissionWithoutProviderShowsActionableError() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAi(scenario);
            onView(withId(R.id.ai_mode_agent)).perform(click());

            scenario.onActivity(activity ->
                    ((TextView) activity.findViewById(R.id.ai_input)).setText("Fix a bug"));
            onView(withId(R.id.ai_send)).perform(click());

            awaitViewVisible(scenario, R.id.ai_error_bar);
            // The error names the real missing configuration; no task is faked.
            assertTrue(textOf(scenario, R.id.ai_error_text).contains("provider"));
            assertEquals("Fix a bug", textOf(scenario, R.id.ai_input));
            assertEquals(View.VISIBLE, viewOf(scenario, R.id.ai_agent_empty).getVisibility());
            assertEquals(View.GONE, viewOf(scenario, R.id.ai_agent_active).getVisibility());
            assertEquals(AgentStatus.IDLE, aiViewModelState(scenario).getAgentStatus());
        }
    }

    @Test
    public void openFileAttachmentChipsRenderReplaceAndRemove() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAi(scenario);

            onView(withId(R.id.ide_nav_editor)).perform(click());
            awaitViewVisible(scenario, R.id.editor_tab_add);
            onView(withId(R.id.editor_tab_add)).perform(click());
            onView(allOf(isAssignableFrom(EditText.class),
                    isDescendantOfA(withId(R.id.editor_surface))))
                    .perform(click(), typeTextIntoFocusedView("int answer = 42;"));
            closeSoftKeyboard();

            onView(withId(R.id.ide_nav_ai)).perform(click());
            awaitToolVisible(scenario, TAG_AI);

            attachFromMenu(R.string.ai_context_editor);
            awaitTextIn(scenario, R.id.ai_context_chips, "untitled-1");
            AiUiState attached = aiViewModelState(scenario);
            assertEquals(1, attached.getAttachments().size());
            assertEquals(AiContextAttachment.Kind.OPEN_FILE,
                    attached.getAttachments().get(0).getKind());

            // Re-attaching the same document replaces the entry instead of duplicating it.
            attachFromMenu(R.string.ai_context_editor);
            awaitAttachmentCount(scenario, 1);

            onView(withContentDescription(R.string.ai_context_remove)).perform(click());
            awaitAttachmentCount(scenario, 0);
            // The workspace chip remains, so the context row stays visible.
            awaitTextIn(scenario, R.id.ai_context_chips, "My Website");
            assertEquals(View.VISIBLE, viewOf(scenario, R.id.ai_context_row).getVisibility());
        }
    }

    @Test
    public void paperclipOffersDocumentPickerAndKeepsPhase5Actions() {
        setSetupCompleted(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openAi(scenario);

            onView(withId(R.id.ai_attach)).perform(click());
            onView(withText(R.string.ai_attach_files)).check(matches(isDisplayed()));
            onView(withText(R.string.ai_context_editor)).check(matches(isDisplayed()));
            onView(withText(R.string.ai_context_selection)).check(matches(isDisplayed()));
            onView(withText(R.string.ai_context_files)).check(matches(isDisplayed()));
            onView(withText(R.string.ai_context_terminal)).check(matches(isDisplayed()));
            pressBack();

            Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*");
            assertFalse("the device must provide a system document picker",
                    context().getPackageManager()
                            .queryIntentActivities(picker, 0).isEmpty());
        }
    }

    // --- helpers ---

    private void attachFromMenu(int label) {
        onView(withId(R.id.ai_attach)).perform(click());
        onView(withText(label)).perform(click());
    }

    private void awaitAttachmentCount(ActivityScenario<MainActivity> scenario, int expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        int actual = -1;
        while (SystemClock.elapsedRealtime() < deadline) {
            actual = aiViewModelState(scenario).getAttachments().size();
            if (actual == expected) {
                return;
            }
            SystemClock.sleep(50L);
        }
        assertEquals(expected, actual);
    }

    private void openAi(ActivityScenario<MainActivity> scenario) {
        awaitDestination(scenario, R.id.homeFragment);
        assertTrue(clickWorkspaceRow(scenario, "My Website"));
        awaitDestination(scenario, R.id.ideWorkspaceFragment);
        awaitViewVisible(scenario, R.id.ide_nav_items);
        onView(withId(R.id.ide_nav_ai)).perform(click());
        awaitViewVisible(scenario, R.id.ai_input);
        awaitToolVisible(scenario, TAG_AI);
        awaitConfigLoaded(scenario);
    }

    /** The workspace AI configuration loads off the main thread before requests run. */
    private void awaitConfigLoaded(ActivityScenario<MainActivity> scenario) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (aiViewModelState(scenario).isConfigLoaded()) {
                return;
            }
            SystemClock.sleep(20L);
        }
        fail("workspace AI configuration did not load");
    }

    private AiViewModel aiViewModel(androidx.fragment.app.FragmentActivity activity) {
        Fragment shell = shellOf(activity.getSupportFragmentManager());
        assertNotNull(shell);
        Fragment ai = shell.getChildFragmentManager().findFragmentByTag(TAG_AI);
        assertNotNull(ai);
        return new ViewModelProvider(ai).get(AiViewModel.class);
    }

    private AiUiState aiViewModelState(ActivityScenario<MainActivity> scenario) {
        AtomicReference<AiUiState> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            AiUiState state = aiViewModel(activity).getState().getValue();
            value.set(state == null ? AiUiState.empty() : state);
        });
        return value.get();
    }

    private boolean clickWorkspaceRow(ActivityScenario<MainActivity> scenario, String label) {
        AtomicBoolean clicked = new AtomicBoolean(false);
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline && !clicked.get()) {
            scenario.onActivity(activity -> {
                View list = activity.findViewById(R.id.home_list);
                if (!(list instanceof RecyclerView)) {
                    return;
                }
                RecyclerView recycler = (RecyclerView) list;
                for (int i = 0; i < recycler.getChildCount(); i++) {
                    View child = recycler.getChildAt(i);
                    if (child.findViewById(R.id.row_name) != null
                            && containsText(child, label)) {
                        child.performClick();
                        clicked.set(true);
                        return;
                    }
                }
            });
            if (!clicked.get()) {
                SystemClock.sleep(100);
            }
        }
        return clicked.get();
    }

    private static boolean containsText(View root, String expected) {
        if (root instanceof TextView) {
            CharSequence text = ((TextView) root).getText();
            if (text != null && text.toString().contains(expected)) {
                return true;
            }
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsText(group.getChildAt(i), expected)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void awaitTextIn(ActivityScenario<MainActivity> scenario, int containerId,
                             String expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            AtomicBoolean found = new AtomicBoolean(false);
            scenario.onActivity(activity -> {
                View container = activity.findViewById(containerId);
                if (container instanceof RecyclerView) {
                    RecyclerView recycler = (RecyclerView) container;
                    for (int i = 0; i < recycler.getChildCount(); i++) {
                        if (containsText(recycler.getChildAt(i), expected)) {
                            found.set(true);
                            return;
                        }
                    }
                } else if (container instanceof ViewGroup) {
                    found.set(containsText(container, expected));
                }
            });
            if (found.get()) {
                return;
            }
            SystemClock.sleep(100);
        }
        throw new AssertionError("text not found in container " + containerId + ": " + expected);
    }

    private int adapterCount(ActivityScenario<MainActivity> scenario, int recyclerId) {
        AtomicInteger count = new AtomicInteger(-1);
        scenario.onActivity(activity -> {
            RecyclerView rv = activity.findViewById(recyclerId);
            count.set(rv == null || rv.getAdapter() == null
                    ? -1 : rv.getAdapter().getItemCount());
        });
        return count.get();
    }

    private void awaitAdapterCount(ActivityScenario<MainActivity> scenario, int recyclerId,
                                   int expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (adapterCount(scenario, recyclerId) == expected) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, adapterCount(scenario, recyclerId));
    }

    private static Fragment shellOf(FragmentManager activityFm) {
        Fragment navHost = activityFm.findFragmentById(R.id.nav_host_fragment);
        if (!(navHost instanceof NavHostFragment)) {
            return null;
        }
        FragmentManager navChildren = navHost.getChildFragmentManager();
        Fragment shell = navChildren.getPrimaryNavigationFragment();
        if (shell == null) {
            for (Fragment fragment : navChildren.getFragments()) {
                if (fragment instanceof com.nexbytex.nxcode.ui.ide.IdeWorkspaceFragment) {
                    shell = fragment;
                    break;
                }
            }
        }
        return shell;
    }

    private boolean toolVisible(ActivityScenario<MainActivity> scenario, String tag) {
        AtomicBoolean visible = new AtomicBoolean(false);
        scenario.onActivity(activity -> {
            Fragment shell = shellOf(activity.getSupportFragmentManager());
            if (shell == null) {
                return;
            }
            Fragment tool = shell.getChildFragmentManager().findFragmentByTag(tag);
            if (tool != null && tool.getView() != null) {
                visible.set(tool.getView().getVisibility() == View.VISIBLE);
            }
        });
        return visible.get();
    }

    private void awaitToolVisible(ActivityScenario<MainActivity> scenario, String tag) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (toolVisible(scenario, tag)) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertTrue("tool not visible: " + tag, toolVisible(scenario, tag));
    }

    private String textOf(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<String> value = new AtomicReference<>();
        scenario.onActivity(activity -> {
            TextView view = activity.findViewById(viewId);
            value.set(view == null || view.getText() == null
                    ? "" : view.getText().toString());
        });
        return value.get();
    }

    private void awaitTextEquals(ActivityScenario<MainActivity> scenario, int viewId,
                                 String expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (expected.equals(textOf(scenario, viewId))) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, textOf(scenario, viewId));
    }

    private View viewOf(ActivityScenario<MainActivity> scenario, int viewId) {
        AtomicReference<View> value = new AtomicReference<>();
        scenario.onActivity(activity -> value.set(activity.findViewById(viewId)));
        return value.get();
    }

    private void awaitViewVisible(ActivityScenario<MainActivity> scenario, int viewId) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            View view = viewOf(scenario, viewId);
            if (view != null && view.getVisibility() == View.VISIBLE) {
                return;
            }
            SystemClock.sleep(100);
        }
        View view = viewOf(scenario, viewId);
        assertTrue("view not visible: " + viewId,
                view != null && view.getVisibility() == View.VISIBLE);
    }

    private void awaitViewGone(ActivityScenario<MainActivity> scenario, int viewId) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            View view = viewOf(scenario, viewId);
            if (view == null || view.getVisibility() == View.GONE) {
                return;
            }
            SystemClock.sleep(100);
        }
        View view = viewOf(scenario, viewId);
        assertTrue("view not gone: " + viewId,
                view == null || view.getVisibility() == View.GONE);
    }

    private void awaitDestination(ActivityScenario<MainActivity> scenario, int expected) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (destinationOf(scenario) == expected) {
                return;
            }
            SystemClock.sleep(100);
        }
        assertEquals(expected, destinationOf(scenario));
    }

    private int destinationOf(ActivityScenario<MainActivity> scenario) {
        AtomicInteger current = new AtomicInteger(-1);
        scenario.onActivity(activity -> {
            Fragment fragment = activity.getSupportFragmentManager()
                    .findFragmentById(R.id.nav_host_fragment);
            if (fragment instanceof NavHostFragment) {
                androidx.navigation.NavController controller =
                        ((NavHostFragment) fragment).getNavController();
                if (controller.getCurrentDestination() != null) {
                    current.set(controller.getCurrentDestination().getId());
                }
            }
        });
        return current.get();
    }

    private Context context() {
        return ApplicationProvider.getApplicationContext();
    }

    private void setSetupCompleted(boolean completed) {
        LaunchPrefs.setSetupCompleted(context(), completed);
        if (completed) {
            WorkspaceSeed.ensureSeeded(context());
            prepareAiSettings();
        }
    }

    /** Deterministic AI prefs: enabled, chat mode, context on, no provider. */
    private void prepareAiSettings() {
        AppSettings settings = AppSettings.persisted(context());
        settings.aiEnabled(true);
        settings.aiDefaultMode(AppSettings.AI_MODE_CHAT);
        settings.aiProjectContext(true);
        settings.aiIncludeOpenFile(false);
        settings.aiIncludeProjectFiles(false);
        settings.aiRequireConfirmation(true);
        settings.aiProviderId(AppSettings.AI_PROVIDER_NONE);
        settings.aiModelId(AppSettings.AI_MODEL_NONE);
        settings.aiPermissionGranted(AiToolPermission.WORKSPACE_READ.getId(), false);
    }
}
