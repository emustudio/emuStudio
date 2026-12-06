/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.gui.components.P;
import net.emustudio.application.gui.schema.elements.*;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;

import java.awt.*;
import java.util.List;
import java.util.*;
import java.util.stream.Collectors;

public class Schema {
    public final static int MIN_LEFT_MARGIN = 5;
    public final static int MIN_TOP_MARGIN = 5;
    private static final int RESIZE_NODE_GAP = 12;

    private final List<DeviceElement> deviceElements = new ArrayList<>();
    private final List<ConnectionLine> lines = new ArrayList<>();
    private final ComputerConfig config;
    private final AppSettings appSettings;
    private CompilerElement compilerElement;
    private CpuElement cpuElement;
    private MemoryElement memoryElement;

    public Schema(ComputerConfig config, AppSettings appSettings) throws NumberFormatException {
        this.config = Objects.requireNonNull(config);
        this.appSettings = Objects.requireNonNull(appSettings);

        load();
    }

    /**
     * Determine if point fits to margins.
     *
     * @param x new X location
     * @param y new Y location
     * @return true if the line point can be moved, false otherwise
     */
    private static boolean doesNotFitToMargins(int x, int y) {
        return (x < MIN_LEFT_MARGIN) || (y < MIN_TOP_MARGIN);
    }

    public ComputerConfig getComputerConfig() {
        return config;
    }

    public boolean useSchemaGrid() {
        return appSettings.useSchemaGrid();
    }

    public void setUseSchemaGrid(boolean useSchemaGrid) {
        appSettings.setUseSchemaGrid(useSchemaGrid);
    }

    public int getSchemaGridGap() {
        return appSettings.getSchemaGridGap();
    }

    public void setSchemaGridGap(int gridGap) {
        appSettings.setSchemaGridGap(gridGap);
    }

    public Element setCompilerElement(Point clickPoint, String pluginFile) {
        compilerElement = placeSingleton(clickPoint, pluginFile, CompilerElement::new, compilerElement);
        return compilerElement;
    }

    public Element setCpuElement(Point clickPoint, String pluginFile) {
        cpuElement = placeSingleton(clickPoint, pluginFile, CpuElement::new, cpuElement);
        return cpuElement;
    }

    public Element setMemoryElement(Point clickPoint, String pluginFile) {
        memoryElement = placeSingleton(clickPoint, pluginFile, MemoryElement::new, memoryElement);
        return memoryElement;
    }

    public Element addDeviceElement(Point clickPoint, String pluginFile) {
        DeviceElement element = createElement(clickPoint, pluginFile, DeviceElement::new);
        deviceElements.add(element);
        return element;
    }

    public Element placePlugin(PLUGIN_TYPE type, String pluginFile, Point location) {
        switch (type) {
            case COMPILER: return setCompilerElement(location, pluginFile);
            case CPU: return setCpuElement(location, pluginFile);
            case MEMORY: return setMemoryElement(location, pluginFile);
            case DEVICE: return addDeviceElement(location, pluginFile);
            default: throw new AssertionError(type);
        }
    }

    public Element replacePlugin(Element current, String filename, Point location) {
        PluginConfig previous = current.save();
        Config settings = current.isUnavailable() || current.getPluginFileName().equals(filename)
                ? current.getPluginSettings() : Config.inMemory();
        PluginConfig replacement = PluginConfig.create(current.getPluginId(), current.getPluginType(),
                pluginName(filename), filename, searchGridPoint(location).toSchemaPoint(), settings);
        previous.getSchemaLabel().ifPresent(replacement::setSchemaLabel);
        replacement.setSchemaSize(previous.getSchemaWidth(), previous.getSchemaHeight());
        Element element;
        switch (current.getPluginType()) {
            case COMPILER: element = compilerElement = new CompilerElement(replacement); break;
            case CPU: element = cpuElement = new CpuElement(replacement); break;
            case MEMORY: element = memoryElement = new MemoryElement(replacement); break;
            case DEVICE:
                DeviceElement device = new DeviceElement(replacement);
                deviceElements.set(deviceElements.indexOf(current), device);
                element = device;
                break;
            default: throw new AssertionError(current.getPluginType());
        }
        updateIncidentLines(current, element);
        return element;
    }

