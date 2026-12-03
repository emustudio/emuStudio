/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.rasp;

import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.memory.rasp.api.RaspMemoryContext;
import net.emustudio.plugins.memory.rasp.gui.MemoryGui;

import javax.swing.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

@SuppressWarnings("unused")
@PluginRoot(
        type = PLUGIN_TYPE.MEMORY,
        title = "RASP Memory",
        description = "Stores a RASP program and its data in the same memory. "
                + "Use the memory window to inspect or edit numeric words and load a compiled program image. Changes can affect either instructions or data.",
        documentationUrl = "https://www.emustudio.net/documentation/user/rasp/rasp-mem"
)
public class MemoryImpl extends AbstractPlugin implements Memory {
    private final MemoryContextImpl context;
    private final boolean guiNotSupported;
    private MemoryGui gui;

    public MemoryImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        this.context = new MemoryContextImpl();

        this.guiNotSupported = settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
        Optional.ofNullable(applicationApi.getContextPool()).ifPresent(pool -> {
            pool.register(pluginID, context, RaspMemoryContext.class);
            pool.register(pluginID, context, MemoryContext.class);
        });
    }

    @Override
    public void initialize() throws PluginInitializationException {
        var image = settings.getString("imageName0");
        if (image.isPresent()) {
            try {
                context.deserialize(image.get(), applicationApi::setProgramLocation);
            } catch (IOException | ClassNotFoundException | RuntimeException e) {
                throw new PluginInitializationException("Cannot load RASP image " + image.get(), e);
            }
        }
    }

    @Override
    public CompletableFuture<Void> startAutomation() {
        try {
            var dataFile = settings.getString("dataFileName").map(Path::of);
            if (dataFile.isPresent()) {
                int address = settings.getInt("dataAddress").orElse(0);
                var lines = Files.readAllLines(dataFile.get());
                if (address < 0 || lines.size() > Integer.MAX_VALUE - address) {
                    throw new IOException("Invalid RASP dataAddress " + address);
                }
                for (String line : lines) context.write(address++, Integer.decode(line.strip()));
            }
            return CompletableFuture.completedFuture(null);
        } catch (IOException | RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    @Override
    public void destroy() {
        context.destroy();
        if (gui != null) {
            gui.dispose();
            gui = null;
        }
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!guiNotSupported) {
            if (gui == null) {
                gui = new MemoryGui(parent, context, applicationApi, applicationApi.getGUI());
            }
            gui.setVisible(true);
        }
    }

    @Override
    public boolean isShowSettingsSupported() {
        return true;
    }
}
