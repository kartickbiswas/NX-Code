package com.nexbytex.nxcode.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class UiDesignResourcesTest {

    @Test
    public void lightAndDarkTextRemainReadableOnGlassAndOpaqueSurfaces() throws Exception {
        for (String directory : new String[]{"values", "values-night"}) {
            Map<String, Long> colors = colors(directory);
            long background = colors.get("nx_background");
            for (String surface : new String[]{"nx_background", "nx_surface",
                    "nx_surface_container", "nx_glass_surface"}) {
                long fill = composite(colors.get(surface), background);
                for (String foreground : new String[]{"nx_on_surface", "nx_on_surface_secondary",
                        "nx_error", "nx_success", "nx_warning"}) {
                    assertContrast(directory + ": " + foreground + " on " + surface,
                            colors.get(foreground), fill);
                }
            }
        }
    }

    @Test
    public void layeredGlassFacesStayReadableOverTheShellGradient() throws Exception {
        // A panel is translucent, so its real fill is the glass composited over whichever
        // shell tone sits behind it. Both shell endpoints are checked, not just the average.
        for (String directory : new String[]{"values", "values-night"}) {
            Map<String, Long> colors = colors(directory);
            for (String surface : new String[]{"nx_glass_surface_top", "nx_glass_surface_bottom"}) {
                for (String shell : new String[]{"nx_shell_top", "nx_shell_bottom"}) {
                    long fill = composite(colors.get(surface), colors.get(shell));
                    for (String foreground : new String[]{"nx_on_surface",
                            "nx_on_surface_secondary", "nx_error", "nx_success", "nx_warning"}) {
                        assertContrast(directory + ": " + foreground + " on " + surface
                                + " over " + shell, colors.get(foreground), fill);
                    }
                }
            }
            // The dock and the keycaps carry icon and label text only.
            for (String surface : new String[]{"nx_bar_glass_top", "nx_bar_glass_bottom",
                    "nx_key_top", "nx_key_bottom"}) {
                long fill = composite(colors.get(surface), colors.get("nx_shell_bottom"));
                for (String foreground : new String[]{"nx_on_surface",
                        "nx_on_surface_secondary"}) {
                    assertContrast(directory + ": " + foreground + " on " + surface,
                            colors.get(foreground), fill);
                }
            }
        }
    }

    @Test
    public void glassTokensAreDefinedInBothThemes() throws Exception {
        Map<String, Long> light = colors("values");
        Map<String, Long> dark = colors("values-night");
        for (String name : new String[]{"nx_glass_surface_top", "nx_glass_surface_bottom",
                "nx_glass_rim", "nx_glass_shade", "nx_glass_bloom", "nx_bar_glass_top",
                "nx_bar_glass_bottom", "nx_recess_shade", "nx_recess_light", "nx_key_top",
                "nx_key_bottom", "nx_key_edge", "nx_sheen_strong", "nx_sheen_soft",
                "nx_shell_top", "nx_shell_bottom", "nx_shell_glow", "nx_child_fill",
                "nx_child_fill_active", "nx_glass_edge", "nx_glass_inner_light",
                "nx_shell_pool_b", "nx_shell_pool_c", "nx_chip_glass_top",
                "nx_chip_glass_bottom", "nx_glyph_tile_top", "nx_glyph_tile_bottom"}) {
            assertTrue(name + " missing in values", light.containsKey(name));
            assertTrue(name + " missing in values-night", dark.containsKey(name));
        }
    }

    @Test
    public void nestedChildSurfacesDoNotReuseTheParentGlassRecipe() throws Exception {
        // A card that contains a list that contains another card is the failure this guards:
        // only the parent owns the gradient, border and rim. Children are flat tone or accent.
        // The night variants are held to the same rule: dark mode is allowed to light a child
        // up, but not to draw a second glass slab inside the first.
        for (String directory : new String[]{"drawable", "drawable-night"}) {
            for (String name : new String[]{"bg_glyph_box", "bg_child_tone", "bg_child_action",
                    "bg_editor_tab_active", "bg_editor_tab_inactive", "bg_segment_track",
                    "bg_segment_item", "bg_bottom_nav_item", "bg_ide_nav_item",
                    "bg_store_chip"}) {
                String path = directory + "/" + name + ".xml";
                if (!exists(path)) continue;
                String drawable = read(path);
                for (String parentOnly : new String[]{"nx_glass_border", "nx_glass_rim",
                        "nx_glass_surface_top", "nx_glass_bloom"}) {
                    assertFalse(directory + "/" + name + " carries parent glass token "
                            + parentOnly, drawable.contains("\"@color/" + parentOnly + "\""));
                }
            }
        }
        // Without this the assertions above would pass on an empty file. The slab's own outline
        // is a token of its now: nx_glass_border also paints 1dp dividers between pieces of
        // content, which have to stay brighter than the whisper an edge of glass needs.
        String panel = read("drawable/bg_panel.xml");
        assertTrue("bg_panel lost its border", panel.contains("\"@color/nx_glass_edge\"")
                || panel.contains("\"@color/nx_glass_border\""));
        assertTrue("bg_panel lost its rim", panel.contains("\"@color/nx_glass_rim\""));
    }

    @Test
    public void glassPanelsNeverPackContentAgainstTheBorder() throws Exception {
        int checked = 0;
        for (File file : listLayouts()) {
            String xml = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            Matcher panel = Pattern.compile("@drawable/bg_panel").matcher(xml);
            while (panel.find()) {
                String tag = xml.substring(xml.lastIndexOf('<', panel.start()),
                        xml.indexOf('>', panel.end()));
                checked++;
                // The rounded corner carves the usable box in on the horizontal axis, so a
                // panel's left/right inset is what stops labels sitting on the border. The
                // vertical axis is exempt: bar panels take their height from 48dp children.
                for (String attribute : new String[]{"android:padding=", "android:paddingStart=",
                        "android:paddingEnd="}) {
                    int at = tag.indexOf(attribute);
                    if (at < 0) continue;
                    assertFalse(file.getName() + " lets content touch the glass border",
                            tag.substring(at + attribute.length())
                                    .startsWith("\"@dimen/nx_spacing_xxs\""));
                }
            }
        }
        assertTrue("No glass panels found to check", checked >= 20);
    }

    @Test
    public void editorToolbarAndTabsSitFlatOnTheEditorSurface() throws Exception {
        String editor = stripComments(read("layout/fragment_code_editor.xml"));
        String toolbar = parentTag(editor, "@+id/editor_tab_strip");
        // The tab row already ends in a full-width hairline. A glass card behind it drew a box
        // around the boxes, which is what made the filename look nested.
        assertFalse("editor toolbar reintroduced a card", toolbar.contains("@drawable/bg_panel"));
        assertFalse("editor toolbar floats inside a margin",
                toolbar.contains("android:layout_margin"));

        String active = read("drawable/bg_editor_tab_active.xml");
        assertFalse("active tab reintroduced a filled box", active.contains("nx_child_fill"));
        assertTrue("active tab lost its accent underline", active.contains("?attr/colorPrimary"));
        assertTrue("active tab underline must sit on the bottom edge",
                active.contains("android:gravity=\"bottom\""));

        // With no plate behind them, the labels carry the selected/unselected distinction on
        // their own, so both tints have to clear the bare editor surface in each theme.
        for (String directory : new String[]{"values", "values-night"}) {
            Map<String, Long> colors = colors(directory);
            long surface = colors.get("editor_palette_background");
            for (String role : new String[]{"nx_on_surface", "nx_on_surface_secondary"}) {
                assertContrast(directory + ": editor tab " + role, colors.get(role), surface);
            }
        }
    }

    @Test
    public void terminalViewportFillsItsContentRegion() throws Exception {
        String terminal = stripComments(read("layout/fragment_terminal.xml"));
        String viewport = tagOf(terminal, "@+id/terminal_view");
        // Termux derives the grid from getWidth(), so side margins cost columns instead of
        // framing the screen: the viewport has to reach both edges.
        assertFalse("terminal viewport is inset from the content region",
                viewport.contains("android:layout_margin"));
        assertFalse("terminal toolbar reintroduced a card",
                parentTag(terminal, "@+id/terminal_back_action").contains("@drawable/bg_panel"));
        assertTrue("terminal viewport lost its own background",
                viewport.contains("@color/terminal_palette_background"));
        for (String directory : new String[]{"values", "values-night"}) {
            long background = colors(directory).get("terminal_palette_background");
            assertTrue(directory + ": terminal background must stay opaque",
                    (background >>> 24) == 255);
        }
    }

    @Test
    public void editorSyntaxAndGutterHaveReadableContrast() throws Exception {
        for (String directory : new String[]{"values", "values-night"}) {
            Map<String, Long> colors = colors(directory);
            long background = colors.get("editor_palette_background");
            for (String role : new String[]{"foreground", "line_number", "keyword", "string",
                    "comment", "number", "tag", "type"}) {
                assertContrast(directory + ": editor " + role,
                        colors.get("editor_palette_" + role), background);
            }
            assertTrue("Dense editor surface must stay opaque",
                    (background >>> 24) == 255);
        }
    }

    @Test
    public void everyAccentSupportsReadableButtonTextInBothThemes() throws Exception {
        for (String directory : new String[]{"values", "values-night"}) {
            Map<String, Long> colors = colors(directory);
            for (String accent : new String[]{"blue", "teal", "green", "indigo", "orange"}) {
                assertContrast(directory + ": " + accent + " button",
                        colors.get("nx_on_accent"), colors.get("nx_accent_" + accent));
            }
        }
    }

    @Test
    public void captionsAndNavigationLabelsAreAtLeastTwelveSp() throws Exception {
        String typography = read("values/typography.xml");
        for (String name : new String[]{"Caption", "BottomNav", "SettingsSubtitle"}) {
            Matcher style = Pattern.compile("<style name=\"TextAppearance\\.NXCode\\."
                    + name + "\"[^>]*>(.*?)</style>", Pattern.DOTALL).matcher(typography);
            assertTrue(name, style.find());
            Matcher size = Pattern.compile("name=\"android:textSize\">([0-9.]+)sp")
                    .matcher(style.group(1));
            assertTrue(name + " textSize", size.find());
            assertTrue(name + " too small", Double.parseDouble(size.group(1)) >= 12);
        }
    }

    @Test
    public void sharedTouchTargetsAndAttachmentRemovalAreAtLeastFortyEightDp() throws Exception {
        String dimensions = read("values/dimens.xml");
        for (String name : new String[]{"nx_touch_target_min", "ai_chip_close_size"}) {
            Matcher dimension = Pattern.compile("name=\"" + name + "\">([0-9.]+)dp")
                    .matcher(dimensions);
            assertTrue(name, dimension.find());
            assertTrue(name + " touch target", Double.parseDouble(dimension.group(1)) >= 48);
        }
    }

    private static Map<String, Long> colors(String directory) throws Exception {
        Map<String, Long> result = new HashMap<>();
        Matcher matcher = Pattern.compile("<color name=\"([^\"]+)\">#([0-9A-Fa-f]+)</color>")
                .matcher(read(directory + "/colors.xml"));
        while (matcher.find()) {
            long value = Long.parseLong(matcher.group(2), 16);
            if (matcher.group(2).length() == 6) value |= 0xFF000000L;
            result.put(matcher.group(1), value);
        }
        return result;
    }

    private static long composite(long foreground, long background) {
        double alpha = (foreground >>> 24) / 255.0;
        long result = 0xFF000000L;
        for (int shift : new int[]{16, 8, 0}) {
            long channel = Math.round(((foreground >> shift) & 255) * alpha
                    + ((background >> shift) & 255) * (1 - alpha));
            result |= channel << shift;
        }
        return result;
    }

    private static void assertContrast(String label, long foreground, long background) {
        double a = luminance(foreground);
        double b = luminance(background);
        double ratio = (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
        assertTrue(label + " contrast " + ratio + " < 4.5", ratio >= 4.5);
    }

    private static double luminance(long color) {
        double[] linear = new double[3];
        int i = 0;
        for (int shift : new int[]{16, 8, 0}) {
            double channel = ((color >> shift) & 255) / 255.0;
            linear[i++] = channel <= 0.04045 ? channel / 12.92
                    : Math.pow((channel + 0.055) / 1.055, 2.4);
        }
        return linear[0] * 0.2126 + linear[1] * 0.7152 + linear[2] * 0.0722;
    }

    private static String read(String path) throws Exception {
        File file = resFile(path);
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static boolean exists(String path) {
        return resFile(path).isFile();
    }

    private static File resFile(String path) {
        File file = new File("src/main/res", path);
        if (!file.isFile()) file = new File("app/src/main/res", path);
        return file;
    }

    private static File[] listLayouts() {
        File directory = new File("src/main/res/layout");
        if (!directory.isDirectory()) directory = new File("app/src/main/res/layout");
        return directory.listFiles();
    }

    /** Layout comments explain the design, so they must not be read as element attributes. */
    private static String stripComments(String xml) {
        return xml.replaceAll("(?s)<!--.*?-->", "");
    }

    /** The opening tag of the element that declares {@code id}. */
    private static String tagOf(String xml, String id) {
        int at = xml.indexOf(id);
        assertTrue("no element declares " + id, at >= 0);
        int start = xml.lastIndexOf('<', at);
        return xml.substring(start, xml.indexOf('>', start) + 1);
    }

    /** The opening tag immediately before {@code id}'s element — its parent in the layout. */
    private static String parentTag(String xml, String id) {
        int childStart = xml.lastIndexOf('<', xml.indexOf(id));
        assertTrue("nothing precedes " + id, childStart > 0);
        int start = xml.lastIndexOf('<', childStart - 1);
        return xml.substring(start, xml.indexOf('>', start) + 1);
    }
}
