package com.worive.colorpicker.client.gui;

import java.io.File;

import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;

import com.worive.colorpicker.client.color.BlockColors;
import com.worive.colorpicker.client.color.TexturePattern;

public final class PickerSettings {

    private static final TexturePattern[] PATTERN_STEPS = TexturePattern.values();
    private static final ColorTolerance[] COLOR_TOLERANCE_STEPS = ColorTolerance.values();
    private static final PatternTolerance[] PATTERN_TOLERANCE_STEPS = PatternTolerance.values();
    static final int COLOR_TOLERANCE_STEP_COUNT = COLOR_TOLERANCE_STEPS.length;
    static final int PATTERN_TOLERANCE_STEP_COUNT = PATTERN_TOLERANCE_STEPS.length;

    private final Configuration config;
    private final Property matchTolerance;
    private final Property patternToleranceProperty;
    private final Property enabledFilters, excludedFilters;
    private final Property pickerTextureTypeProperty;
    private final boolean indexOnWorldJoin;
    private ColorTolerance colorTolerance;
    private PatternTolerance patternTolerance;
    private TexturePattern pickerTextureType;
    private int filters, excluded;

    /** Loads preferences from the game's config directory, including installs using the original filename. */
    public PickerSettings(File gameDirectory) {
        config = new Configuration(configFile(gameDirectory));
        indexOnWorldJoin = config.getBoolean(
            "indexOnWorldJoin",
            Configuration.CATEGORY_GENERAL,
            true,
            "Warm up color matches in the background after the world has loaded. "
                + "Set to false to start scanning when you open either tool.");
        enabledFilters = config.get(
            Configuration.CATEGORY_GENERAL,
            "enabledFilters",
            0,
            "Enabled filters. Add the values for Full cubes (1), Collidable (2), Opaque (4), One texture (8), "
                + "No tile entities (16), Low contrast (32), No falling (64), and Has recipe (1024). "
                + "For Texture type, add 128 for Smooth, 256 for Patterned, or 512 for Outlined.");
        filters = enabledFilters.getInt(0) & BlockColors.ALL_FILTERS;
        if (Integer.bitCount(filters & TexturePattern.FILTERS) > 1) {
            filters &= ~TexturePattern.FILTERS;
            enabledFilters.set(filters);
        }
        excludedFilters = config.get(
            Configuration.CATEGORY_GENERAL,
            "excludedFilters",
            0,
            "Excluded block properties. Uses the same values as enabledFilters, except for Texture type.");
        excluded = excludedFilters.getInt(0) & BlockColors.BLOCK_FILTERS & ~filters;
        String category = Configuration.CATEGORY_GENERAL;
        Property legacyMatchSample = config.getCategory(category)
            .get("matchSamplePattern");
        boolean migrateMatchSample = !config.hasKey(category, "patternTolerance") && legacyMatchSample != null
            && legacyMatchSample.getBoolean(false);
        PatternTolerance initialPatternTolerance = migrateMatchSample ? PatternTolerance.ROUGH : PatternTolerance.ANY;
        TexturePattern initialTextureType = migrateMatchSample ? TexturePattern.ANY : pattern();
        pickerTextureTypeProperty = config.get(
            category,
            "pickerTextureType",
            initialTextureType.name(),
            "Texture type filter for ColorPicker. ANY, SMOOTH, PATTERNED, or OUTLINED.");
        try {
            pickerTextureType = TexturePattern.valueOf(pickerTextureTypeProperty.getString());
        } catch (IllegalArgumentException invalid) {
            pickerTextureType = initialTextureType;
            pickerTextureTypeProperty.set(initialTextureType.name());
        }
        patternToleranceProperty = config.get(
            category,
            "patternTolerance",
            initialPatternTolerance.name(),
            "How closely ColorPicker matches the sampled block's texture layout. ANY, ROUGH, CLOSE, or EXACT.");
        try {
            patternTolerance = PatternTolerance.valueOf(patternToleranceProperty.getString());
        } catch (IllegalArgumentException invalid) {
            patternTolerance = PatternTolerance.ANY;
            patternToleranceProperty.set(patternTolerance.name());
        }
        matchTolerance = config.get(
            Configuration.CATEGORY_GENERAL,
            "matchTolerance",
            Integer.toString(ColorTolerance.STANDARD.percentage),
            "Color match presets: 0 (Any), 80 (Wide), 85 (Relaxed), 90 (Standard), 95 (Close), "
                + "98 (Very close), 100 (Exact).");
        String savedTolerance = matchTolerance.getString();
        colorTolerance = readColorTolerance(matchTolerance.getInt(-1), savedTolerance);
        String percentage = Integer.toString(colorTolerance.percentage);
        if (!percentage.equals(savedTolerance)) {
            matchTolerance.set(percentage);
        }
        if (config.hasChanged()) {
            config.save();
        }
    }

