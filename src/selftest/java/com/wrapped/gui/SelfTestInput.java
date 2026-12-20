package com.wrapped.gui;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;

final class SelfTestInput {
    private static final int GLFW_ESCAPE = 256;

    record Widget(String label, double x, double y, double w, double h) {
        double centerX() {
            return x + w / 2;
        }

        double centerY() {
            return y + h / 2;
        }
    }

    private SelfTestInput() {
    }

    static int escapeKey() {
        try {
            return Class.forName("com.mojang.blaze3d.platform.InputConstants").getField("KEY_ESCAPE").getInt(null);
        } catch (ReflectiveOperationException | LinkageError e) {
            return GLFW_ESCAPE;
        }
    }

    static int fps() {
        try {
            Field f = Minecraft.class.getDeclaredField("fps");
            f.setAccessible(true);
            return f.getInt(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return -1;
        }
    }

    static List<Widget> widgets(Screen screen) throws ReflectiveOperationException {
        List<Widget> out = new ArrayList<>();
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractWidget w) {
                out.add(new Widget(w.getMessage().getString(), coord(w, "getX", "x"), coord(w, "getY", "y"),
                        w.getWidth(), w.getHeight()));
            }
        }
        return out;
    }

    private static double coord(AbstractWidget w, String getter, String field) throws ReflectiveOperationException {
        try {
            Method m = w.getClass().getMethod(getter);
            return ((Number) m.invoke(w)).doubleValue();
        } catch (NoSuchMethodException e) {
            Field f = AbstractWidget.class.getField(field);
            return f.getInt(w);
        }
    }

    static boolean click(Screen screen, double x, double y) throws ReflectiveOperationException {
        return (Boolean) call(screen, "mouseClicked", x, y, 0, 0);
    }

    static boolean key(Screen screen, int key) throws ReflectiveOperationException {
        return (Boolean) call(screen, "keyPressed", key, 0, 0);
    }

    static void relayout(Minecraft client, Screen screen, int width, int height) throws ReflectiveOperationException {
        for (Method m : screen.getClass().getMethods()) {
            if (!m.getName().equals("init") || m.getParameterCount() < 2) {
                continue;
            }
            Class<?>[] types = m.getParameterTypes();
            if (types.length == 3 && types[0] == Minecraft.class && types[1] == int.class && types[2] == int.class) {
                m.invoke(screen, client, width, height);
                return;
            }
            if (types.length == 2 && types[0] == int.class && types[1] == int.class) {
                m.invoke(screen, width, height);
                return;
            }
        }
        throw new NoSuchMethodException("Screen.init with a size");
    }

    static void pointMouse(Minecraft client, double guiX, double guiY) throws ReflectiveOperationException {
        double sx = guiX * client.getWindow().getScreenWidth() / Math.max(1, client.getWindow().getGuiScaledWidth());
        double sy = guiY * client.getWindow().getScreenHeight() / Math.max(1, client.getWindow().getGuiScaledHeight());
        Object mouse = client.mouseHandler;
        Field x = mouse.getClass().getDeclaredField("xpos");
        Field y = mouse.getClass().getDeclaredField("ypos");
        x.setAccessible(true);
        y.setAccessible(true);
        x.setDouble(mouse, sx);
        y.setDouble(mouse, sy);
    }

    private static Object call(Object target, String name, Number... values) throws ReflectiveOperationException {
        for (Method m : target.getClass().getMethods()) {
            if (!m.getName().equals(name) || m.getReturnType() != boolean.class) {
                continue;
            }
            Object[] args = args(m.getParameterTypes(), values, new int[1]);
            if (args != null) {
                return m.invoke(target, args);
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static Object[] args(Class<?>[] types, Number[] values, int[] at) throws ReflectiveOperationException {
        Object[] out = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            out[i] = arg(types[i], values, at);
            if (out[i] == null) {
                return null;
            }
        }
        return out;
    }

    private static Number next(Number[] values, int[] at) {
        return at[0] < values.length ? values[at[0]++] : 0;
    }

    private static Object arg(Class<?> type, Number[] values, int[] at) throws ReflectiveOperationException {
        if (type == double.class) {
            return next(values, at).doubleValue();
        }
        if (type == int.class) {
            return next(values, at).intValue();
        }
        if (type == boolean.class) {
            return false;
        }
        if (type.isRecord()) {
            RecordComponent[] parts = type.getRecordComponents();
            Class<?>[] types = new Class<?>[parts.length];
            for (int i = 0; i < parts.length; i++) {
                types[i] = parts[i].getType();
            }
            Object[] inner = args(types, values, at);
            if (inner == null) {
                return null;
            }
            Constructor<?> c = type.getDeclaredConstructor(types);
            return c.newInstance(inner);
        }
        return null;
    }
}
