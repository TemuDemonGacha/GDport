#include "mac_compat.h"

#include <dlfcn.h>
#include <string>

void* resolveMacSymbol(const char* symbol) {
    if (symbol == nullptr || symbol[0] != '_') return nullptr;

    const std::string nativeName(symbol + 1);
    if (void* address = dlsym(RTLD_DEFAULT, nativeName.c_str())) return address;

    std::string androidName(nativeName);
    const std::string appleNamespace = "St3__1";
    const std::string androidNamespace = "St6__ndk1";
    size_t position = 0;
    bool translated = false;
    while ((position = androidName.find(appleNamespace, position)) != std::string::npos) {
        androidName.replace(position, appleNamespace.size(), androidNamespace);
        position += androidNamespace.size();
        translated = true;
    }
    return translated ? dlsym(RTLD_DEFAULT, androidName.c_str()) : nullptr;
}