    private static File configFile(File gameDirectory) {
        File config = new File(gameDirectory, "config/colorpicker.cfg");
        File legacyConfig = new File(gameDirectory, "config/colourpicker.cfg");
        return !config.exists() && legacyConfig.isFile() ? legacyConfig : config;
    }

    int filters() {
        return BlockColors.withExclusions(filters, excluded);
    }

    public boolean indexOnWorldJoin() {
        return indexOnWorldJoin;
    }

    int pickerFilters() {
        return BlockColors.withExclusions((filters & ~TexturePattern.FILTERS) | pickerTextureType.bit, excluded);
    }

    TexturePattern pickerTextureType() {
        return pickerTextureType;
    }

    ColorTolerance colorTolerance() {
        return colorTolerance;
    }

    PatternTolerance patternTolerance() {
        return patternTolerance;
    }

    FilterMode filterMode(int bit) {
        return (filters & bit) != 0 ? FilterMode.ONLY : (excluded & bit) != 0 ? FilterMode.EXCLUDE : FilterMode.ANY;
    }

    int activeFilterCount() {
        return Integer.bitCount((filters | excluded) & BlockColors.BLOCK_FILTERS);
    }

    void setFilterMode(int bit, FilterMode mode) {
        int required = mode == FilterMode.ONLY ? filters | bit : filters & ~bit;
        int rejected = mode == FilterMode.EXCLUDE ? excluded | bit : excluded & ~bit;
        saveFilters(required, rejected);
    }

    void clearBlockFilters() {
        saveFilters(filters & TexturePattern.FILTERS, 0);
    }

    TexturePattern pattern() {
        return TexturePattern.fromFilters(filters);
    }

    void setPatternStep(int step) {
        int selected = (filters & ~TexturePattern.FILTERS) | PATTERN_STEPS[step].bit;
        if (selected != filters) {
            saveFilters(selected, excluded);
        }
    }

    void setPickerTextureTypeStep(int step) {
        TexturePattern selected = PATTERN_STEPS[step];
        if (selected != pickerTextureType) {
            pickerTextureType = selected;
            pickerTextureTypeProperty.set(selected.name());
            config.save();
        }
    }

    private void saveFilters(int required, int rejected) {
        if (filters == required && excluded == rejected) {
            return;
        }
        filters = required;
        excluded = rejected;
        enabledFilters.set(filters);
        excludedFilters.set(excluded);
        config.save();
    }

    enum FilterMode {

        ANY("Any"),
        ONLY("Only"),
        EXCLUDE("Exclude");

        final String label;

        FilterMode(String label) {
            this.label = label;
        }

        FilterMode inverted() {
            return this == ONLY ? EXCLUDE : this == EXCLUDE ? ONLY : ANY;
        }
    }

    void setColorToleranceStep(int step) {
        ColorTolerance preset = COLOR_TOLERANCE_STEPS[step];
        if (colorTolerance == preset) {
            return;
        }
        colorTolerance = preset;
        matchTolerance.set(Integer.toString(preset.percentage));
        config.save();
    }

    void setPatternToleranceStep(int step) {
        PatternTolerance preset = PATTERN_TOLERANCE_STEPS[step];
        if (patternTolerance == preset) {
            return;
        }
        patternTolerance = preset;
        patternToleranceProperty.set(preset.name());
        config.save();
    }

    private static ColorTolerance readColorTolerance(int percentage, String value) {
        if (percentage >= 0 && percentage <= 100) {
            ColorTolerance nearest = ColorTolerance.ANY;
            for (ColorTolerance preset : COLOR_TOLERANCE_STEPS) {
                if (Math.abs(preset.percentage - percentage) < Math.abs(nearest.percentage - percentage)) {
                    nearest = preset;
                }
            }
            return nearest;
        }
        try {
            return ColorTolerance.valueOf(value);
        } catch (IllegalArgumentException invalid) {
            return ColorTolerance.STANDARD;
        }
    }

    enum ColorTolerance {

        ANY("Any", 0),
        WIDE("Wide", 80),
        RELAXED("Relaxed", 85),
        STANDARD("Standard", 90),
        CLOSE("Close", 95),
        VERY_CLOSE("Very close", 98),
        EXACT("Exact", 100);

        final String label;
        final int percentage;
        final double distanceSquared;

        ColorTolerance(String label, int percentage) {
            this.label = label;
            this.percentage = percentage;
            double distance = percentage == 0 ? Double.POSITIVE_INFINITY : (100 - percentage) / 100.0;
            distanceSquared = distance * distance;
        }
    }

    enum PatternTolerance {

        ANY("Any", Double.POSITIVE_INFINITY),
        ROUGH("Rough", 0.30),
        CLOSE("Close", 0.10),
        // Normalizing the same detected layout can round edge strengths slightly differently.
        EXACT("Exact", 1e-12);

        final String label;
        final double maxDistance;

        PatternTolerance(String label, double maxDistance) {
            this.label = label;
            this.maxDistance = maxDistance;
        }
    }
}
