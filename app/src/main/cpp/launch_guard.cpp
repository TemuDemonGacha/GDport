// Solo deja ejecutar el juego si el analisis no deja nada pendiente:
// saltar a un import sin enlazar cierra la app sin aviso.
#include <jni.h>
#include <string>

// Definidas en loader.cpp (la segunda, renombrada desde CMake)
extern "C" jstring Java_com_gdport_MainActivity_analyze(JNIEnv*, jclass, jstring);
extern "C" jstring gdport_launch_unchecked(JNIEnv*, jclass, jstring);

extern "C" JNIEXPORT jstring JNICALL
Java_com_gdport_MainActivity_launch(JNIEnv* env, jclass cls, jstring path) {
    jstring report = Java_com_gdport_MainActivity_analyze(env, cls, path);
    if (report == nullptr) return report;
    const char* chars = env->GetStringUTFChars(report, nullptr);
    std::string text(chars);
    env->ReleaseStringUTFChars(report, chars);
    bool ready = text.find("\nImports pendientes: 0\n") != std::string::npos
        && text.find("Formato de puntero no soportado") == std::string::npos;
    if (ready) return gdport_launch_unchecked(env, cls, path);
    text = "No se ejecuta el juego: el port a\u00fan no tiene todo lo que necesita.\n\n" + text;
    return env->NewStringUTF(text.c_str());
}
