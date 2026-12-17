/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.framework;

import com.electronwill.nightconfig.core.Config;
import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.ui.FlatArrowButton;
import com.formdev.flatlaf.ui.FlatSplitPaneUI;
import com.formdev.flatlaf.util.SystemInfo;
import com.formdev.flatlaf.util.UIScale;
import net.emustudio.application.settings.AppSettings;
import org.junit.After;
import org.junit.Test;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.awt.image.MultiResolutionImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static net.emustudio.application.gui.framework.EmuStudioGui.FONT_COMMON;
import static net.emustudio.application.gui.framework.EmuStudioGui.FONT_MONOSPACED;
import static org.junit.Assert.*;

public class EmuStudioGuiTest {
    private final String originalLookAndFeel = UIManager.getLookAndFeel().getClass().getName();

    @After
    public void restoreLookAndFeel() throws Exception {
        UIManager.setLookAndFeel(originalLookAndFeel);
        UIManager.put(EmuStudioGui.customKey("/net/emustudio/application/gui/icons/run.png"), null);
    }

    @Test
    public void bundledIconsKeepToolbarSizeAndHighResolutionArtworkAcrossThemes() throws Exception {
        for (String theme : new String[]{UIManager.getCrossPlatformLookAndFeelClassName(),
                "javax.swing.plaf.nimbus.NimbusLookAndFeel"}) {
            UIManager.setLookAndFeel(theme);

            for (String resource : bundledIcons()) {
                ImageIcon icon = (ImageIcon) EmuStudioGui.loadIcon(resource);

                assertNotNull(resource, icon);
                assertEquals(resource, new Dimension(22, 22), new Dimension(icon.getIconWidth(), icon.getIconHeight()));
                MultiResolutionImage image = (MultiResolutionImage) icon.getImage();
                for (double scale : new double[]{1.25, 1.5, 2}) {
                    Image variant = image.getResolutionVariant(22 * scale, 22 * scale);
                    assertEquals(resource, 44, variant.getWidth(null));
                    assertEquals(resource, 44, variant.getHeight(null));
                }
            }
            assertNotSame(UIManager.getIcon("Tree.openIcon"), EmuStudioGui.loadIcon("/net/emustudio/application/gui/icons/open-file.png"));
            assertNotSame(UIManager.getIcon("InternalFrame.closeIcon"), EmuStudioGui.loadIcon("/net/emustudio/application/gui/icons/remove.png"));
        }
    }

    @Test
    public void customIconCanBeOverriddenThroughUiManager() {
        Icon override = new ImageIcon(new byte[]{0});
        UIManager.put(EmuStudioGui.customKey("/net/emustudio/application/gui/icons/run.png"), override);

        Icon icon = EmuStudioGui.loadIcon("/net/emustudio/application/gui/icons/run.png");

        assertSame(override, icon);
    }

    @Test
    public void initializeAppliesThemeAndCustomUiDefaults() {
        for (AppSettings.Theme theme : AppSettings.Theme.values()) {
            AppSettings settings = new AppSettings(Config.inMemory(), false);
            settings.set(AppSettings.KEY_THEME, theme.name());

            EmuStudioGui gui = new EmuStudioGui();
            gui.initialize(settings);

            assertEquals(theme, gui.getCurrentTheme());
            assertEquals(theme == AppSettings.Theme.LIGHT ? FlatLightLaf.class : FlatDarkLaf.class,
                    UIManager.getLookAndFeel().getClass());
            assertEquals("triangle", UIManager.get("Component.arrowType"));
            assertNotEquals(UIManager.getColor("Button.background"), UIManager.getColor("Button.default.background"));
            assertEquals(FONT_COMMON, UIManager.get("Button.font"));
            assertEquals(FONT_MONOSPACED, UIManager.get("TextField.font"));
            assertEquals(SystemInfo.isLinux ? "Liberation Sans" : Font.DIALOG,
                    UIManager.getFont("Menu.font").getFamily());
            assertEquals(SystemInfo.isLinux ? "Liberation Sans" : Font.SANS_SERIF,
                    UIManager.getFont("TabbedPane.font").getFamily());
            assertEquals(SystemInfo.isLinux ? "Liberation Mono" : Font.MONOSPACED,
                    UIManager.getFont("List.font").getFamily());
            assertEquals(UIManager.get("Panel.background"), UIManager.get("TabbedPane.selected"));
        }
    }

