/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88mds;

import net.emustudio.emulib.application.PluginSettings;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class MdsSettings {
    static final String IMAGES = "images";
    private static final Path NO_IMAGE = Path.of("");

    private final PluginSettings settings;

    MdsSettings(PluginSettings settings) {
        this.settings = Objects.requireNonNull(settings);
    }

    Optional<Path> getImage(int drive) {
        return settings.getList(IMAGES, Path.class).filter(images -> drive < images.size())
                .map(images -> images.get(drive)).filter(image -> !image.equals(NO_IMAGE));
    }

    /**
     * Saves the image which is mounted at the next start.
     *
     * @param drive drive index
     * @param image image; null if the drive is empty
     */
    public void setImage(int drive, Path image) {
        List<Path> images = new ArrayList<>(settings.getList(IMAGES, Path.class).orElse(List.of()));
        while (images.size() <= drive) {
            images.add(NO_IMAGE);
        }
        images.set(drive, image == null ? NO_IMAGE : image);
        while (!images.isEmpty() && images.get(images.size() - 1).equals(NO_IMAGE)) {
            images.remove(images.size() - 1);
        }
        settings.set(IMAGES, images);
    }
}
