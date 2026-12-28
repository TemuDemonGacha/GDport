<p align="center"><img src="docs/logo.svg" width="180" alt="Logo de GD Port"></p>

# GD Port (macOS arm64 -> Android)
No incluye archivos del juego: necesitas tu propia copia comprada en Steam.

## Fases
1. (esta) Launcher + analisis del Mach-O + prueba de memoria ejecutable.
2. Login de Steam (QR, con JavaSteam) y descarga del depot de macOS (app 322170).
3. Cargador: mapear segmentos, fixups, inicializadores.
4. Shims: libc++ (namespace std::__1, Android usa __ndk1), variadicas del ABI de Apple, TLV.
5. Runtime Objective-C minimo + Foundation/AppKit.
6. OpenGL -> GLES2, entrada tactil, FMOD para Android, stub de libsteam_api.