    @Test
    public void initializeUsesLightWhenThemeIsMissingOrUnsupported() {
        AppSettings settings = new AppSettings(Config.inMemory(), false);
        EmuStudioGui gui = new EmuStudioGui();

        gui.initialize(settings);

        assertEquals(AppSettings.Theme.LIGHT, gui.getCurrentTheme());
        assertEquals(FlatLightLaf.class, UIManager.getLookAndFeel().getClass());

        settings.set(AppSettings.KEY_THEME, AppSettings.Theme.DARK.name());
        gui.initialize(settings);
        settings.set(AppSettings.KEY_THEME, "unsupported");

        gui.initialize(settings);

        assertEquals(AppSettings.Theme.LIGHT, gui.getCurrentTheme());
        assertEquals(FlatLightLaf.class, UIManager.getLookAndFeel().getClass());
    }

    @Test
    public void splitPaneArrowsFitInBothThemesAfterUpdatingTheUi() {
        AppSettings settings = new AppSettings(Config.inMemory(), false);
        EmuStudioGui gui = new EmuStudioGui();
        gui.initialize(settings);

        JSplitPane horizontal = gui.splitPane(JSplitPane.HORIZONTAL_SPLIT, new JPanel(), new JPanel(), 0.5);
        JSplitPane vertical = gui.splitPane(JSplitPane.VERTICAL_SPLIT, new JPanel(), new JPanel(), 0.5);

        assertSplitPaneArrowsFit(horizontal);
        assertSplitPaneArrowsFit(vertical);

        settings.set(AppSettings.KEY_THEME, AppSettings.Theme.DARK.name());
        gui.initialize(settings);

        horizontal.updateUI();
        vertical.updateUI();

        assertSplitPaneArrowsFit(horizontal);
        assertSplitPaneArrowsFit(vertical);
    }

    private static void assertSplitPaneArrowsFit(JSplitPane splitPane) {
        splitPane.setSize(200, 200);
        splitPane.setDividerLocation(100);
        splitPane.doLayout();
        Container divider = ((FlatSplitPaneUI) splitPane.getUI()).getDivider();
        divider.doLayout();

        assertEquals(2, divider.getComponentCount());
        for (Component component : divider.getComponents()) {
            FlatArrowButton arrow = (FlatArrowButton) component;
            assertEquals(15, arrow.getArrowWidth());
            boolean horizontalSplit = splitPane.getOrientation() == JSplitPane.HORIZONTAL_SPLIT;
            int availableThickness = horizontalSplit ? arrow.getWidth() : arrow.getHeight();
            int availableLength = horizontalSplit ? arrow.getHeight() : arrow.getWidth();
            assertTrue(availableThickness >= UIScale.scale(8f));
            assertTrue(availableLength >= UIScale.scale(15f));
        }
    }

    @Test
    public void toolbarAndSearchControlsKeepTheirStateAcrossThemeChanges() throws Exception {
        EmuStudioGui gui = new EmuStudioGui();
        JButton button = gui.toolbarTextButton(event -> {}, "/net/emustudio/application/gui/icons/find.png", "Follow link");
        button.setToolTipText("Follow the selected link");
        JToggleButton toggle = gui.toolbarToggleButton(event -> {}, "/net/emustudio/application/gui/icons/record.png", "Record instructions");
        toggle.setSelected(true);
        toggle.setEnabled(false);
        EmuStudioGui.toolbarIcon(toggle, "/net/emustudio/application/gui/icons/stop.png");
        JTextField search = gui.searchField("Search annotations", 14, "/net/emustudio/application/gui/icons/find.png");
        search.setText("entry");
        JPanel panel = gui.toolbarPanel();
        gui.toolbarRow(panel, button, toggle, search);

        for (String theme : new String[]{UIManager.getCrossPlatformLookAndFeelClassName(),
                "javax.swing.plaf.nimbus.NimbusLookAndFeel"}) {
            UIManager.setLookAndFeel(theme);
            SwingUtilities.updateComponentTreeUI(panel);

            assertEquals("Follow link", button.getText());
            assertEquals("Follow link", button.getAccessibleContext().getAccessibleName());
            assertEquals("Follow the selected link", button.getToolTipText());
            assertTrue(button.isFocusable());
            assertTrue(toggle.isFocusable());
            assertTrue(toggle.isSelected());
            assertFalse(toggle.isEnabled());
            assertNotNull(toggle.getIcon());
            assertNotNull(toggle.getDisabledIcon());
            assertEquals("entry", search.getText());
            assertEquals("Search annotations", search.getAccessibleContext().getAccessibleName());
            assertNotNull(search.getClientProperty("JTextField.leadingIcon"));
        }
    }

