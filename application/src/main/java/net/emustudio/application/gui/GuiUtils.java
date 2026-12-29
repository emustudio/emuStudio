/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.util.FontUtils;
import com.formdev.flatlaf.util.SystemInfo;
import net.emustudio.application.settings.AppSettings;

import javax.swing.*;
import java.awt.*;
import java.net.URL;
import java.util.List;
import java.util.Objects;

/**
 * Theme and pictures of the application.
 */
public final class GuiUtils {

    static {
        // FlatLaf.properties next to this class
        FlatLaf.registerCustomDefaultsSource(GuiUtils.class.getPackageName(), GuiUtils.class.getClassLoader());
    }

    private GuiUtils() {
    }

    /**
     * Sets the look and feel. Call it before any component is created.
     */
    public static void setupLookAndFeel(AppSettings settings) {
        // XRender can stall repainting on ARM Linux under XWayland. Java reads the property when AWT starts.
        if ("Linux".equals(System.getProperty("os.name")) && "aarch64".equals(System.getProperty("os.arch"))
                && System.getenv("WAYLAND_DISPLAY") != null && System.getProperty("sun.java2d.xrender") == null) {
            System.setProperty("sun.java2d.xrender", "false");
        }
        if (SystemInfo.isLinux && FlatLaf.getPreferredFontFamily() == null) {
            useBundledFonts();
        }
        if (settings.getTheme() == AppSettings.Theme.DARK) {
            FlatDarkLaf.setup();
        } else {
            FlatLightLaf.setup();
        }
    }

    /**
     * Saves the theme and shows it in all open windows. Call it on the Swing thread.
     */
    public static void changeTheme(AppSettings settings, AppSettings.Theme theme) {
        settings.setTheme(theme);
        setupLookAndFeel(settings);
        FlatLaf.updateUI();
    }

    /**
     * Returns the font of code, addresses and values.
     *
     * @param style style, e.g. {@link Font#BOLD}
     * @param size  size in points
     * @return font with characters of the same width
     */
    public static Font monospaced(int style, int size) {
        Font font = UIManager.getFont("monospaced.font");
        return (font == null) ? new Font(Font.MONOSPACED, style, size) : font.deriveFont(style, size);
    }

    /**
     * Linux distributions have different fonts, or none. Other systems have good fonts of their own.
     */
    private static void useBundledFonts() {
        // JDK 11 needs the toolkit before a font is registered
        Toolkit.getDefaultToolkit();
        for (String file : List.of("LiberationSans-Regular.ttf", "LiberationSans-Bold.ttf", "LiberationMono-Regular.ttf")) {
            FontUtils.installFont(Objects.requireNonNull(GuiUtils.class.getResource(file), file));
        }
        FlatLaf.setPreferredFontFamily("Liberation Sans");
        FlatLaf.setPreferredMonospacedFontFamily("Liberation Mono");
    }

    /**
     * Finds a picture.
     *
     * @param name file name of the picture
     * @return picture
     */
    public static URL icon(String name) {
        return Objects.requireNonNull(GuiUtils.class.getResource("icons/" + name), name);
    }

    /**
     * Finds a picture for title bars of windows. The theme of the application does not change them, so the picture
     * depends on the system.
     *
     * @return picture
     */
    public static URL windowIcon() {
        return icon(System.getProperty("os.name", "").startsWith("Windows") ? "favicon.png" : "favicon-dark.png");
    }
}
