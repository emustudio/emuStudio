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
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static net.emustudio.emulib.application.ContextPool.DEFAULT_PORT;

public class Schema {
    public final static int MIN_LEFT_MARGIN = 5;
    public final static int MIN_TOP_MARGIN = 5;
    private static final int NODE_GAP = 12;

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

    private static boolean isOutsideMargins(Point point) {
        return point.x < MIN_LEFT_MARGIN || point.y < MIN_TOP_MARGIN;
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
        lines.removeIf(line -> line.containsElement(element));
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
        return findConnection(e1, e2) != null;
    }

    public boolean hasOrdinaryConnection(Element first, Element second) {
        return lines.stream().filter(ConnectionLine::isOrdinary)
                .anyMatch(line -> line.containsElement(first) && line.containsElement(second));
    }

    public boolean allowsLookup(String requester, String provider) {
        return lines.stream().filter(ConnectionLine::isOrdinary).anyMatch(line -> line.allowsLookup(requester, provider));
    }

    public void connectRequirement(Element requester, Element provider) {
        connectRequirement(requester, provider, DEFAULT_PORT, DEFAULT_PORT);
    }

    public void connectRequirement(Element requester, Element provider, String localPort, String remotePort) {
        for (ConnectionLine line : lines) {
            if (line.from() == requester && line.to() == provider
                    && line.fromPort().equals(localPort) && line.toPort().equals(remotePort)) {
                return;
            }
            if (line.from() == provider && line.to() == requester
                    && line.fromPort().equals(remotePort) && line.toPort().equals(localPort)) {
                line.setBidirectional(true);
                return;
            }
        }
        lines.add(new ConnectionLine(requester, provider, List.of(), false, localPort, remotePort));
    }

    private ConnectionLine findConnection(Element first, Element second) {
        for (ConnectionLine line : lines) {
            if (line.containsElement(first) && line.containsElement(second)) {
                return line;
            }
        }
        return null;
    }

    public List<ConnectionLine> getConnectionLines() {
        return Collections.unmodifiableList(lines);
    }

