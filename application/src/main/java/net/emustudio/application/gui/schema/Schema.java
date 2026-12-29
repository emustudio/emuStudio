/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.application.virtualcomputer.Wiring;
import net.emustudio.emulib.plugin.ContextDescriptor;
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.util.List;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

public class Schema {
    private static final Logger LOGGER = LoggerFactory.getLogger(Schema.class);
    public final static int MIN_LEFT_MARGIN = 5;
    public final static int MIN_TOP_MARGIN = 5;
    private final static int NODE_GAP = 12;
    /**
     * The order in which the elements are drawn and searched.
     */
    private final static List<PluginDescriptor.Type> TYPE_ORDER = List.of(
            PluginDescriptor.Type.CPU, PluginDescriptor.Type.MEMORY, PluginDescriptor.Type.COMPILER,
            PluginDescriptor.Type.DEVICE
    );
    private final List<Element> elements = new ArrayList<>(); // sorted by TYPE_ORDER
    private final List<ConnectionLine> lines = new ArrayList<>();
    private final Map<Element, Descriptor> descriptors = new IdentityHashMap<>();
    private final ComputerConfig config;
    private final AppSettings appSettings;
    private final DescriptorReader descriptorReader;

    /**
     * Reads the descriptor of a plugin.
     */
    @FunctionalInterface
    public interface DescriptorReader {
        /**
         * @param type       plugin type
         * @param pluginFile plugin file name, as in the configuration
         * @return descriptor
         * @throws IllegalArgumentException if the descriptor cannot be read
         */
        PluginDescriptor read(PluginDescriptor.Type type, String pluginFile);
    }

    public Schema(ComputerConfig config, AppSettings appSettings) throws NumberFormatException {
        this(config, appSettings, (type, file) -> PluginDescriptor.fromJar(ConfigFiles.getAbsolutePluginPath(file, type)));
    }

