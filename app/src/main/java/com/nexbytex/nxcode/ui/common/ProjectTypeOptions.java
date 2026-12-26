package com.nexbytex.nxcode.ui.common;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.data.plugin.ExtensionContribution;
import com.nexbytex.nxcode.data.plugin.ExtensionPoint;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Merges the core project types with enabled {@code projectType} contributions. Core
 * types always win: a plugin can add a type but can never replace a built-in one.
 */
public final class ProjectTypeOptions {

    public static final String DATA_TYPE = "type";
    public static final String DATA_LABEL = "label";

    public static final class Option {
        private final String type;
        private final String label;

        public Option(@NonNull String type, @NonNull String label) {
            this.type = type;
            this.label = label;
        }

        @NonNull
        public String getType() {
            return type;
        }

        @NonNull
        public String getLabel() {
            return label;
        }
    }

    private ProjectTypeOptions() {
    }

    @NonNull
    public static List<Option> merge(@NonNull List<Option> builtIns,
                                     @Nullable List<ExtensionContribution> contributions) {
        List<Option> options = new ArrayList<>();
        Set<String> types = new HashSet<>();
        for (Option builtIn : builtIns) {
            if (types.add(builtIn.getType())) {
                options.add(builtIn);
            }
        }
        if (contributions == null) {
            return options;
        }
        for (ExtensionContribution contribution : contributions) {
            if (contribution.getPoint() != ExtensionPoint.PROJECT_TYPE) {
                continue;
            }
            String type = contribution.getData().get(DATA_TYPE);
            String label = contribution.getData().get(DATA_LABEL);
            if (type == null || label == null) {
                continue;
            }
            type = type.trim();
            label = label.trim();
            if (type.isEmpty() || label.isEmpty() || !types.add(type)) {
                continue;
            }
            options.add(new Option(type, label));
        }
        return options;
    }
}
