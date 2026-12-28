package com.gdport;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class CrashLog {
    private static final String FILE_NAME = "crash.log";
    private static final long MAX_FILE_SIZE = 1024 * 1024;
    private static final int MAX_READ_SIZE = 32 * 1024;

    private CrashLog() {}

    static synchronized void record(Context context, Thread thread, Throwable error) throws IOException {
        File file = new File(context.getFilesDir(), FILE_NAME);
        if (file.length() >= MAX_FILE_SIZE) {
            File previous = new File(context.getFilesDir(), FILE_NAME + ".1");
            if (previous.exists() && !previous.delete()) {
                throw new IOException("No se pudo rotar el log anterior");
            }
            if (!file.renameTo(previous)) throw new IOException("No se pudo rotar el log actual");
        }
        String header = "\n--- Crash " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ssZ", Locale.ROOT)
            .format(new Date()) + " | hilo: " + thread.getName() + " ---\n";
        try (RandomAccessFile out = new RandomAccessFile(file, "rw")) {
            out.seek(out.length());
            out.write(header.getBytes(StandardCharsets.UTF_8));
            out.write(stackTrace(error).getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
    }

    static synchronized String read(Context context) throws IOException {
        File file = new File(context.getFilesDir(), FILE_NAME);
        if (!file.exists()) return "";
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            int length = (int) Math.min(in.length(), MAX_READ_SIZE);
            in.seek(in.length() - length);
            byte[] data = new byte[length];
            in.readFully(data);
            return new String(data, StandardCharsets.UTF_8);
        }
    }

    private static String stackTrace(Throwable error) {
        java.io.StringWriter text = new java.io.StringWriter();
        error.printStackTrace(new java.io.PrintWriter(text));
        return text.toString();
    }
}
