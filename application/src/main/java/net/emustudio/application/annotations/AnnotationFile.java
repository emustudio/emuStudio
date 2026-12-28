/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.annotations;

import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * File with comments of the user. It is a properties file with {@code annotation.N.address}, {@code annotation.N.end}
 * (address after the last one), {@code annotation.N.label} and {@code annotation.N.color} (as {@code #RRGGBB}, if the user
 * chose a color) of each comment.
 */
public final class AnnotationFile {
    public static final String EXTENSION = "properties";

    private static final Logger LOGGER = LoggerFactory.getLogger(AnnotationFile.class);
    private static final String PREFIX = "annotation.";
    private static final String ADDRESS = ".address";
    private static final String END = ".end";
    private static final String LABEL = ".label";
    private static final String COLOR = ".color";

    private AnnotationFile() {
    }

    /**
     * Saves comments of the user.
     */
    public static void save(Path path, AnnotationStore annotations) throws IOException {
        List<Annotation> comments = annotations.getAll(Annotations.Kind.COMMENT).stream()
                .filter(AnnotationFile::isUser)
                .collect(Collectors.toList());
        Properties properties = new Properties();
        for (int i = 0; i < comments.size(); i++) {
            Annotation comment = comments.get(i);
            properties.setProperty(PREFIX + i + ADDRESS, Integer.toString(comment.getStart()));
            properties.setProperty(PREFIX + i + END, Integer.toString(comment.getEnd()));
            properties.setProperty(PREFIX + i + LABEL, comment.getText());
            Optional<Color> color = annotations.getColor(comment);
            if (color.isPresent()) {
                properties.setProperty(PREFIX + i + COLOR, String.format("#%06X", color.get().getRGB() & 0xFFFFFF));
            }
        }
        try (Writer writer = Files.newBufferedWriter(path)) {
            properties.store(writer, "emuStudio annotations");
        }
    }

    /**
     * Adds comments from a file. They replace comments of the user which begin at the same address; other ones stay.
     *
     * @param addressSpaceSize comments behind the last address are skipped
     * @return number of comments which are not valid, so they were skipped
     */
    public static int load(Path path, AnnotationStore annotations, int addressSpaceSize) throws IOException {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(path)) {
            properties.load(reader);
        } catch (IllegalArgumentException e) {
            throw new IOException("The file has an invalid format: " + e.getMessage(), e);
        }
        List<String> keys = properties.stringPropertyNames().stream()
                .filter(key -> key.startsWith(PREFIX) && key.endsWith(ADDRESS))
                .map(key -> key.substring(0, key.length() - ADDRESS.length()))
                .collect(Collectors.toList());
        if (keys.isEmpty()) {
            throw new IOException("The file contains no annotations");
        }
        Map<Annotation, Color> valid = new IdentityHashMap<>();
        for (String key : keys) {
            try {
                Annotation comment = parse(properties, key, addressSpaceSize);
                String color = properties.getProperty(key + COLOR);
                valid.put(comment, (color == null) ? null : Color.decode(color));
            } catch (IllegalArgumentException e) {
                LOGGER.debug("Skipping annotation {}", key, e);
            }
        }
        Set<Integer> starts = valid.keySet().stream().map(Annotation::getStart).collect(Collectors.toSet());
        annotations.removeIf(a -> a.getKind() == Annotations.Kind.COMMENT && isUser(a) && starts.contains(a.getStart()));
        valid.forEach(annotations::add);
        return keys.size() - valid.size();
    }

    private static Annotation parse(Properties properties, String key, int addressSpaceSize) {
        Annotation comment = Annotation.ofUser(
                Integer.parseInt(properties.getProperty(key + ADDRESS)),
                Integer.parseInt(properties.getProperty(key + END)),
                Annotations.Kind.COMMENT, properties.getProperty(key + LABEL, "")
        );
        if (comment.getEnd() > addressSpaceSize) {
            throw new IllegalArgumentException("The annotation is behind the last address");
        }
        return comment;
    }

    private static boolean isUser(Annotation annotation) {
        return annotation.getPluginId().isEmpty();
    }
}
