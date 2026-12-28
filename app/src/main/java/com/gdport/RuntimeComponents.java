package com.gdport;

final class RuntimeComponents {
    private static boolean installed;
    private static String error;

    private RuntimeComponents() {}

    static synchronized boolean install() {
        if (installed) return true;
        if (error != null) return false;
        try {
            System.loadLibrary("objc");
            installed = true;
        } catch (UnsatisfiedLinkError e) {
            error = e.toString();
        }
        return installed;
    }

    static synchronized String status() {
        return installed ? "libobjc2 cargado" : error;
    }
}
