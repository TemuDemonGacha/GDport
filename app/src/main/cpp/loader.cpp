// Lee el Mach-O arm64, mapea sus segmentos, aplica chained fixups y lista lo que falta.
// Todavia no ejecuta codigo del juego.
#include <jni.h>
#include <dlfcn.h>
#include <sys/mman.h>
#include <unistd.h>
#include <algorithm>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <iterator>
#include <sstream>
#include <string>
#include <vector>

template <class T> static bool rd(const std::vector<char>& f, uint64_t off, T& v) {
    if (off > f.size() || f.size() - off < sizeof(T)) return false;
    std::memcpy(&v, f.data() + off, sizeof(T));
    return true;
}

static bool execTest() {
    size_t page = sysconf(_SC_PAGESIZE);
    void* m = mmap(nullptr, page, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (m == MAP_FAILED) return false;
    const uint32_t code[] = {0x52800540, 0xd65f03c0};  // mov w0,#42 ; ret
    std::memcpy(m, code, sizeof(code));
    bool ok = mprotect(m, page, PROT_READ | PROT_EXEC) == 0;
    if (ok) {
        __builtin___clear_cache((char*)m, (char*)m + sizeof(code));
        ok = reinterpret_cast<int (*)()>(m)() == 42;
    }
    munmap(m, page);
    return ok;
}

struct Seg { uint64_t va, vs, off, size; bool zero; };

static std::string load(const std::vector<char>& f, uint64_t base, const std::vector<Seg>& segs, uint64_t fix) {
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
                            if (name.size() > 1) sym = dlsym(RTLD_DEFAULT, name.c_str() + 1);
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
    munmap(m, len);
    return o.str();
}

static std::string run(const char* path) {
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
    uint32_t cpu = 0, ncmds = 0;
    if (!rd(f, base, magic) || magic != 0xfeedfacf || !rd(f, base + 4, cpu) || cpu != 0x0100000C)
        return "No es un Mach-O con parte arm64";
    rd(f, base + 16, ncmds);
    o << "Mach-O arm64 OK\nMemoria ejecutable: " << (execTest() ? "OK" : "BLOQUEADA") << "\n";
    uint32_t symoff = 0, nsyms = 0, stroff = 0;
    std::vector<Seg> segs;
    uint64_t p = base + 32;
    for (uint32_t i = 0; i < ncmds; i++) {
        uint32_t cmd = 0, size = 0;
        if (!rd(f, p, cmd) || !rd(f, p + 4, size) || size < 8) break;
        if (cmd == 0x19) {  // LC_SEGMENT_64
            char name[17] = {};
            for (int k = 0; k < 16; k++) rd(f, p + 8 + k, name[k]);
            Seg s{};
            rd(f, p + 24, s.va);
            rd(f, p + 32, s.vs);
            rd(f, p + 40, s.off);
            rd(f, p + 48, s.size);
            s.zero = std::strcmp(name, "__PAGEZERO") == 0;
            segs.push_back(s);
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
        }
        p += size;
    }
    for (const char* lib : {"libGLESv2.so", "libz.so", "libm.so"}) dlopen(lib, RTLD_NOW | RTLD_GLOBAL);
    o << load(f, base, segs, fix);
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
        if (name.size() > 1 && dlsym(RTLD_DEFAULT, name.c_str() + 1)) found++;
        else { missing++; list += name + "\n"; }
    }
    o << "\nSimbolos que Android ya tiene: " << found << "\nPor implementar: " << missing << "\n\n" << list;
    return o.str();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_gdport_MainActivity_analyze(JNIEnv* env, jclass, jstring jpath) {
    const char* path = env->GetStringUTFChars(jpath, nullptr);
    std::string r = run(path);
    env->ReleaseStringUTFChars(jpath, path);
    return env->NewStringUTF(r.c_str());
}
