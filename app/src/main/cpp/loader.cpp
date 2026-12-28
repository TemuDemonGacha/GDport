// Lee el Mach-O arm64, mapea sus segmentos, aplica chained fixups y lista lo que falta.
// Intenta un entrypoint LC_MAIN en modo experimental.
#include <jni.h>
#include <dlfcn.h>
#include "mac_compat.h"
#include <cerrno>
#include <sys/mman.h>
#include <unistd.h>
#include <algorithm>
#include <cstdint>
#include <cstring>
#include <exception>
#include <fstream>
#include <iterator>
#include <sstream>
#include <string>
#include <vector>

extern char** environ;

template <class T> static bool rd(const std::vector<char>& f, uint64_t off, T& v) {
    if (off > f.size() || f.size() - off < sizeof(T)) return false;
    std::memcpy(&v, f.data() + off, sizeof(T));
    return true;
}

struct Seg { uint64_t va, vs, off, size; uint32_t prot; bool zero; };
struct InitArray { uint64_t address, size; };

static std::string load(const std::vector<char>& f, uint64_t base, const std::vector<Seg>& segs,
                        uint64_t fix, uint64_t entryoff, const std::vector<InitArray>& initArrays,
                        const std::vector<uint64_t>& routines, bool execute, const char* path) {
    uint64_t lo = UINT64_MAX, hi = 0;
    for (const Seg& s : segs) {
        if (s.zero) continue;
        lo = std::min(lo, s.va);
        hi = std::max(hi, s.va + s.vs);
    }
    if (hi <= lo || hi - lo > (1ULL << 30)) return "Segmentos no validos";
    size_t len = hi - lo;
    void* m = mmap(nullptr, len, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (m == MAP_FAILED) return "Sin memoria para mapear el juego";
    char* image = (char*)m;
    for (const Seg& s : segs) {
        if (s.zero) continue;
        uint64_t n = std::min(s.size, s.vs);
        if (base + s.off <= f.size() && n <= f.size() - base - s.off)
            std::memcpy(image + (s.va - lo), f.data() + base + s.off, n);
    }
    std::ostringstream o;
    o << "Segmentos mapeados: " << (len >> 20) << " MB\n";
    uint64_t rebases = 0, binds = 0, pending = 0;
    uint32_t starts = 0, imports = 0, symbols = 0, count = 0, format = 0, nseg = 0;
    uint64_t h = base + fix;
    if (fix && rd(f, h + 4, starts) && rd(f, h + 8, imports) && rd(f, h + 12, symbols)
            && rd(f, h + 16, count) && rd(f, h + 20, format) && rd(f, h + starts, nseg)) {
        for (uint32_t i = 0; i < nseg && i < segs.size(); i++) {
            uint32_t info = 0;
            if (!rd(f, h + starts + 4 + i * 4, info) || !info) continue;
            uint64_t s = h + starts + info, segOff = 0;
            uint16_t pageSize = 0, ptr = 0, pages = 0;
            rd(f, s + 4, pageSize);
            rd(f, s + 6, ptr);
            rd(f, s + 8, segOff);
            rd(f, s + 20, pages);
            if (ptr != 2 && ptr != 6) { o << "Formato de puntero no soportado: " << ptr << "\n"; continue; }
            for (uint32_t pg = 0; pg < pages; pg++) {
                uint16_t first = 0xffff;
                if (!rd(f, s + 22 + pg * 2, first) || first == 0xffff) continue;
                uint64_t at = segOff + (uint64_t)pg * pageSize + first;
                while (at + 8 <= len) {
                    uint64_t raw = 0, value = 0;
                    std::memcpy(&raw, image + at, 8);
                    uint64_t next = (raw >> 51) & 0xfff;
                    if (raw >> 63) {
                        uint32_t ord = raw & 0xffffff;
                        uint64_t nameOff = 0;
                        int64_t addend = (raw >> 24) & 0xff;
                        if (ord < count && (format == 1 || format == 2)) {
                            uint64_t e = h + imports + (uint64_t)ord * (format == 1 ? 4 : 8);
                            uint32_t v = 0;
                            int32_t a = 0;
                            rd(f, e, v);
                            nameOff = v >> 9;
                            if (format == 2 && rd(f, e + 4, a)) addend += a;
                        } else if (ord < count && format == 3) {
                            uint64_t e = h + imports + (uint64_t)ord * 16, v = 0, a = 0;
                            rd(f, e, v);
                            rd(f, e + 8, a);
                            nameOff = v >> 32;
                            addend += a;
                        }
                        uint64_t n = h + symbols + nameOff;
                        void* sym = nullptr;
                        if (ord < count && n < f.size()) {
                            std::string name(f.data() + n, strnlen(f.data() + n, f.size() - n));
                            if (name.size() > 1) sym = resolveMacSymbol(name.c_str());
                        }
                        if (sym) { value = (uint64_t)sym + addend; binds++; } else pending++;
                    } else {
                        uint64_t target = raw & 0xfffffffffULL;
                        if (ptr == 2) target -= lo;
                        value = ((uint64_t)image + target) | (((raw >> 36) & 0xff) << 56);
                        rebases++;
                    }
                    std::memcpy(image + at, &value, 8);
                    if (!next) break;
                    at += next * 4;
                }
            }
        }
        o << "Punteros reubicados: " << rebases << "\nImports enlazados: " << binds
          << "\nImports pendientes: " << pending << "\n";
    } else {
        o << "Sin chained fixups (dyld info aun no soportado)\n";
    }
    if (execute) {
        long pageSize = sysconf(_SC_PAGESIZE);
        if (pageSize <= 0) {
            munmap(m, len);
            return o.str() + "No se pudo determinar el tama\u00f1o de p\u00e1gina";
        }
        for (const Seg& seg : segs) {
            if (seg.zero || seg.vs == 0) continue;
            uint64_t offset = seg.va - lo;
            uint64_t pageStart = offset & ~((uint64_t)pageSize - 1);
            uint64_t pageEnd = (offset + seg.vs + pageSize - 1) & ~((uint64_t)pageSize - 1);
            int protection = 0;
            if (seg.prot & 1) protection |= PROT_READ;
            if (seg.prot & 2) protection |= PROT_WRITE;
            if (seg.prot & 4) protection |= PROT_EXEC;
            if (mprotect(image + pageStart, pageEnd - pageStart, protection) != 0) {
                o << "mprotect fall\u00f3 para vmaddr 0x" << std::hex << seg.va << std::dec
                  << ": " << strerror(errno) << "\n";
                munmap(m, len);
                return o.str();
            }
        }
        uint64_t entryAddress = 0;
        bool entryFound = false;
        for (const Seg& seg : segs) {
            if (!seg.zero && entryoff >= seg.off && entryoff - seg.off < seg.size) {
                entryAddress = seg.va + entryoff - seg.off;
                entryFound = (seg.prot & 4) != 0;
                break;
            }
        }
        if (!entryFound || entryAddress < lo || entryAddress - lo >= len) {
            munmap(m, len);
            return o.str() + "LC_MAIN no cae dentro de un segmento ejecutable";
        }
        for (const Seg& seg : segs) {
            if (!seg.zero && (seg.prot & 4)) {
                __builtin___clear_cache(image + (seg.va - lo),
                    image + (seg.va - lo) + seg.vs);
            }
        }
        auto invokeInitializer = [&](uint64_t initializer) -> bool {
            if (initializer < lo || initializer - lo >= len) {
                return false;
            }
            o << "Ejecutando inicializador vmaddr 0x" << std::hex << initializer << std::dec << "\n";
            reinterpret_cast<void (*)()>(image + (initializer - lo))();
            return true;
        };
        for (uint64_t routine : routines) {
            if (!invokeInitializer(routine)) {
                munmap(m, len);
                return o.str() + "Inicializador fuera de la imagen mapeada";
            }
        }
        for (const InitArray& initArray : initArrays) {
            if (initArray.address < lo || initArray.address - lo > len
                    || initArray.size > len - (initArray.address - lo)
                    || initArray.size % sizeof(uint64_t) != 0) {
                munmap(m, len);
                return o.str() + "Secci\u00f3n de inicializadores fuera de la imagen";
            }
            auto* functions = reinterpret_cast<const uint64_t*>(
                image + (initArray.address - lo));
            for (uint64_t index = 0; index < initArray.size / sizeof(uint64_t); index++) {
                uint64_t initializer = functions[index];
                if (initializer != 0 && !invokeInitializer(initializer)) {
                    munmap(m, len);
                    return o.str() + "Inicializador fuera de la imagen mapeada";
                }
            }
        }
        o << "Invocando LC_MAIN en vmaddr 0x" << std::hex << entryAddress << std::dec << "\n";
        using GameMain = int (*)(int, char**, char**);
        std::vector<char> pathArg(path, path + std::strlen(path) + 1);
        char* argv[] = {pathArg.data(), nullptr};
        int result = reinterpret_cast<GameMain>(image + (entryAddress - lo))(1, argv, environ);
        o << "LC_MAIN regres\u00f3 con c\u00f3digo " << result << "\n";
    }
    munmap(m, len);
    return o.str();
}

static std::string run(const char* path, bool execute) {
    std::ifstream in(path, std::ios::binary);
    std::vector<char> f((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
    std::ostringstream o;
    uint64_t base = 0, fix = 0;
    uint32_t magic = 0;
    if (!rd(f, 0, magic)) return "Archivo vacio";
    if (__builtin_bswap32(magic) == 0xcafebabe) {  // binario universal
        uint32_t n = 0;
        rd(f, 4, n);
        n = __builtin_bswap32(n);
        for (uint32_t i = 0; i < n && i < 16; i++) {
            uint32_t cpu = 0, off = 0;
            if (rd(f, 8 + i * 20, cpu) && rd(f, 16 + i * 20, off) && __builtin_bswap32(cpu) == 0x0100000C)
                base = __builtin_bswap32(off);
        }
    }
    uint32_t cpu = 0, ncmds = 0, sizeofcmds = 0, filetype = 0;
    if (!rd(f, base, magic) || magic != 0xfeedfacf || !rd(f, base + 4, cpu) || cpu != 0x0100000C)
        return "No es un Mach-O con parte arm64";
    if (!rd(f, base + 12, filetype) || !rd(f, base + 16, ncmds)
            || !rd(f, base + 20, sizeofcmds)
            || base > f.size() || f.size() - base < 32
            || sizeofcmds > f.size() - base - 32) {
        return "Cabecera Mach-O o tabla de comandos inv\u00e1lida";
    }
    const uint64_t commandsEnd = base + 32 + sizeofcmds;
    uint32_t symoff = 0, nsyms = 0, stroff = 0;
    uint64_t entryoff = 0;
    bool hasEntry = false;
    std::vector<InitArray> initArrays;
    std::vector<uint64_t> routines;
    std::vector<std::string> dylibs, rpaths;
    std::vector<Seg> segs;
    uint64_t p = base + 32;
    for (uint32_t i = 0; i < ncmds; i++) {
        uint32_t cmd = 0, size = 0;
        if (p > commandsEnd || commandsEnd - p < 8 || !rd(f, p, cmd)
                || !rd(f, p + 4, size) || size < 8 || size > commandsEnd - p) {
            return "Comando Mach-O fuera de los l\u00edmites";
        }
        if (cmd == 0x19) {  // LC_SEGMENT_64
            uint32_t sectionCount = 0;
            if (size < 72 || !rd(f, p + 64, sectionCount)
                    || (uint64_t)sectionCount * 80 > size - 72) {
                return "LC_SEGMENT_64 truncado o inv\u00e1lido";
            }
            char name[17] = {};
            for (int k = 0; k < 16; k++) rd(f, p + 8 + k, name[k]);
            Seg s{};
            rd(f, p + 24, s.va);
            rd(f, p + 32, s.vs);
            rd(f, p + 40, s.off);
            rd(f, p + 48, s.size);
            rd(f, p + 60, s.prot);
            s.zero = std::strcmp(name, "__PAGEZERO") == 0;
            segs.push_back(s);
            for (uint32_t sectionIndex = 0; sectionIndex < sectionCount; sectionIndex++) {
                uint64_t section = p + 72 + (uint64_t)sectionIndex * 80;
                char sectionName[17] = {};
                for (int k = 0; k < 16; k++) rd(f, section + k, sectionName[k]);
                uint64_t address = 0, sectionSize = 0;
                rd(f, section + 32, address);
                rd(f, section + 40, sectionSize);
                if (std::strcmp(sectionName, "__mod_init_func") == 0) {
                    if (sectionSize % sizeof(uint64_t) != 0) {
                        return "Secci\u00f3n __mod_init_func inv\u00e1lida";
                    }
                    initArrays.push_back({address, sectionSize});
                }
            }
        } else if (cmd == 2) {  // LC_SYMTAB
            rd(f, p + 8, symoff);
            rd(f, p + 12, nsyms);
            rd(f, p + 16, stroff);
        } else if (cmd == 0x80000034) {  // LC_DYLD_CHAINED_FIXUPS
            uint32_t off = 0;
            rd(f, p + 8, off);
            fix = off;
        } else if (cmd == 0x2C) {
            uint32_t crypt = 0;
            rd(f, p + 16, crypt);
            if (crypt) return o.str() + "Binario cifrado: no se puede cargar";
        } else if (cmd == 0x80000028) {  // LC_MAIN
            hasEntry = rd(f, p + 8, entryoff);
        } else if (cmd == 0x1A) {  // LC_ROUTINES_64
            uint64_t initializer = 0;
            if (size >= 16 && rd(f, p + 8, initializer) && initializer != 0) {
                routines.push_back(initializer);
            }
        } else if (cmd == 0xC || cmd == 0x80000018 || cmd == 0x8000001F
                   || cmd == 0x80000023 || cmd == 0x8000001C) {
            uint32_t nameOffset = 0;
            if (size >= 12 && rd(f, p + 8, nameOffset) && nameOffset < size) {
                uint64_t nameAt = p + nameOffset;
                size_t available = size - nameOffset;
                size_t length = strnlen(f.data() + nameAt, available);
                if (length < available) {
                    std::string name(f.data() + nameAt, length);
                    if (cmd == 0x8000001C) rpaths.push_back(name);
                    else dylibs.push_back(name);
                }
            }
        }
        p += size;
    }
    const char* typeName = filetype == 2 ? "MH_EXECUTE" : filetype == 6 ? "MH_DYLIB"
        : filetype == 8 ? "MH_BUNDLE" : "otro";
    o << "Mach-O arm64 (" << typeName << ")\n";
    if (hasEntry) {
        o << "LC_MAIN entryoff: 0x" << std::hex << entryoff << std::dec;
        bool mappedEntry = false;
        for (const Seg& s : segs) {
            if (entryoff >= s.off && entryoff - s.off < s.size) {
                o << ", vmaddr: 0x" << std::hex << s.va + entryoff - s.off << std::dec;
                mappedEntry = true;
                break;
            }
        }
        if (!mappedEntry) o << " (no corresponde a un segmento)";
        o << "\n";
    } else {
        o << "Sin LC_MAIN: el punto de entrada no se puede iniciar\n";
    }
    o << (execute ? "Preparando intento de ejecuci\u00f3n\n" : "Ejecuci\u00f3n del juego: no implementada\n");
    o << "Dylibs requeridas (" << dylibs.size() << "):\n";
    for (const std::string& dylib : dylibs) o << "  " << dylib << "\n";
    o << "Rutas @rpath (" << rpaths.size() << "):\n";
    for (const std::string& rpath : rpaths) o << "  " << rpath << "\n";
    std::vector<std::string> unavailableLibraries;
    for (const char* lib : {"libobjc.so", "libc++_shared.so", "libGLESv2.so", "libz.so", "libm.so"}) {
        dlerror();
        if (dlopen(lib, RTLD_NOW | RTLD_GLOBAL) == nullptr) {
            const char* error = dlerror();
            unavailableLibraries.emplace_back(std::string(lib) + ": "
                + (error == nullptr ? "error desconocido" : error));
        }
    }
    if (!unavailableLibraries.empty()) {
        o << "Bibliotecas Android no cargadas:\n";
        for (const std::string& library : unavailableLibraries) o << "  " << library << "\n";
    }
    if (execute && (filetype != 2 || !hasEntry)) {
        return o.str() + "No es un ejecutable con un comando LC_MAIN que pueda intentarse\n";
    }
    o << load(f, base, segs, fix, entryoff, initArrays, routines, execute, path);
    int found = 0, missing = 0;
    std::string list;
    for (uint32_t i = 0; i < nsyms; i++) {
        uint64_t e = base + symoff + (uint64_t)i * 16;
        uint32_t strx = 0;
        uint8_t type = 0;
        if (!rd(f, e, strx) || !rd(f, e + 4, type)) break;
        if ((type & 0xe0) || (type & 0x0e) || !(type & 1)) continue;  // solo externos sin definir
        uint64_t s = base + stroff + strx;
        if (s >= f.size()) continue;
        std::string name(f.data() + s, strnlen(f.data() + s, f.size() - s));
        if (name.size() > 1 && resolveMacSymbol(name.c_str())) found++;
        else { missing++; list += name + "\n"; }
    }
    o << "\nSimbolos que Android ya tiene: " << found << "\nPor implementar: " << missing << "\n\n" << list;
    return o.str();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_gdport_MainActivity_analyze(JNIEnv* env, jclass, jstring jpath) {
    const char* path = env->GetStringUTFChars(jpath, nullptr);
    std::string r;
    try {
        r = run(path, false);
    } catch (const std::exception& e) {
        r = std::string("Excepcion nativa durante el analisis: ") + e.what();
    } catch (...) {
        r = "Excepcion nativa desconocida durante el analisis";
    }
    env->ReleaseStringUTFChars(jpath, path);
    return env->NewStringUTF(r.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_gdport_MainActivity_launch(JNIEnv* env, jclass, jstring jpath) {
    const char* path = env->GetStringUTFChars(jpath, nullptr);
    std::string r;
    try {
        r = run(path, true);
    } catch (const std::exception& e) {
        r = std::string("Excepci\u00f3n nativa al intentar iniciar: ") + e.what();
    } catch (...) {
        r = "Excepci\u00f3n nativa desconocida al intentar iniciar";
    }
    env->ReleaseStringUTFChars(jpath, path);
    return env->NewStringUTF(r.c_str());
}
