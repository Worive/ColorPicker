package com.worive.colorpicker.client.gui;

import java.io.File;

import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;

import com.worive.colorpicker.client.color.BlockColors;
import com.worive.colorpicker.client.color.TexturePattern;

public final class PickerSettings {

    private static final TexturePattern[] PATTERN_STEPS = TexturePattern.values();
    private static final Tolerance[] TOLERANCE_STEPS = Tolerance.values();
    private static final PatternTolerance[] PATTERN_TOLERANCE_STEPS = PatternTolerance.values();
    static final int PATTERN_STEP_COUNT = PATTERN_STEPS.length;
    static final int TOLERANCE_STEP_COUNT = TOLERANCE_STEPS.length;
    static final int PATTERN_TOLERANCE_STEP_COUNT = PATTERN_TOLERANCE_STEPS.length;

    private final Configuration config;
    private final Property matchTolerance;
    private final Property patternToleranceProperty;
    private final Property enabledFilters;
    private final Property pickerTextureTypeProperty;
    private final boolean indexOnWorldJoin;
    private Tolerance tolerance;
    private PatternTolerance patternTolerance;
    private TexturePattern pickerTextureType;
    private int filters;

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
                + "No tile entities (16), Low contrast (32), and No falling (64). "
                + "For Texture type, add 128 for Smooth, 256 for Patterned, or 512 for Outlined.");
        filters = enabledFilters.getInt(0) & BlockColors.ALL_FILTERS;
        if (Integer.bitCount(filters & TexturePattern.FILTERS) > 1) {
            filters &= ~TexturePattern.FILTERS;
            enabledFilters.set(filters);
        }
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
            Tolerance.STANDARD.name(),
            "Maximum Oklab distance for ColorPicker matches. EXACT: 0, CLOSE: 0.05, STANDARD: 0.10, WIDE: 0.20, ANY: unlimited.");
        try {
            tolerance = Tolerance.valueOf(matchTolerance.getString());
        } catch (IllegalArgumentException invalid) {
            tolerance = Tolerance.STANDARD;
            matchTolerance.set(tolerance.name());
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
        return filters;
    }

    public boolean indexOnWorldJoin() {
        return indexOnWorldJoin;
    }

    int pickerFilters() {
        return (filters & ~TexturePattern.FILTERS) | pickerTextureType.bit;
    }

    TexturePattern pickerTextureType() {
        return pickerTextureType;
    }

    Tolerance tolerance() {
        return tolerance;
    }

    PatternTolerance patternTolerance() {
        return patternTolerance;
    }

    void toggleFilter(int filter) {
        saveFilters(filters ^ filter);
    }

    TexturePattern pattern() {
        return TexturePattern.fromFilters(filters);
    }

    void setPatternStep(int step) {
        int selected = (filters & ~TexturePattern.FILTERS) | PATTERN_STEPS[step].bit;
        if (selected != filters) {
            saveFilters(selected);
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

    private void saveFilters(int selected) {
        filters = selected;
        enabledFilters.set(filters);
        config.save();
    }

    void setToleranceStep(int step) {
        Tolerance preset = TOLERANCE_STEPS[step];
        if (tolerance == preset) {
            return;
        }
        tolerance = preset;
        matchTolerance.set(tolerance.name());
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

    enum Tolerance {

        ANY("Any", Double.POSITIVE_INFINITY),
        WIDE("Wide", 0.20),
        STANDARD("Standard", 0.10),
        CLOSE("Close", 0.05),
        EXACT("Strict", 0);

        final String label;
        final double distanceSquared;

        Tolerance(String label, double distance) {
            this.label = label;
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