    public void removeElement(Element element) {
        removeIncidentLines(element);
        if (element instanceof CompilerElement) {
            compilerElement = null;
        } else if (element instanceof CpuElement) {
            cpuElement = null;
        } else if (element instanceof MemoryElement) {
            memoryElement = null;
        } else if (element instanceof DeviceElement) {
            deviceElements.remove(element);
        }
    }

    public List<Element> getAllElements() {
        List<Element> elements = new ArrayList<>();
        if (cpuElement != null) {
            elements.add(cpuElement);
        }
        if (memoryElement != null) {
            elements.add(memoryElement);
        }
        if (compilerElement != null) {
            elements.add(compilerElement);
        }
        elements.addAll(deviceElements);
        return elements;
    }

    public boolean isConnected(Element e1, Element e2) {
        return lines.stream().anyMatch(l -> l.containsElement(e1) && l.containsElement(e2));
    }

    public boolean allowsLookup(String requester, String provider) {
        return lines.stream().anyMatch(line -> line.allowsLookup(requester, provider));
    }

    public void connectRequirement(Element requester, Element provider) {
        for (ConnectionLine line : lines) {
            if (line.containsElement(requester) && line.containsElement(provider)) {
                if (!line.allowsLookup(requester.getPluginId(), provider.getPluginId())) {
                    line.setBidirectional(true);
                }
                return;
            }
        }
        addConnectionLine(requester, provider, List.of(), false);
    }

    public List<ConnectionLine> getConnectionLines() {
        return Collections.unmodifiableList(lines);
    }

    void measure(Graphics2D graphics) {
        configureText(graphics);
        getAllElements().forEach(element -> element.measure(graphics));
    }

    void draw(Graphics2D graphics, boolean preview, SchemaPalette palette) {
        Graphics2D drawing = (Graphics2D) graphics.create();
        try {
            drawing.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            configureText(drawing);
            lines.forEach(line -> line.draw(drawing, preview, palette));
            getAllElements().forEach(element -> element.draw(drawing, preview, palette));
        } finally {
            drawing.dispose();
        }
    }

    private static void configureText(Graphics2D graphics) {
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
    }

    public void addConnectionLine(Element e1, Element e2, List<P> points, boolean bidirectional) {
        List<P> linePoints = points.stream().map(this::searchGridPoint).collect(Collectors.toList());
        lines.add(new ConnectionLine(e1, e2, linePoints, bidirectional));
    }

    public void removeConnectionLine(ConnectionLine line) {
        lines.remove(line);
    }

    public Element getCrossingElement(Point p) {
        if (p == null) {
            return null;
        }
        for (Element elem : getAllElements()) {
            int eX = elem.getX() - elem.getWidth() / 2;
            int eY = elem.getY() - elem.getHeight() / 2;

            if ((eX <= p.getX()) && (eX + elem.getWidth() >= p.x)
                    && (eY <= p.getY()) && (eY + elem.getHeight() >= p.y)) {
                return elem;
            }
        }
        return null;
    }

    /**
     * Get an element where at least one its border is crossing a point.
     * <p>
     * It is used in the drawing panel.
     *
     * @param borderPoint Point that is checked for pointing at some element's border
     * @return an element if the given point points to its border; null otherwise
     */
    public Element getElementByBorderPoint(Point borderPoint) {
        List<Element> allElements = getAllElements();
        for (Element element : allElements) {
            if (element.borderAt(borderPoint) != null) {
                return element;
            }
        }
        return null;
    }

    public ConnectionLine findCrossingLine(Point p) {
        if (p == null) {
            return null;
        }
        ConnectionLine closest = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (ConnectionLine line : lines) {
            double distance = line.distanceTo(p);
            if (distance < nearest) {
                nearest = distance;
                closest = line;
            }
        }
        return closest;
    }