    public Schema(ComputerConfig config, AppSettings appSettings, DescriptorReader descriptorReader)
            throws NumberFormatException {
        this.config = Objects.requireNonNull(config);
        this.appSettings = Objects.requireNonNull(appSettings);
        this.descriptorReader = Objects.requireNonNull(descriptorReader);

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

    /**
     * Adds a plugin. A computer can have more devices, but only one plugin of each other type, so the new one replaces
     * the old one and takes over its connections.
     *
     * @param type       plugin type
     * @param clickPoint where to put the plugin
     * @param pluginFile plugin file name
     * @param descriptor descriptor of the plugin
     */
    public void addElement(PluginDescriptor.Type type, Point clickPoint, String pluginFile, PluginDescriptor descriptor) {
        Element element = new Element(
                searchGridPoint(P.of(clickPoint)), type, descriptor.getTitle(), pluginFile,
                PluginSettingsImpl.defaults(descriptor)
        );
        if (type != PluginDescriptor.Type.DEVICE) {
            findElement(type).ifPresent(old -> {
                lines.forEach(line -> line.replaceElement(old, element));
                removeElement(old);
            });
        }
        descriptors.put(element, new Descriptor(descriptor, null));
        addElement(element);
    }

    private void addElement(Element element) {
        elements.add(element);
        elements.sort(Comparator.comparingInt(e -> TYPE_ORDER.indexOf(e.getPluginType())));
    }

    public void removeElement(Element element) {
        lines.removeIf(line -> line.containsElement(element));
        descriptors.remove(element);
        elements.remove(element);
    }

    public List<Element> getAllElements() {
        return new ArrayList<>(elements);
    }

    private Optional<Element> findElement(PluginDescriptor.Type type) {
        return elements.stream().filter(element -> element.getPluginType() == type).findFirst();
    }

    public boolean isConnected(Element e1, Element e2) {
        return lines.stream().anyMatch(l -> l.containsElement(e1) && l.containsElement(e2));
    }

    public List<ConnectionLine> getConnectionLines() {
        return Collections.unmodifiableList(lines);
    }

    /**
     * Measures all elements. It is needed before the schema is drawn. Elements covered by lines of a long title are pushed
     * aside.
     */
    void measure(Graphics2D graphics) {
        configureText(graphics);
        for (Element element : getAllElements()) {
            element.setTitle(getDescriptor(element).map(PluginDescriptor::getTitle).orElse(null));
            element.measure(graphics);
        }
        getAllElements().stream().filter(element -> element.getTitleGrowth() > 0).forEach(this::makeRoomForTitle);
    }

    /**
     * Pushes elements covered by the top and bottom part of an element, by which it grew because of its title.
     */
    private void makeRoomForTitle(Element element) {
        int growth = (element.getTitleGrowth() + 1) / 2; // on each side
        for (Element.Border border : List.of(Element.Border.TOP, Element.Border.BOTTOM)) {
            Rectangle grown = pushBounds(element, false, border.getDirection());
            grown.x += grown.width - growth;
            grown.width = growth;
            pushElements(
                    List.of(element), new ArrayList<>(List.of(new SweptArea(grown, grown))), false, border.getDirection()
            );
        }
    }

    /**
     * @param graphics graphics; it stays unchanged
     * @param preview  whether to hide the selection
     */
    void draw(Graphics2D graphics, boolean preview) {
        Graphics2D drawing = (Graphics2D) graphics.create();
        drawing.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        configureText(drawing);
        lines.forEach(line -> line.draw(drawing, preview));
        getAllElements().forEach(element -> element.draw(drawing, preview));
        lines.forEach(line -> line.drawPorts(drawing, preview));
        drawing.dispose();
    }

    private static void configureText(Graphics2D graphics) {
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
    }

    /**
     * Returns the descriptor of the plugin of an element. It is read from the plugin file once.
     *
     * @param element element
     * @return descriptor, or empty if it cannot be read
     */
    public Optional<PluginDescriptor> getDescriptor(Element element) {
        return Optional.ofNullable(readDescriptor(element).descriptor);
    }

    /**
     * @param element element
     * @return why the descriptor of the plugin cannot be read, or empty if it can
     */
    public Optional<String> getDescriptorProblem(Element element) {
        return Optional.ofNullable(readDescriptor(element).error).map(error -> "Cannot read the plugin: " + error);
    }

    private Descriptor readDescriptor(Element element) {
        return descriptors.computeIfAbsent(element, e -> {
            try {
                return new Descriptor(descriptorReader.read(e.getPluginType(), e.getPluginFileName()), null);
            } catch (IllegalArgumentException ex) {
                LOGGER.warn("Could not read plugin {}", e.getPluginFileName(), ex);
                return new Descriptor(null, ex.getMessage());
            }
        });
    }

    /**
     * Finds what is wrong with the plugins and their connections; see {@link WiringCheck}. A computer with problems can
     * still be saved.
     *
     * @return problems of each element which has some
     */
    public Map<Element, List<String>> getProblems() {
        Map<Element, List<String>> problems = new IdentityHashMap<>();
        elements.forEach(element -> getDescriptorProblem(element).ifPresent(
                problem -> problems.put(element, new ArrayList<>(List.of(problem)))
        ));
        Wiring<Element> wiring = new Wiring<>(lines.stream()
                .map(line -> new Wiring.Link<>(
                        line.getFrom(), line.getFromPort(), line.getTo(), line.getToPort(), line.isBidirectional()
                ))
                .collect(Collectors.toList()));
        WiringCheck.check(elements, this::getDescriptor, wiring)
                .forEach((element, found) -> problems.computeIfAbsent(element, e -> new ArrayList<>()).addAll(found));
        for (ConnectionLine line : lines) {
            line.getFromPortProblem().ifPresent(problem -> addPortProblem(problems, line.getFrom(), line.getTo(), problem));
            line.getToPortProblem().ifPresent(problem -> addPortProblem(problems, line.getTo(), line.getFrom(), problem));
        }
        return problems;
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
            if (element.borderAt(borderPoint).isPresent()) {
                return element;
            }
        }
        return null;
    }

