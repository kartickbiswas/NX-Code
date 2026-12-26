package com.nexbytex.nxcode.ui.common;

import android.content.res.Resources;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.nexbytex.nxcode.R;
import com.nexbytex.nxcode.data.model.WorkspaceRecord;
import com.nexbytex.nxcode.data.plugin.ExtensionPoint;
import com.nexbytex.nxcode.data.plugin.ExtensionRegistry;

import java.util.ArrayList;
import java.util.List;

/**
 * Single source of truth for Create Project's development types: their display labels
 * (string resources, in menu order), the Technology options each core type supports, and
 * the enabled {@code projectType} contributions installed plugins add.
 */
public final class ProjectTypes {

    private ProjectTypes() {
    }

    /** Core type values in display order; must match R.array.create_development_types. */
    @NonNull
    public static String[] types() {
        return new String[]{
                WorkspaceRecord.TYPE_BLANK,
                WorkspaceRecord.TYPE_WEBSITE,
                WorkspaceRecord.TYPE_ANDROID,
                WorkspaceRecord.TYPE_NODEJS,
                WorkspaceRecord.TYPE_PYTHON,
        };
    }

    @NonNull
    public static String[] labels(@NonNull Resources resources) {
        return resources.getStringArray(R.array.create_development_types);
    }

    /** Core types followed by enabled plugin-provided types, deduplicated by value. */
    @NonNull
    public static List<ProjectTypeOptions.Option> options(
            @NonNull Resources resources, @Nullable ExtensionRegistry extensions) {
        String[] types = types();
        String[] labels = labels(resources);
        List<ProjectTypeOptions.Option> builtIns = new ArrayList<>();
        for (int i = 0; i < types.length && i < labels.length; i++) {
            builtIns.add(new ProjectTypeOptions.Option(types[i], labels[i]));
        }
        return ProjectTypeOptions.merge(builtIns, extensions == null
                ? null : extensions.getEnabled(ExtensionPoint.PROJECT_TYPE));
    }

    @NonNull
    public static String[] types(@NonNull Resources resources,
                                 @Nullable ExtensionRegistry extensions) {
        List<ProjectTypeOptions.Option> options = options(resources, extensions);
        String[] types = new String[options.size()];
        for (int i = 0; i < options.size(); i++) {
            types[i] = options.get(i).getType();
        }
        return types;
    }

    @NonNull
    public static String[] labels(@NonNull Resources resources,
                                  @Nullable ExtensionRegistry extensions) {
        List<ProjectTypeOptions.Option> options = options(resources, extensions);
        String[] labels = new String[options.size()];
        for (int i = 0; i < options.size(); i++) {
            labels[i] = options.get(i).getLabel();
        }
        return labels;
    }

    /** Display label for a stored type value; the raw value when unknown or null. */
    @NonNull
    public static String labelForType(@NonNull Resources resources, @Nullable String type) {
        return labelForType(resources, null, type);
    }

    @NonNull
    public static String labelForType(@NonNull Resources resources,
                                      @Nullable ExtensionRegistry extensions,
                                      @Nullable String type) {
        for (ProjectTypeOptions.Option option : options(resources, extensions)) {
            if (option.getType().equals(type)) {
                return option.getLabel();
            }
        }
        return type == null ? "" : type;
    }

    /** Stored type value for a display label; the label itself when unknown. */
    @NonNull
    public static String typeForLabel(@NonNull Resources resources, @NonNull String label) {
        return typeForLabel(resources, null, label);
    }

    @NonNull
    public static String typeForLabel(@NonNull Resources resources,
                                      @Nullable ExtensionRegistry extensions,
                                      @NonNull String label) {
        for (ProjectTypeOptions.Option option : options(resources, extensions)) {
            if (option.getLabel().equals(label)) {
                return option.getType();
            }
        }
        return label;
    }

    /** Technology options for a type; empty when the type has no technology choice. */
    @NonNull
    public static String[] technologies(@NonNull Resources resources, @Nullable String type) {
        if (WorkspaceRecord.TYPE_ANDROID.equals(type)) {
            return resources.getStringArray(R.array.create_technology_android);
        }
        if (WorkspaceRecord.TYPE_NODEJS.equals(type)) {
            return resources.getStringArray(R.array.create_technology_node);
        }
        if (WorkspaceRecord.TYPE_PYTHON.equals(type)) {
            return resources.getStringArray(R.array.create_technology_python);
        }
        if (WorkspaceRecord.TYPE_WEBSITE.equals(type)) {
            return resources.getStringArray(R.array.create_technology_website);
        }
        return new String[0];
    }
}
