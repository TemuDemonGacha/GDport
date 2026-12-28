<p align="center"><img src="docs/logo.svg" width="180" alt="Logo de GD Port"></p>

# GD Port (macOS arm64 -> Android)
El identificador de paquete Android es `com.gdport`.

GD Port es un proyecto fan-made y no oficial; no está afiliado ni respaldado por Valve/Steam ni por RobTop Games. Geometry Dash es propiedad de RobTop Games. No incluye archivos del juego: necesitas tener Geometry Dash comprado en Steam.

El port todavía no ejecuta el juego. La app permite autenticar con Steam, descargar archivos de una copia con licencia y analizar el binario; no uses el botón de análisis como si fuera "Jugar".

Antes de habilitar la descarga del juego, el APK intenta cargar GNUstep libobjc2 2.3. CMake obtiene el código desde un commit fijado y lo empaqueta para `arm64-v8a`; el upstream prueba Android x86_64, no arm64, así que este ABI aún debe validarse con el build Android. El componente solo aporta un runtime Objective-C inicial; no reemplaza dyld ni implementa Foundation, AppKit, Cocos2d o FMOD.

El shim nativo también intenta resolver imports C++ con el namespace Apple `std::__1` contra el namespace de Android `std::__ndk1`. Esto solo traduce nombres de símbolos; no garantiza compatibilidad binaria de objetos STL. Los avisos de licencia de libobjc2 y su dependencia robin-map se incluyen en `app/src/main/assets/licenses`.

La opción para mantener la sesión guarda el token de renovación cifrado con Android Keystore en el dispositivo. La contraseña nunca se guarda. Si desactivas esa opción, se elimina cualquier sesión previamente guardada.

Los cierres por excepciones Java se guardan localmente y se pueden copiar desde «Copiar log de crash». Los cierres nativos por señal (por ejemplo, `SIGSEGV`) los registra Android en logcat/tombstones; el proceso no puede capturarlos de forma segura desde Java.

## Fases
1. (esta) Launcher + análisis del Mach-O.
2. Login de Steam (QR, con JavaSteam) y descarga del depot de macOS (app 322170).
3. Cargador: mapear segmentos, fixups, inicializadores.
4. Shims: libc++ (namespace std::__1, Android usa __ndk1), variadicas del ABI de Apple, TLV.
5. Runtime Objective-C minimo + Foundation/AppKit.
6. OpenGL -> GLES2, entrada tactil, FMOD para Android, stub de libsteam_api.
