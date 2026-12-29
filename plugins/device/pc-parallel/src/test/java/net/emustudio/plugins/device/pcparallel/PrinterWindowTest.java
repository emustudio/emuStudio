/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcparallel;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.TextArea;
import net.emustudio.emulib.ui.Window;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class PrinterWindowTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final Map<DeviceImpl.Port, PrinterCapture> captures = new EnumMap<>(DeviceImpl.Port.class);
    private final Map<String, Runnable> buttons = new HashMap<>();
    private final BlockingQueue<String> labels = new LinkedBlockingQueue<>();
    private final StringBuffer preview = new StringBuffer();
    private final Dialogs dialogs = mock(Dialogs.class);
    private Consumer<Object> selectPort;
    private Runnable close;
    private PrinterWindow window;

    @Before
    public void setUp() {
        captures.put(DeviceImpl.Port.MONOCHROME, new PrinterCapture());
        captures.put(DeviceImpl.Port.PRIMARY, new PrinterCapture());
        GUI gui = mock(GUI.class);
        expect(gui.window(anyString())).andReturn(widget(Window.class));
        ApplicationApi api = mock(ApplicationApi.class);
        expect(api.getGUI()).andStubReturn(gui);
        expect(api.getRunMode()).andStubReturn(RunMode.CLI);
        expect(api.getDialogs()).andStubReturn(dialogs);
        replay(gui, api);
        window = new PrinterWindow("Printer", api, captures);
    }

    @After
    public void tearDown() {
        close.run();
    }

    @Test
    public void newLineIsShownOnceIfThePreviewIsRefreshedBetweenCrAndLf() {
        print(DeviceImpl.Port.MONOCHROME, "A\r");
        window.show();
        assertEquals("A\n", preview.toString());

        print(DeviceImpl.Port.MONOCHROME, "\n");
        window.show();
        assertEquals("A\n", preview.toString());

        print(DeviceImpl.Port.MONOCHROME, "\nB");
        window.show();
        assertEquals("A\n\nB", preview.toString());
    }

    @Test
    public void resultNamesThePortWhichWasSavedAfterAnotherOneIsSelected() throws Exception {
        Path file = folder.getRoot().toPath().resolve("output.prn");
        print(DeviceImpl.Port.MONOCHROME, "first");
        print(DeviceImpl.Port.PRIMARY, "second");
        expect(dialogs.saveFile(anyString(), isNull(), anyObject())).andAnswer(() -> {
            selectPort.accept(DeviceImpl.Port.PRIMARY);
            return Optional.of(file);
        });
        replay(dialogs);
        window.show();

        buttons.get("Save...").run();

        awaitLabel("LPT1 saved to " + file);
        assertEquals("first", Files.readString(file));
    }

    private void print(DeviceImpl.Port port, String text) {
        text.chars().forEach(captures.get(port)::append);
    }

    private void awaitLabel(String expected) throws InterruptedException {
        String text;
        do {
            text = labels.poll(5, TimeUnit.SECONDS);
            assertNotNull("No label: " + expected, text);
        } while (!text.equals(expected));
    }

    /**
     * Creates a widget which remembers its texts and callbacks. Its methods return the widget itself, or a new one.
     */
    private <T> T widget(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) -> {
            remember(type, method, args);
            Class<?> result = method.getReturnType();
            if (result.isInstance(self)) {
                return self;
            }
            return result.isInterface() ? widget(result) : null;
        }));
    }

    @SuppressWarnings("unchecked")
    private void remember(Class<?> type, Method method, Object[] args) {
        String name = method.getName();
        if (name.equals("button")) {
            buttons.put((String) args[0], (Runnable) args[1]);
        } else if (name.equals("onClose")) {
            close = (Runnable) args[0];
        } else if (type == Choice.class && name.equals("onChange")) {
            selectPort = (Consumer<Object>) args[0];
        } else if (type == Label.class && name.equals("text")) {
            labels.add((String) args[0]);
        } else if (type == TextArea.class && List.of("text", "append").contains(name)) {
            if (name.equals("text")) {
                preview.setLength(0);
            }
            preview.append(args[0]);
        }
    }
}
