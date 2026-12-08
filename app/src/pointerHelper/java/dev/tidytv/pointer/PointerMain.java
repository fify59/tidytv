package dev.tidytv.pointer;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.StringTokenizer;

/** Minimal, standalone Android app_process for a temporary relative HID mouse. */
public final class PointerMain {
    private static final int UHID_DESTROY = 1;
    private static final int UHID_CREATE2 = 11;
    private static final int UHID_INPUT2 = 12;
    private static final byte[] REPORT_DESCRIPTOR = new byte[] {
        0x05, 0x01, 0x09, 0x02, (byte) 0xA1, 0x01, 0x09, 0x01, (byte) 0xA1, 0x00,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01, (byte) 0x95, 0x03, 0x75, 0x01,
        (byte) 0x81, 0x02, (byte) 0x95, 0x01, 0x75, 0x05, (byte) 0x81, 0x01,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38, 0x15, (byte) 0x81, 0x25, 0x7F,
        0x75, 0x08, (byte) 0x95, 0x03, (byte) 0x81, 0x06, (byte) 0xC0, (byte) 0xC0
    };

    private PointerMain() { }

    public static void main(String[] args) {
        if (args.length < 2) return;
        File status = new File(args[0]);
        File ownJar = new File(args[1]);
        FileOutputStream device = null;
        boolean created = false;
        try {
            // The class is already loaded; deleting the payload here prevents leftovers if the app is killed.
            ownJar.delete();
            device = new FileOutputStream("/dev/uhid");
            device.write(createEvent());
            device.flush();
            created = true;
            writeStatus(status, "READY");
            BufferedReader input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.US_ASCII));
            String line;
            int buttons = 0;
            while ((line = input.readLine()) != null) {
                if ("Q".equals(line)) break;
                if ("C".equals(line)) {
                    writeReport(device, 1, 0, 0, 0);
                    writeReport(device, 0, 0, 0, 0);
                    continue;
                }
                StringTokenizer parts = new StringTokenizer(line);
                if (parts.countTokens() != 4 || !"M".equals(parts.nextToken())) continue;
                int x = clamp(Integer.parseInt(parts.nextToken()));
                int y = clamp(Integer.parseInt(parts.nextToken()));
                int wheel = clamp(Integer.parseInt(parts.nextToken()));
                writeReport(device, buttons, x, y, wheel);
            }
        } catch (Throwable error) {
            writeStatus(status, "ERROR " + safeMessage(error));
        } finally {
            if (created && device != null) {
                try {
                    ByteBuffer destroy = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
                    destroy.putInt(UHID_DESTROY);
                    device.write(destroy.array());
                    device.flush();
                } catch (Throwable ignored) { }
            }
            if (device != null) try { device.close(); } catch (Throwable ignored) { }
            status.delete();
            ownJar.delete();
        }
    }

    private static byte[] createEvent() {
        byte[] name = "TidyTV temporary mouse".getBytes(StandardCharsets.US_ASCII);
        byte[] phys = "tidytv/uhid".getBytes(StandardCharsets.US_ASCII);
        int fixed = 128 + 64 + 64 + 2 + 2 + 16;
        ByteBuffer event = ByteBuffer.allocate(4 + fixed + REPORT_DESCRIPTOR.length).order(ByteOrder.LITTLE_ENDIAN);
        event.putInt(UHID_CREATE2);
        putFixed(event, name, 128);
        putFixed(event, phys, 64);
        putFixed(event, new byte[0], 64);
        event.putShort((short) REPORT_DESCRIPTOR.length);
        event.putShort((short) 3); // BUS_USB
        event.putInt(0x1D6B); // Linux Foundation
        event.putInt(0x0104); // USB mouse product ID
        event.putInt(1);
        event.putInt(0);
        event.put(REPORT_DESCRIPTOR);
        return event.array();
    }

    private static void putFixed(ByteBuffer out, byte[] value, int size) {
        int n = Math.min(value.length, size - 1);
        out.put(value, 0, n);
        for (int i = n; i < size; i++) out.put((byte) 0);
    }

    private static void writeReport(FileOutputStream out, int buttons, int x, int y, int wheel) throws Exception {
        ByteBuffer event = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN);
        event.putInt(UHID_INPUT2);
        event.putShort((short) 4);
        event.put((byte) buttons);
        event.put((byte) x);
        event.put((byte) y);
        event.put((byte) wheel);
        out.write(event.array());
        out.flush();
    }

    private static int clamp(int value) { return Math.max(-127, Math.min(127, value)); }

    private static void writeStatus(File file, String value) {
        try (FileOutputStream out = new FileOutputStream(file, false)) {
            out.write(value.replace('\n', ' ').replace('\r', ' ').getBytes(StandardCharsets.US_ASCII));
        } catch (Throwable ignored) { }
    }

    private static String safeMessage(Throwable error) {
        String message = error.getMessage();
        if (message == null || message.isEmpty()) message = error.getClass().getSimpleName();
        return message.replace('\n', ' ').replace('\r', ' ').replace('|', ' ').substring(0, Math.min(150, message.length()));
    }
}
