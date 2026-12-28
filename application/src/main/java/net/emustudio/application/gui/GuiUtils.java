/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import net.emustudio.application.settings.AppSettings;

import java.net.URL;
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