    public List<PluginConnection> getConnections() {
        return lines.stream().map(ConnectionLine::toPluginConnection).collect(Collectors.toList());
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

    public Element getCrossingElement(Point point) {
        if (point == null) {
            return null;
        }
        for (Element element : getAllElements()) {
            Rectangle bounds = element.getRectangle();
            if (point.x >= bounds.x && point.x <= bounds.x + bounds.width
                    && point.y >= bounds.y && point.y <= bounds.y + bounds.height) {
                return element;
            }
        }
        return null;
    }

    public Element getElementByBorderPoint(Point borderPoint) {
        for (Element element : getAllElements()) {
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

    public void select(int x, int y, int width, int height) {
        Point start = new Point(x, y);
        Point end = new Point(x + width, y + height);

        getAllElements().forEach(element -> element.setSelected(element.crossesArea(start, end)));
        lines.forEach(line -> line.setSelected(line.isAreaCrossing(start, end)));
    }

    public void selectAll() {
        setAllSelected(true);
    }

    public void deselectAll() {
        setAllSelected(false);
    }

    private void setAllSelected(boolean selected) {
        getAllElements().forEach(element -> element.setSelected(selected));
        lines.forEach(line -> line.setSelected(selected));
    }

    public void deleteSelected() {
        List<Element> allElements = getAllElements();

        for (int i = allElements.size() - 1; i >= 0; i--) {
            Element elem = allElements.get(i);
            if (elem.isSelected()) {
                removeElement(elem);
            }
        }
        lines.removeIf(ConnectionLine::isSelected);
    }

    public void moveSelection(int diffX, int diffY) {
        List<Element> selectedElements = getAllElements();
        selectedElements.removeIf(element -> !element.isSelected());
        moveElements(selectedElements, element -> searchGridPoint(element.getSchemaPoint().diff(diffX, diffY)),
                diffX, diffY);
        if (lines.stream().filter(ConnectionLine::isSelected).flatMap(line -> line.getPoints().stream())
                .map(point -> searchGridPoint(point.diff(diffX, diffY))).anyMatch(this::isPointMoveBlocked)) {
            return;
        }

        lines.stream()
                .filter(ConnectionLine::isSelected)
                .forEach(line -> line.moveAllPoints(diffX, diffY, this::searchGridPoint));
    }

    public void moveElement(Element element, Point newLocation) {
        P movedPoint = searchGridPoint(newLocation);
        moveElements(List.of(element), ignored -> movedPoint,
                movedPoint.ix() - element.getX(), movedPoint.iy() - element.getY());
    }

    private void moveElements(List<Element> moved, Function<Element, P> target, int diffX, int diffY) {
        boolean horizontal = Math.abs(diffX) >= Math.abs(diffY);
        int direction = (horizontal ? diffX : diffY) < 0 ? -1 : 1;
        List<SweptBounds> sweptAreas = new ArrayList<>();
        for (Element element : moved) {
            Rectangle start = pushBounds(element, horizontal, direction);
            element.move(target.apply(element));
            Rectangle end = pushBounds(element, horizontal, direction);
            if (!start.equals(end)) {
                sweptAreas.add(new SweptBounds(start, end));
            }
        }
        if (!sweptAreas.isEmpty()) {
            pushElements(moved, sweptAreas, horizontal, direction);
        }
    }

    public void pushOverlappingElements(Element resized, Element.Border edge) {
        boolean horizontal = edge == Element.Border.LEFT || edge == Element.Border.RIGHT;
        int direction = edge == Element.Border.LEFT || edge == Element.Border.TOP ? -1 : 1;
        Rectangle bounds = pushBounds(resized, horizontal, direction);
        List<SweptBounds> sweptAreas = new ArrayList<>();
        sweptAreas.add(new SweptBounds(bounds, bounds));
        pushElements(List.of(resized), sweptAreas, horizontal, direction);
    }

    private void pushElements(List<Element> moved, List<SweptBounds> sweptAreas, boolean horizontal, int direction) {
        int gridGap = useSchemaGrid() ? getSchemaGridGap() : 0;
        List<Element> elements = getAllElements();
        elements.removeAll(moved);
        elements.sort(Comparator.comparingInt(element -> pushBounds(element, horizontal, direction).x));

        for (Element element : elements) {
            Rectangle bounds = pushBounds(element, horizontal, direction);
            int newStart = bounds.x;
            for (SweptBounds area : sweptAreas) {
                if (area.intersects(bounds)) {
                    newStart = Math.max(newStart, area.end.x + area.end.width + NODE_GAP);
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

            sweptAreas.add(new SweptBounds(bounds, pushBounds(element, horizontal, direction)));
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

    private static final class SweptBounds {
        private final Rectangle start;
        private final Rectangle end;

        private SweptBounds(Rectangle start, Rectangle end) {
            this.start = start;
            this.end = end;
        }

        private boolean intersects(Rectangle bounds) {
            int dx = end.x - start.x;
            int dy = end.y - start.y;
            if (dx == 0 || dy == 0) {
                return start.union(end).intersects(bounds);
            }

            // A diagonal drag hits only if the rectangles overlap on both axes at the same time.
            double x1 = (bounds.x - start.getMaxX()) / dx;
            double x2 = (bounds.getMaxX() - start.x) / dx;
            double y1 = (bounds.y - start.getMaxY()) / dy;
            double y2 = (bounds.getMaxY() - start.y) / dy;
            double enter = Math.max(Math.min(x1, x2), Math.min(y1, y2));
            double exit = Math.min(Math.max(x1, x2), Math.max(y1, y2));
            return Math.max(0, enter) < Math.min(1, exit);
        }
    }

    public void moveLinePoint(ConnectionLine line, P p, Point newLocation) {
        P movedPoint = searchGridPoint(newLocation);
        if (!isPointMoveBlocked(movedPoint)) {
            line.movePoint(p, movedPoint);
        }
    }

    public P addLinePoint(ConnectionLine line, int beforePoint, Point point) {
        P addedPoint = searchGridPoint(point);
        if (isPointMoveBlocked(addedPoint)) {
            return null;
        }
        line.addPoint(beforePoint, addedPoint);
        return addedPoint;
    }

    private boolean isPointMoveBlocked(P location) {
        Point point = new Point(location.ix(), location.iy());
        if (isOutsideMargins(point)) {
            return true;
        }
        for (Element elem : getAllElements()) {
            if (elem.isSelected()) {
                continue;
            }
            Point elementStart = new Point(elem.getX() - elem.getWidth() / 2, elem.getY() - elem.getHeight() / 2);
            Point elementEnd = new Point(elem.getX() + elem.getWidth() / 2, elem.getY() + elem.getHeight() / 2);
            if (ConnectionLine.isAreaCrossingPoint(elementStart, elementEnd, point)) {
                return true;
            }
        }
        return false;
    }

    public void save() {
        List<PluginConfig> devices = deviceElements.stream().map(Element::save).collect(Collectors.toList());
        config.setSchema(saveElement(compilerElement), saveElement(cpuElement), saveElement(memoryElement),
                devices, getConnections());
    }

    private void updateIncidentLines(Element previous, Element replacement) {
        lines.forEach(line -> line.replaceElement(previous, replacement));
    }


    private void load() {
        compilerElement = config.getCompiler().map(CompilerElement::new).orElse(null);
        cpuElement = config.getCPU().map(CpuElement::new).orElse(null);
        memoryElement = config.getMemory().map(MemoryElement::new).orElse(null);
        config.getDevices().forEach(device -> deviceElements.add(new DeviceElement(device)));

        Map<String, Element> elements = new HashMap<>();
        // Resolve duplicate IDs in configuration order.
        Stream.concat(Stream.of(compilerElement, cpuElement, memoryElement), deviceElements.stream())
                .filter(Objects::nonNull)
                .forEach(element -> elements.put(element.getPluginId(), element));

        config.getConnections().forEach(c -> {
            Element from = elements.get(c.getFromPluginId());
            Element to = elements.get(c.getToPluginId());

            if (from != null && to != null) {
                List<P> points = c.getSchemaPoints().stream().map(P::of).collect(Collectors.toList());
                ConnectionLine line = new ConnectionLine(from, to, points, c.isBidirectional(), c.getFromPort(), c.getToPort());
                lines.add(line);
            }
        });
    }

    public P searchGridPoint(Point old) {
        return searchGridPoint(P.of(old));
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
