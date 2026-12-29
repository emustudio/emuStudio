/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.file.FileConfig;
import com.electronwill.nightconfig.core.io.ParsingException;
import com.electronwill.nightconfig.toml.TomlParser;
import net.emustudio.application.automation.AutomationException;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.application.virtualcomputer.InvalidPluginException;
import net.emustudio.application.virtualcomputer.PluginLoader;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Plugin settings given on the command line as {@code TARGET.KEY=VALUE}, which are valid for one run.
 * <p>
 * The target is {@code compiler}, {@code cpu}, {@code memory}, or {@code device:} followed by an index, name or ID of
 * the device. The value is a TOML literal.
 */
final class SettingOverrides {
    private static final String DEVICE = "device:";

    private SettingOverrides() {
    }

    /**
     * Applies overrides to a copy of the configuration. The configuration file does not change.
     *
     * @param original  configuration; it is closed if there are any overrides
     * @param overrides overrides, the last one of the same setting wins
     * @return configuration with the overrides
     */
    static ComputerConfig apply(ComputerConfig original, List<String> overrides)
            throws AutomationException, InvalidPluginException {
        if (overrides.isEmpty()) {
            return original;
        }
        FileConfig file = FileConfig.builder(original.getPath()).sync().build(); // without autosave
        original.close();
        file.load();
        ComputerConfig config = new ComputerConfig(file);
        try {
            for (String override : overrides) {
                apply(config, override);
            }
            return config;
        } catch (AutomationException | InvalidPluginException | RuntimeException e) {
            config.close();
            throw e;
        }
    }

    private static void apply(ComputerConfig config, String override) throws AutomationException, InvalidPluginException {
        int equals = override.indexOf('=');
        int dot = override.lastIndexOf('.', equals); // names of devices can contain dots
        if (dot < 1 || equals == dot + 1) {
            throw new AutomationException("Expected --set TARGET.KEY=VALUE, but got: " + override);
        }
        PluginConfig plugin = findPlugin(config, override.substring(0, dot));
        Object value = parse(override, override.substring(equals + 1));
        try {
            new PluginSettingsImpl(PluginLoader.readDescriptor(plugin.getPluginPath()), plugin.getPluginSettings())
                    .set(override.substring(dot + 1, equals), value);
        } catch (IllegalArgumentException e) {
            throw new AutomationException("Invalid --set " + override + ": " + e.getMessage());
        }
    }

    private static Object parse(String override, String literal) throws AutomationException {
        ParsingException failure = null;
        try {
            Config parsed = new TomlParser().parse("value = " + literal);
            if (parsed.size() == 1 && parsed.get("value") != null) {
                return parsed.get("value");
            }
        } catch (ParsingException e) {
            failure = e;
        }
        throw new AutomationException(
                "Invalid --set " + override + ": the value must be a TOML literal, e.g. true, 10 or \"text\"",
                failure
        );
    }

    private static PluginConfig findPlugin(ComputerConfig config, String target) throws AutomationException {
        Optional<PluginConfig> plugin = Optional.empty();
        if (target.equals("compiler")) {
            plugin = config.getCompiler();
        } else if (target.equals("cpu")) {
            plugin = config.getCPU();
        } else if (target.equals("memory")) {
            plugin = config.getMemory();
        } else if (target.startsWith(DEVICE)) {
            plugin = findDevice(config.getDevices(), target.substring(DEVICE.length()));
        }
        return plugin.orElseThrow(() -> new AutomationException("The computer has no plugin for --set " + target));
    }

    private static Optional<PluginConfig> findDevice(List<PluginConfig> devices, String selector)
            throws AutomationException {
        if (selector.matches("\\d{1,9}")) {
            int index = Integer.parseInt(selector);
            return index < devices.size() ? Optional.of(devices.get(index)) : Optional.empty();
        }
        List<PluginConfig> matching = devices.stream()
                .filter(device -> selector.equals(device.getPluginName()) || selector.equals(device.getPluginId()))
                .collect(Collectors.toList());
        if (matching.size() > 1) {
            throw new AutomationException(
                    "The computer has more devices named '" + selector + "'; use an index or ID in --set"
            );
        }
        return matching.stream().findFirst();
    }
}