    /**
     * This method selects all elements and connection lines that crosses or lies inside the selection area.
     * <p>
     * If the area is empty (or null), nothing is done.
     *
     * @param x      X coordinate of the selection start
     * @param y      Y coordinate of the selection start
     * @param width  width of the selection
     * @param height height of the selection
     */
    public void select(int x, int y, int width, int height) {
        Point p1 = new Point(x, y);
        Point p2 = new Point(x + width, y + height);

        for (Element elem : getAllElements()) {
            elem.setSelected(elem.crossesArea(p1, p2));
        }
        lines.forEach(line -> line.setSelected(line.isAreaCrossing(p1, p2)));
    }

    public void selectAll() {
        getAllElements().forEach(elem -> elem.setSelected(true));
        lines.forEach(line -> line.setSelected(true));
    }

    public void deselectAll() {
        getAllElements().forEach(elem -> elem.setSelected(false));
        lines.forEach(line -> line.setSelected(false));
    }

    public void deleteSelected() {
        List<Element> allElements = getAllElements();

        for (int i = allElements.size() - 1; i >= 0; i--) {
            Element elem = allElements.get(i);
            if (elem.isSelected()) {
                removeElement(elem);
            }
        }
        for (int i = lines.size() - 1; i >= 0; i--) {
            ConnectionLine line = lines.get(i);
            if (line.isSelected()) {
                removeConnectionLine(line);
            }
        }
    }

    /**
     * This method moves all selected elements to a new location. The new location is computed as: old + diff (the
     * parameter).
     *
     * @param diffX X difference between the new and old location
     * @param diffY Y difference between the new and old location
     */
    public void moveSelection(int diffX, int diffY) {
        List<Element> allElements = getAllElements();

        // test for movement of all elements and line points first
        for (Element elem : allElements) {
            P movedPoint = searchGridPoint(elem.getX() + diffX, elem.getY() + diffY);
            if (elem.isSelected() && isElementNotMovable(elem, movedPoint)) {
                return;
            }
        }
        if (lines.stream().anyMatch(line -> (line.isSelected() && !allPointMovable(line.getPoints(), diffX, diffY)))) {
            return;
        }

        // actual movement
        allElements.stream()
                .filter(Element::isSelected)
                .forEach(element -> {
                    P movedPoint = searchGridPoint(element.getX() + diffX, element.getY() + diffY);
                    element.move(movedPoint);
                });

        lines.stream()
                .filter(ConnectionLine::isSelected)
                .forEach(line -> line.moveAllPoints(diffX, diffY, this::searchGridPoint));
    }

    public void moveElement(Element element, Point newLocation) {
        P movedPoint = searchGridPoint(newLocation);
        if (!isElementNotMovable(element, movedPoint)) {
            element.move(movedPoint);
        }
    }

    public void pushOverlappingElements(Element resized, Element.Border edge) {
        boolean horizontal = edge == Element.Border.LEFT || edge == Element.Border.RIGHT;
        int direction = edge == Element.Border.LEFT || edge == Element.Border.TOP ? -1 : 1;
        int gridGap = useSchemaGrid() ? getSchemaGridGap() : 0;
        List<Element> elements = getAllElements();
        elements.remove(resized);
        elements.sort(Comparator.comparingInt(element -> pushBounds(element, horizontal, direction).x));

        List<Rectangle> sweptAreas = new ArrayList<>();
        sweptAreas.add(pushBounds(resized, horizontal, direction));
        for (Element element : elements) {
            Rectangle bounds = pushBounds(element, horizontal, direction);
            int newStart = bounds.x;
            for (Rectangle area : sweptAreas) {
                if (area.intersects(bounds)) {
                    newStart = Math.max(newStart, area.x + area.width + RESIZE_NODE_GAP);
                }
            }
            if (newStart == bounds.x) {
                continue;
            }

            int center = (horizontal ? element.getX() : element.getY()) * direction;
            int newCenter = center + newStart - bounds.x;
            if (gridGap > 0) {
                newCenter += Math.floorMod(-newCenter, gridGap);
            }
            element.move(horizontal ? P.of(newCenter * direction, element.getY())
                    : P.of(element.getX(), newCenter * direction));

            // A large drag can push an element past the original position of the next blocker.
            bounds.width += newCenter - center;
            sweptAreas.add(bounds);
        }
    }

