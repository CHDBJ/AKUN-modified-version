#pragma once

#include <cstdio>
#include <string>
#include <vector>
#include <sys/stat.h>

// Directory containing the app's private files (custom wallpaper/avatar).
// Set once from Java (no-root) or from argv[1] (root build).
void SetCustomFilesDir(const char* dir);
const std::string& GetCustomFilesDir();

struct CustomFileStamp {
    bool exists = false;
    long long mtime = 0;
    long long size = 0;
    long long ino = 0;

    bool operator==(const CustomFileStamp& o) const {
        return exists == o.exists && mtime == o.mtime && size == o.size && ino == o.ino;
    }
    bool operator!=(const CustomFileStamp& o) const { return !(*this == o); }
};

static inline std::string CustomFilePath(const char* name) {
    const std::string& dir = GetCustomFilesDir();
    if (dir.empty()) return std::string(name);
    if (dir.back() == '/') return dir + name;
    return dir + "/" + name;
}

static inline CustomFileStamp GetCustomFileStamp(const char* name) {
    CustomFileStamp info;
    struct stat st{};
    if (stat(CustomFilePath(name).c_str(), &st) == 0 && S_ISREG(st.st_mode)) {
        info.exists = true;
        info.mtime = (long long)st.st_mtime;
        info.size = (long long)st.st_size;
        info.ino = (long long)st.st_ino;
    }
    return info;
}

static inline bool ReadCustomFile(const char* name, std::vector<unsigned char>& out) {
    out.clear();
    FILE* f = fopen(CustomFilePath(name).c_str(), "rb");
    if (!f) return false;
    if (fseek(f, 0, SEEK_END) != 0) { fclose(f); return false; }
    long size = ftell(f);
    if (size <= 0 || size > 32 * 1024 * 1024) { fclose(f); return false; }
    rewind(f);
    out.resize(static_cast<size_t>(size));
    size_t got = fread(out.data(), 1, static_cast<size_t>(size), f);
    fclose(f);
    if (got != static_cast<size_t>(size)) { out.clear(); return false; }
    return true;
}
