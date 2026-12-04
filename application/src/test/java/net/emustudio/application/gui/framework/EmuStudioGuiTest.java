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
import net.emustudio.application.gui.actions.AboutAction;
import net.emustudio.application.gui.components.FadingBorder;
import net.emustudio.application.gui.components.ToolbarButton;
import net.emustudio.application.gui.components.ToolbarToggleButton;
import net.emustudio.application.settings.AppSettings;
import net.miginfocom.swing.MigLayout;
import org.junit.After;
import org.junit.Test;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.image.BufferedImage;
import java.awt.image.MultiResolutionImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.concurrent.atomic.AtomicInteger;

import static net.emustudio.application.gui.framework.EmuStudioGui.FONT_COMMON;
import static net.emustudio.application.gui.framework.EmuStudioGui.FONT_MONOSPACED;
import static org.junit.Assert.*;
import static org.junit.Assert.assertSame;

public class EmuStudioGuiTest {
    private final String originalLookAndFeel = UIManager.getLookAndFeel().getClass().getName();

    @After
    public void restoreLookAndFeel() throws Exception {
        UIManager.setLookAndFeel(originalLookAndFeel);
        UIManager.put(EmuStudioGui.customKey("/net/emustudio/application/gui/icons/run.png"), null);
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

    @Test
    public void bundledIconsKeepTheirSizeAndArtworkAcrossThemes() throws Exception {
        for (String theme : new String[]{UIManager.getCrossPlatformLookAndFeelClassName(),
                "javax.swing.plaf.nimbus.NimbusLookAndFeel"}) {
            UIManager.setLookAndFeel(theme);
            for (String resource : bundledIcons()) {
                Icon icon = EmuStudioGui.loadIcon(resource);
                assertNotNull(resource, icon);
                assertEquals(resource, 22, icon.getIconWidth());
                assertEquals(resource, 22, icon.getIconHeight());
            }
            assertNotSame(UIManager.getIcon("Tree.openIcon"), EmuStudioGui.loadIcon("/net/emustudio/application/gui/icons/open-file.png"));
            assertNotSame(UIManager.getIcon("InternalFrame.closeIcon"), EmuStudioGui.loadIcon("/net/emustudio/application/gui/icons/remove.png"));
        }
    }

    @Test
    public void bundledIconsUseHighResolutionArtworkWithoutChangingLayoutSize() throws Exception {
        for (String resource : bundledIcons()) {
            ImageIcon icon = (ImageIcon) EmuStudioGui.loadIcon(resource);
            assertNotNull(resource, icon);
            assertEquals(resource, 22, icon.getIconWidth());
            assertEquals(resource, 22, icon.getIconHeight());
            assertTrue(resource, icon.getImage() instanceof MultiResolutionImage);
            MultiResolutionImage image = (MultiResolutionImage) icon.getImage();
            for (double scale : new double[]{1.25, 1.5, 2}) {
                Image variant = image.getResolutionVariant(22 * scale, 22 * scale);
                assertEquals(resource, 44, variant.getWidth(null));
                assertEquals(resource, 44, variant.getHeight(null));
            }
        }
    }

    @Test
    public void customIconCanBeOverriddenThroughUiManager() {
        Icon override = new ImageIcon(new byte[]{0});
        UIManager.put(EmuStudioGui.customKey("/net/emustudio/application/gui/icons/run.png"), override);
        assertSame(override, EmuStudioGui.loadIcon("/net/emustudio/application/gui/icons/run.png"));
        assertNotNull(EmuStudioGui.loadIcon("/net/emustudio/application/gui/icons/open-file.png"));
    }

    @Test
    public void createLogoJLabelUsesExpectedStyling() {
        JLabel label = new EmuStudioGui().createLogoJLabel();

        assertEquals(Color.WHITE, label.getBackground());
        assertTrue(label.getBorder() instanceof FadingBorder);
        assertFalse(label.isOpaque());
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
            assertEquals(2, UIManager.getInt("Component.focusWidth"));
            assertEquals("filled", UIManager.get("CheckBox.icon.style"));
            assertEquals("filled", UIManager.get("RadioButton.icon.style"));
            assertTrue(UIManager.getBoolean("Button.default.boldText"));
            assertNotEquals(UIManager.getColor("Button.background"), UIManager.getColor("Button.default.background"));
            assertEquals(Boolean.TRUE, UIManager.get("Button.opaque"));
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
    public void setThemeUpdatesCurrentThemeForVisibleWindows() {
        JFrame frame = new JFrame("theme");
        frame.add(new JButton("Button"));
        frame.pack();

        AppSettings settings = new AppSettings(Config.inMemory(), false);
        settings.set(AppSettings.KEY_THEME, AppSettings.Theme.DARK.name());

        EmuStudioGui gui = new EmuStudioGui();
        try {
            gui.setTheme(settings);
        } finally {
            frame.dispose();
        }

        assertEquals(AppSettings.Theme.DARK, gui.getCurrentTheme());
    }

    @Test
    public void aboutMenuIconFollowsThemeChanges() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            EmuStudioGui gui = new EmuStudioGui();
            AppSettings settings = new AppSettings(Config.inMemory(), false);
            Icon icon = new JMenuItem(new AboutAction(frame, gui)).getIcon();
            try {
                for (AppSettings.Theme theme : AppSettings.Theme.values()) {
                    settings.set(AppSettings.KEY_THEME, theme.name());
                    gui.setTheme(settings);
                    BufferedImage image = new BufferedImage(icon.getIconWidth(), icon.getIconHeight(),
                            BufferedImage.TYPE_INT_ARGB);
                    Graphics2D graphics = image.createGraphics();
                    try {
                        icon.paintIcon(frame, graphics, 0, 0);
                    } finally {
                        graphics.dispose();
                    }
                    int[] pixels = image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
                    boolean yellow = Arrays.stream(pixels).anyMatch(pixel -> (pixel >>> 24) != 0
                            && (pixel & 0xFFFFFF) == 0xFFD700);
                    assertEquals(theme == AppSettings.Theme.DARK, yellow);
                    assertTrue(Arrays.stream(pixels).anyMatch(pixel -> pixel == 0xFFFFFFFF));
                    if (theme == AppSettings.Theme.LIGHT) {
                        assertTrue(Arrays.stream(pixels).anyMatch(pixel -> (pixel >>> 24) != 0
                                && (pixel & 0xFFFFFF) == 0));
                    }
                }
            } finally {
                frame.dispose();
            }
        });
    }


    @Test
    public void toolbarFactoriesCreateConfiguredButtonsAndToggleButtons() {
        EmuStudioGui gui = new EmuStudioGui();
        AtomicInteger actionCount = new AtomicInteger();
        AtomicInteger itemCount = new AtomicInteger();

        JButton consumerButton = gui.toolbarButton(e -> actionCount.incrementAndGet(), "/net/emustudio/application/gui/icons/save.png", "Save");
        Action action = new AbstractAction("Run") {
            @Override
            public void actionPerformed(ActionEvent e) {
                actionCount.incrementAndGet();
            }
        };
        JButton actionButton = gui.toolbarButton(action, "/net/emustudio/application/gui/icons/run.png", "Run");
        JToggleButton toggleButton = gui.toolbarToggleButton(
                e -> actionCount.incrementAndGet(),
                e -> itemCount.incrementAndGet(),
                "/net/emustudio/application/gui/icons/grid.png",
                "Grid"
        );
        JToggleButton simpleToggle = gui.toolbarToggleButton(e -> actionCount.incrementAndGet(), "/net/emustudio/application/gui/icons/grid.png", "Simple");

        assertTrue(consumerButton instanceof ToolbarButton);
        assertEquals("Save", consumerButton.getToolTipText());
        assertTrue(actionButton instanceof ToolbarButton);
        assertEquals("Run", actionButton.getToolTipText());
        assertTrue(toggleButton instanceof ToolbarToggleButton);
        assertEquals("Grid", toggleButton.getToolTipText());
        assertTrue(simpleToggle instanceof ToolbarToggleButton);
        assertEquals("Simple", simpleToggle.getToolTipText());

        consumerButton.doClick();
        actionButton.doClick();
        toggleButton.doClick();
        simpleToggle.doClick();

        assertEquals(4, actionCount.get());
        assertEquals(1, itemCount.get());
        assertTrue(toggleButton.isSelected());
        assertTrue(simpleToggle.isSelected());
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
    public void labelsButtonsAndTextFactoriesApplyExpectedStyling() {
        EmuStudioGui gui = new EmuStudioGui();
        JLabel plain = gui.label("plain");
        JLabel bold = gui.labelBold("bold");
        JLabel title = gui.labelTitle("title");
        JButton primary = gui.buttonMakePrimary(new JButton("Primary"));
        JButton simpleButton = gui.button("Push");
        JTextField sizedField = gui.textField("custom", 8);
        JTextArea textArea = gui.textAreaReadOnly(20, 3);

        assertEquals("plain", plain.getText());
        assertEquals(Font.BOLD, bold.getFont().getStyle());
        assertEquals(Font.BOLD, title.getFont().getStyle());
        assertTrue(title.getFont().getSize() > plain.getFont().getSize());
        assertEquals(Font.BOLD, primary.getFont().getStyle());
        assertEquals("Push", simpleButton.getText());
        assertEquals(8, sizedField.getColumns());
        assertFalse(textArea.isEditable());
        assertEquals(20, textArea.getRows());
        assertEquals(3, textArea.getColumns());
    }

    @Test
    public void containerFactoriesAndStylingHelpersReturnConfiguredComponents() {
        EmuStudioGui gui = new EmuStudioGui();
        JTable table = new JTable(2, 2);
        JLabel left = new JLabel("left");
        JLabel right = new JLabel("right");
        JLabel top = new JLabel("top");
        JLabel bottom = new JLabel("bottom");

        JToolBar toolBar = gui.toolBar();
        JSplitPane leftRight = gui.splitPane(JSplitPane.HORIZONTAL_SPLIT, left, right, 0.25);
        JSplitPane topBottom = gui.splitPane(JSplitPane.VERTICAL_SPLIT, top, bottom, 0.75);
        JScrollPane scrollPane = gui.scrollPane(new JTextArea("scroll"));
        JPanel customPanel = gui.panel("fill", "[grow]", "[]");
        JPanel section = gui.section("Section", "fill", "[grow]", "[]");

        gui.styleTable(table);
        assertTrue(table.getRowHeight() >= 22 + 4);

        assertFalse(toolBar.isFloatable());
        assertTrue(toolBar.isRollover());
        assertFalse(toolBar.isBorderPainted());
        assertTrue(leftRight.isOneTouchExpandable());
        assertTrue(leftRight.isContinuousLayout());
        assertEquals(JSplitPane.HORIZONTAL_SPLIT, leftRight.getOrientation());
        assertEquals(0.25, leftRight.getResizeWeight(), 0.0);
        assertSame(left, leftRight.getLeftComponent());
        assertSame(right, leftRight.getRightComponent());
        assertEquals(JSplitPane.VERTICAL_SPLIT, topBottom.getOrientation());
        assertSame(top, topBottom.getTopComponent());
        assertSame(bottom, topBottom.getBottomComponent());
        assertEquals(0.75, topBottom.getResizeWeight(), 0.0);
        assertTrue(scrollPane.getBorder() instanceof EmptyBorder);
        assertTrue(customPanel.getLayout() instanceof MigLayout);
        assertTrue(section.getBorder() instanceof TitledBorder);
        assertEquals("Section", ((TitledBorder) section.getBorder()).getTitle());
        assertFalse(table.getShowHorizontalLines());
        assertFalse(table.getShowVerticalLines());
        assertEquals(new Dimension(0, 0), table.getIntercellSpacing());
    }
}