    private static Rectangle pushBounds(Element element, boolean horizontal, int direction) {
        Rectangle bounds = element.getRectangle();
        if (!horizontal) {
            bounds.setBounds(bounds.y, bounds.x, bounds.height, bounds.width);
        }
        if (direction < 0) {
            bounds.x = -bounds.x - bounds.width;
        }
        return bounds;
    }

    public void moveLinePoint(ConnectionLine line, P p, Point newLocation) {
        P movedPoint = searchGridPoint(newLocation);
        if (!isPointNotMovable(movedPoint)) {
            line.movePoint(p, movedPoint);
        }
    }

    public P addLinePoint(ConnectionLine line, int beforePoint, Point point) {
        P addedPoint = searchGridPoint(point);
        if (isPointNotMovable(addedPoint)) {
            return null;
        }
        line.addPoint(beforePoint, addedPoint);
        return addedPoint;
    }

    private boolean isElementNotMovable(Element element, P newLocation) {
        return isElementNotMovable(element, newLocation.ix(), newLocation.iy());
    }

    private boolean isElementNotMovable(Element element, int newX, int newY) {
        int eW = element.getWidth() / 2;
        int eH = element.getHeight() / 2;

        Point elementStart = new Point(newX - eW, newY - eH);
        Point elementEnd = new Point(newX + eW, newY + eH);
        if (doesNotFitToMargins(elementStart.x, elementStart.y)) {
            return true;
        }
        if (findCrossingLine(elementStart, elementEnd) != null) {
            return true;
        }

        // Test all points of the line
        for (Element elem : getAllElements()) {
            if (elem == element) {
                continue;
            }
            if (elem.isSelected()) {
                continue;
            }
            int elemW = elem.getWidth() / 2;
            int elemH = elem.getHeight() / 2;

            // test left line
            if (ConnectionLine.isAreaCrossing(new Point(elem.getX() - elemW, elem.getY() - elemH),
                    new Point(elem.getX() - elemW, elem.getY() + elemH), elementStart, elementEnd)) {
                return true;
            }

            // test right line
            if (ConnectionLine.isAreaCrossing(new Point(elem.getX() + elemW, elem.getY() - elemH),
                    new Point(elem.getX() + elemW, elem.getY() + elemH), elementStart, elementEnd)) {
                return true;
            }

            // test top line
            if (ConnectionLine.isAreaCrossing(new Point(elem.getX() - elemW, elem.getY() - elemH),
                    new Point(elem.getX() + elemW, elem.getY() - elemH), elementStart, elementEnd)) {
                return true;
            }

            // test bottom line
            if (ConnectionLine.isAreaCrossing(new Point(elem.getX() - elemW, elem.getY() + elemH),
                    new Point(elem.getX() + elemW, elem.getY() + elemH), elementStart, elementEnd)) {
                return true;
            }
        }
        return false;
    }

    private boolean isPointNotMovable(P newLocation) {
        return isPointNotMovable(newLocation.ix(), newLocation.iy());
    }

    private boolean isPointNotMovable(int newX, int newY) {
        if (doesNotFitToMargins(newX, newY)) {
            return true;
        }
        // Test all points of the line
        for (Element elem : getAllElements()) {
            if (elem.isSelected()) {
                continue;
            }
            Point elementStart = new Point(elem.getX() - elem.getWidth() / 2, elem.getY() - elem.getHeight() / 2);
            Point elementEnd = new Point(elem.getX() + elem.getWidth() / 2, elem.getY() + elem.getHeight() / 2);
            if (ConnectionLine.isAreaCrossingPoint(elementStart, elementEnd, new Point(newX, newY))) {
                return true;
            }
        }
        return false;
    }

    private boolean allPointMovable(List<P> points, int diffX, int diffY) {
        for (P point : points) {
            P movedPoint = searchGridPoint(point.diff(diffX, diffY));
            if (isPointNotMovable(movedPoint)) {
                return false;
            }
        }
        return true;
    }

