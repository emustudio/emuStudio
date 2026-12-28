/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.device.mits88sio;

import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

import static org.easymock.EasyMock.createNiceMock;
import static org.junit.Assert.assertEquals;

public class DataChannelTest {
    private TerminalStub terminal;
    private TestSettings pluginSettings;

    @Before
    public void setUp() {
        terminal = new TerminalStub();
        pluginSettings = new TestSettings();
    }

    private DataChannel createChannel() throws PluginInitializationException {
        SioSettings settings = new SioSettings(pluginSettings);
        return new DataChannel(new UART(createNiceMock(Context8080.class), terminal, settings), settings);
    }

    private int readKey(String key) throws PluginInitializationException {
        terminal.type(key);
        return createChannel().read(0x11) & 0xFF;
    }

    private int print(int value) throws PluginInitializationException {
        createChannel().write(0x11, (byte) value);
        return terminal.printed.get(0) & 0xFF;
    }

    @Test
    public void testBytesPassUnchangedByDefault() throws PluginInitializationException {
        assertEquals(0xFF, readKey("\u00FF"));
        assertEquals('a', readKey("a"));
        assertEquals(0x7F, print(0x7F));
    }

    @Test
    public void testClearInputBit8() throws PluginInitializationException {
        pluginSettings.with(SioSettings.CLEAR_INPUT_BIT8, true);
        assertEquals(0x7F, readKey("\u00FF"));
    }

    @Test
    public void testClearOutputBit8() throws PluginInitializationException {
        pluginSettings.with(SioSettings.CLEAR_OUTPUT_BIT8, true);
        assertEquals(0x41, print(0xC1));
    }

    @Test
    public void testInputToUpperCaseChangesOnlyLetters() throws PluginInitializationException {
        pluginSettings.with(SioSettings.INPUT_TO_UPPER_CASE, true);
        assertEquals('A', readKey("a"));
        assertEquals('{', readKey("{"));
        assertEquals(0xE0, readKey("\u00E0"));
    }

    @Test
    public void testMapDeleteToBackspace() throws PluginInitializationException {
        pluginSettings.with(SioSettings.MAP_DELETE_CHAR, "backspace");
        assertEquals(0x08, print(0x7F));
        assertEquals(0x08, readKey("\u007F"));
    }

    @Test
    public void testMapBackspaceToUnderscore() throws PluginInitializationException {
        pluginSettings.with(SioSettings.MAP_BACKSPACE_CHAR, "underscore");
        assertEquals('_', print(0x08));
    }

    @Test
    public void testSwappedCharactersAreMappedOnce() throws PluginInitializationException {
        pluginSettings.with(SioSettings.MAP_DELETE_CHAR, "backspace").with(SioSettings.MAP_BACKSPACE_CHAR, "delete");
        DataChannel channel = createChannel();
        channel.write(0x11, (byte) 0x7F);
        channel.write(0x11, (byte) 0x08);
        assertEquals(List.of((byte) 0x08, (byte) 0x7F), terminal.printed);
    }

    @Test
    public void testOptionChangedInWindowIsUsedAtOnceAndSaved() throws PluginInitializationException {
        SioSettings settings = new SioSettings(pluginSettings);
        DataChannel channel = new DataChannel(new UART(createNiceMock(Context8080.class), terminal, settings), settings);
        settings.setClearOutputBit8(true);
        channel.write(0x11, (byte) 0xC1);
        assertEquals((byte) 0x41, (byte) terminal.printed.get(0));
        assertEquals(true, pluginSettings.values.get(SioSettings.CLEAR_OUTPUT_BIT8));
    }
}
