package com.hogar.telefacil;

import java.io.*;

/** Lo que solo sabe Android; permite probar el resto en el ordenador. */
interface Platform {
    Adb connect() throws IOException;
    String model();
    String version();
    String label(String pkg);
    byte[] icon(String pkg);
    /** Logotipo ancho de la app; null si no tiene. */
    byte[] banner(String pkg);
    /** RAM libre, RAM total, disco libre, disco total, en bytes. */
    long[] space();
    byte[] asset(String name) throws IOException;
    /** Orden para el launcher; null si no está instalado o es una versión antigua. */
    String launcher(String method, String arg) throws IOException;
    void launcherPhoto(byte[] jpeg) throws IOException;
    byte[] launcherThumb(String name) throws IOException;
    /** Mantiene vivo el panel aunque Launcher TV deje de verse en la tele. */
    void keepAlive();
    /** Copia el APK del launcher a un sitio que la depuración pueda leer. */
    File launcherApk() throws IOException;
}