    public void save() {
        List<PluginConnection> connections = lines.stream()
                .map(ConnectionLine::toPluginConnection)
                .collect(Collectors.toList());
        List<PluginConfig> devices = deviceElements.stream().map(Element::save).collect(Collectors.toList());
        config.setSchema(saveElement(compilerElement), saveElement(cpuElement), saveElement(memoryElement),
                devices, connections);
    }

    /**
     * Remove lines that is connected to specific element.
     *
     * @param e incident element
     */
    private void removeIncidentLines(Element e) {
        for (int i = lines.size() - 1; i >= 0; i--) {
            if (lines.get(i).containsElement(e)) {
                lines.remove(i);
            }
        }
    }

    /**
     * Update all lines connections.
     * <p>
     * This method will replace an element e1 that a line is connected to in at least one point to new element e2.
     *
     * @param e1 old element
     * @param e2 new element
     */
    private void updateIncidentLines(Element e1, Element e2) {
        for (int i = lines.size() - 1; i >= 0; i--) {
            lines.get(i).replaceElement(e1, e2);
        }
    }

    private ConnectionLine findCrossingLine(Point selectionStart, Point selectionEnd) {
        for (ConnectionLine line : lines) {
            if (line.isAreaCrossingPoint(selectionStart, selectionEnd)) {
                return line;
            }
        }
        return null;
    }


    private void load() throws NumberFormatException, NullPointerException {
        compilerElement = null;
        cpuElement = null;
        memoryElement = null;
        deviceElements.clear();
        lines.clear();

        Map<String, Element> elements = new HashMap<>();

        config.getCompiler().ifPresent(c -> {
            compilerElement = new CompilerElement(c);
            elements.put(c.getPluginId(), compilerElement);
        });
        config.getCPU().ifPresent(c -> {
            cpuElement = new CpuElement(c);
            elements.put(c.getPluginId(), cpuElement);
        });
        config.getMemory().ifPresent(c -> {
            memoryElement = new MemoryElement(c);
            elements.put(c.getPluginId(), memoryElement);
        });
        config.getDevices().forEach(c -> {
            DeviceElement device = new DeviceElement(c);
            elements.put(c.getPluginId(), device);
            deviceElements.add(device);
        });

        config.getConnections().forEach(c -> {
            Element from = elements.get(c.getFromPluginId());
            Element to = elements.get(c.getToPluginId());

            if (from != null && to != null) {
                List<P> points = c.getSchemaPoints().stream().map(P::of).collect(Collectors.toList());
                ConnectionLine line = new ConnectionLine(from, to, points, c.isBidirectional());
                lines.add(line);
            }
        });
    }

    public P searchGridPoint(Point old) {
        return searchGridPoint(P.of(old));
    }

    private P searchGridPoint(int oldX, int oldY) {
        return searchGridPoint(P.of(oldX, oldY));
    }

    private P searchGridPoint(P old) {
        boolean useGrid = useSchemaGrid();
        int gridGap = getSchemaGridGap();
        if (!useGrid || gridGap <= 0) {
            return old;
        }
        int dX = (int) Math.round(old.x / (double) gridGap);
        int dY = (int) Math.round(old.y / (double) gridGap);
        return P.of(dX * gridGap, dY * gridGap);
    }

    private <T extends Element> T createElement(Point clickPoint, String pluginFile, ElementFactory<T> factory) {
        return factory.create(searchGridPoint(P.of(clickPoint)), pluginName(pluginFile), pluginFile);
    }

    private static String pluginName(String filename) {
        String base = java.nio.file.Path.of(filename).getFileName().toString();
        return base.endsWith(".jar") ? base.substring(0, base.length() - ".jar".length()) : base;
    }

    private <T extends Element> T placeSingleton(Point clickPoint, String pluginFile, ElementFactory<T> factory, T current) {
        T element = createElement(clickPoint, pluginFile, factory);
        if (current != null) {
            updateIncidentLines(current, element);
        }
        return element;
    }

    private static PluginConfig saveElement(Element element) {
        return element == null ? null : element.save();
    }

    @FunctionalInterface
    private interface ElementFactory<T extends Element> {
        T create(P schemaPoint, String pluginName, String pluginFileName);
    }
}
