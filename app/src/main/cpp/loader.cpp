// Fase 1: lee el Mach-O arm64, lista que simbolos faltan y prueba memoria ejecutable.
#include <jni.h>
#include <dlfcn.h>
#include <sys/mman.h>
#include <unistd.h>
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

static std::string run(const char* path) {
    std::ifstream in(path, std::ios::binary);
    std::vector<char> f((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
    std::ostringstream o;
    uint64_t base = 0;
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
    uint64_t p = base + 32;
    for (uint32_t i = 0; i < ncmds; i++) {
        uint32_t cmd = 0, size = 0;
        if (!rd(f, p, cmd) || !rd(f, p + 4, size) || size < 8) break;
        if (cmd == 0x19) {  // LC_SEGMENT_64
            char name[17] = {};
            for (int k = 0; k < 16; k++) rd(f, p + 8 + k, name[k]);
            uint64_t va = 0, vs = 0;
            rd(f, p + 24, va);
            rd(f, p + 32, vs);
            o << name << " 0x" << std::hex << va << " tam 0x" << vs << std::dec << "\n";
        } else if (cmd == 2) {  // LC_SYMTAB
            rd(f, p + 8, symoff);
            rd(f, p + 12, nsyms);
            rd(f, p + 16, stroff);
        } else if (cmd == 0x80000034) {
            o << "Fixups: chained\n";
        } else if (cmd == 0x80000022) {
            o << "Fixups: dyld info\n";
        } else if (cmd == 0x2C) {
            uint32_t crypt = 0;
            rd(f, p + 16, crypt);
            if (crypt) return o.str() + "Binario cifrado: no se puede cargar";
        }
        p += size;
    }
    for (const char* lib : {"libGLESv2.so", "libz.so", "libm.so"}) dlopen(lib, RTLD_NOW | RTLD_GLOBAL);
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