    /**
     * @param p point; can be null
     * @return the line nearest to the point; null if there is none near
     */
    public ConnectionLine findCrossingLine(Point p) {
        ConnectionLine closest = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (ConnectionLine line : (p == null) ? List.<ConnectionLine>of() : lines) {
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
     * Moves all selected elements and lines. Elements in their way are pushed aside.
     *
     * @param diffX X difference between the new and old location
     * @param diffY Y difference between the new and old location
     */
    public void moveSelection(int diffX, int diffY) {
        List<Element> selected = getAllElements().stream().filter(Element::isSelected).collect(Collectors.toList());
        moveElements(
                selected, element -> searchGridPoint(element.getSchemaPoint().diff(diffX, diffY)), diffX, diffY
        );
        lines.stream()
                .filter(ConnectionLine::isSelected)
                .forEach(line -> line.moveAllPoints(diffX, diffY, this::searchGridPoint));
    }

    /**
     * Moves an element. Elements in its way are pushed aside.
     */
    public void moveElement(Element element, Point newLocation) {
        P target = searchGridPoint(newLocation);
        moveElements(List.of(element), e -> target, target.ix() - element.getX(), target.iy() - element.getY());
    }

    private void moveElements(List<Element> moved, Function<Element, P> target, int diffX, int diffY) {
        boolean horizontal = Math.abs(diffX) >= Math.abs(diffY);
        int direction = (horizontal ? diffX : diffY) < 0 ? -1 : 1;
        change(moved, element -> element.move(target.apply(element)), horizontal, direction);
    }

    /**
     * Moves a border of an element. Elements in its way are pushed aside.
     */
    void resizeElement(Element element, Element.Border border, Point newLocation) {
        change(
                List.of(element), e -> e.resize(border, newLocation), border.isHorizontal(), border.getDirection()
        );
        change(List.of(element), Element::growToContent, false, Element.Border.BOTTOM.getDirection());
    }

    private void change(List<Element> moved, Consumer<Element> change, boolean horizontal, int direction) {
        List<SweptArea> sweptAreas = new ArrayList<>();
        for (Element element : moved) {
            Rectangle start = pushBounds(element, horizontal, direction);
            change.accept(element);
            Rectangle end = pushBounds(element, horizontal, direction);
            if (!start.equals(end)) {
                sweptAreas.add(new SweptArea(start, end));
            }
        }
        if (!sweptAreas.isEmpty()) {
            pushElements(moved, sweptAreas, horizontal, direction);
        }
    }

    private void pushElements(List<Element> moved, List<SweptArea> sweptAreas, boolean horizontal, int direction) {
        List<Element> others = getAllElements();
        others.removeAll(moved);
        // the nearest one goes first, because it can push the next ones
        others.sort(Comparator.comparingInt(element -> pushBounds(element, horizontal, direction).x));

        int gridGap = useSchemaGrid() ? getSchemaGridGap() : 0;
        for (Element element : others) {
            Rectangle bounds = pushBounds(element, horizontal, direction);
            int newStart = bounds.x;
            for (SweptArea area : sweptAreas) {
                if (area.intersects(bounds)) {
                    newStart = Math.max(newStart, area.end.x + area.end.width + NODE_GAP);
                }
            }
            if (newStart == bounds.x) {
                continue;
            }

            int center = (horizontal ? element.getX() : element.getY()) * direction + newStart - bounds.x;
            if (gridGap > 0) {
                center += Math.floorMod(-center, gridGap);
            }
            element.move(horizontal
                    ? P.of(center * direction, element.getY())
                    : P.of(element.getX(), center * direction));
            sweptAreas.add(new SweptArea(bounds, pushBounds(element, horizontal, direction)));
        }
    }

    /**
     * @return bounds of the element, turned so the push goes along the X axis to the right
     */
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
        if (!isPointNotMovable(newLocation.x, newLocation.y)) {
            P movedPoint = searchGridPoint(newLocation);
            line.movePoint(p, movedPoint);
        }
    }

    /**
     * @return added point; null if it cannot be there
     */
    public P addLinePoint(ConnectionLine line, int beforePoint, Point point) {
        if (isPointNotMovable(point.x, point.y)) {
            return null;
        }
        P addedPoint = searchGridPoint(point);
        line.addPoint(beforePoint, addedPoint);
        return addedPoint;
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
            if (P.of(newX, newY).isInRectangle(elementStart, elementEnd)) {
                return true;
            }
        }
        return false;
    }