    @Test
    public void factoriesApplySharedStyling() {
        EmuStudioGui gui = new EmuStudioGui();

        JLabel plain = gui.label("plain");
        JLabel bold = gui.labelBold("bold");
        JLabel title = gui.labelTitle("title");
        JButton primary = gui.buttonMakePrimary(new JButton("Primary"));
        JTextArea textArea = gui.textAreaReadOnly(20, 3);
        JToolBar toolBar = gui.toolBar();
        JSplitPane splitPane = gui.splitPane(JSplitPane.HORIZONTAL_SPLIT, new JLabel(), new JLabel(), 0.25);
        JScrollPane scrollPane = gui.scrollPane(new JTextArea("scroll"));
        JPanel section = gui.section("Section", "fill", "[grow]", "[]");

        assertEquals(Font.BOLD, bold.getFont().getStyle());
        assertEquals(Font.BOLD, title.getFont().getStyle());
        assertEquals(plain.getFont().getSize() + 2, title.getFont().getSize());
        assertEquals(Font.BOLD, primary.getFont().getStyle());
        assertTrue(primary.isDefaultCapable());
        assertFalse(textArea.isEditable());
        assertFalse(toolBar.isFloatable());
        assertTrue(toolBar.isRollover());
        assertFalse(toolBar.isBorderPainted());
        assertTrue(splitPane.isOneTouchExpandable());
        assertEquals(0.25, splitPane.getResizeWeight(), 0.0);
        assertTrue(scrollPane.getBorder() instanceof EmptyBorder);
        assertEquals("Section", ((TitledBorder) section.getBorder()).getTitle());
    }

    @Test
    public void styledTableRowsFitIconsAndFontsWithoutGrowingOnRepeatedStyling() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            EmuStudioGui gui = new EmuStudioGui();
            JTable small = new JTable(1, 1);
            JTable large = new JTable(2, 2);
            large.setFont(new Font(Font.DIALOG, Font.PLAIN, 24));

            gui.styleTable(small);
            gui.styleTable(large);
            int height = large.getRowHeight();
            gui.styleTable(large);

            assertTrue(small.getRowHeight() >= 22 + 4);
            assertTrue(height >= large.getFontMetrics(large.getFont()).getHeight() + 4);
            assertEquals(height, large.getRowHeight());
            assertFalse(large.getShowHorizontalLines());
            assertFalse(large.getShowVerticalLines());
            assertEquals(new Dimension(0, 0), large.getIntercellSpacing());

            large.setRowHeight(height + 20);

            gui.styleTable(large);

            assertEquals(height + 20, large.getRowHeight());
        });
    }

    private List<String> bundledIcons() throws Exception {
        String prefix = "/net/emustudio/application/gui/icons/";
        Path directory = Path.of(Objects.requireNonNull(getClass().getResource(prefix)).toURI());
        try (Stream<Path> resources = Files.walk(directory)) {
            return resources.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".png"))
                    .filter(path -> !path.getFileName().toString().endsWith("@2x.png"))
                    .filter(path -> !path.getFileName().toString().equals("logo.png"))
                    .map(path -> prefix + directory.relativize(path).toString().replace('\\', '/'))
                    .sorted().collect(Collectors.toList());
        }
    }
}