    public void save() {
        List<PluginConnection> connections = lines.stream()
                .map(ConnectionLine::toPluginConnection)
                .collect(Collectors.toList());

        config.setConnections(connections);

        config.setCompiler(savePlugin(PluginDescriptor.Type.COMPILER));
        config.setCPU(savePlugin(PluginDescriptor.Type.CPU));
        config.setMemory(savePlugin(PluginDescriptor.Type.MEMORY));

        List<PluginConfig> devices = elements.stream()
                .filter(element -> element.getPluginType() == PluginDescriptor.Type.DEVICE)
                .map(Element::save)
                .collect(Collectors.toList());
        config.setDevices(devices);
    }

    private PluginConfig savePlugin(PluginDescriptor.Type type) {
        return findElement(type).map(Element::save).orElse(null);
    }

    private void load() throws NumberFormatException, NullPointerException {
        Map<String, Element> elementsById = new HashMap<>();
        config.getCompiler().ifPresent(c -> load(PluginDescriptor.Type.COMPILER, c, elementsById));
        config.getCPU().ifPresent(c -> load(PluginDescriptor.Type.CPU, c, elementsById));
        config.getMemory().ifPresent(c -> load(PluginDescriptor.Type.MEMORY, c, elementsById));
        config.getDevices().forEach(c -> load(PluginDescriptor.Type.DEVICE, c, elementsById));

        config.getConnections().forEach(c -> {
            Element from = elementsById.get(c.getFromPluginId());
            Element to = elementsById.get(c.getToPluginId());

            if (from != null && to != null) {
                List<P> points = c.getSchemaPoints().stream().map(P::of).collect(Collectors.toList());
                ConnectionLine line = new ConnectionLine(from, to, points, c.isBidirectional());
                line.loadPorts(c);
                line.getFromPortProblem().ifPresent(problem -> LOGGER.warn("Connection from {} to {}: {}",
                        from.getPluginName(), to.getPluginName(), problem));
                line.getToPortProblem().ifPresent(problem -> LOGGER.warn("Connection from {} to {}: {}",
                        from.getPluginName(), to.getPluginName(), problem));
                lines.add(line);
            }
        });
    }

    private void load(PluginDescriptor.Type type, PluginConfig plugin, Map<String, Element> elementsById) {
        Element element = new Element(P.of(plugin.getSchemaPoint()), type, plugin);
        elementsById.put(plugin.getPluginId(), element);
        addElement(element);
    }

    private static void addPortProblem(Map<Element, List<String>> problems, Element element, Element other, String problem) {
        problems.computeIfAbsent(element, e -> new ArrayList<>()).add(
                "Connection to " + other.getPluginName() + ": " + problem + " Using '" + ContextDescriptor.DEFAULT_ID
                        + "' until you set it; double-click the connection."
        );
    }

    /**
     * @param old point
     * @return nearest point of the grid, or the same point if the grid is not used
     */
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

    /**
     * Path of a moved element.
     */
    private static final class SweptArea {
        final Rectangle start;
        final Rectangle end;

        SweptArea(Rectangle start, Rectangle end) {
            this.start = start;
            this.end = end;
        }

        boolean intersects(Rectangle bounds) {
            int diffX = end.x - start.x;
            int diffY = end.y - start.y;
            if (diffX == 0 || diffY == 0) {
                return start.union(end).intersects(bounds);
            }
            // a diagonal move hits only if the rectangles overlap on both axes at the same time (0 is start, 1 is end)
            double x1 = (bounds.x - start.getMaxX()) / diffX;
            double x2 = (bounds.getMaxX() - start.x) / diffX;
            double y1 = (bounds.y - start.getMaxY()) / diffY;
            double y2 = (bounds.getMaxY() - start.y) / diffY;
            double enter = Math.max(Math.min(x1, x2), Math.min(y1, y2));
            double exit = Math.min(Math.max(x1, x2), Math.max(y1, y2));
            return Math.max(0, enter) < Math.min(1, exit);
        }
    }

    private static final class Descriptor {
        final PluginDescriptor descriptor;
        final String error;

        Descriptor(PluginDescriptor descriptor, String error) {
            this.descriptor = descriptor;
            this.error = error;
        }
    }
}
