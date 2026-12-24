#include <android/log.h>
#include <arpa/inet.h>
#include <dlfcn.h>
#include <netinet/in.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <time.h>
#include <unistd.h>

#include <atomic>
#include <cmath>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

#include "Dobby/dobby.h"

#define LOG_TAG "MaximMod"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr int BRIDGE_PORT = 27052;

struct Vec3 {
    float x;
    float y;
    float z;
};

std::mutex g_cfgMutex;
std::unordered_map<std::string, std::string> g_cfg;

bool cfgBool(const char* key, bool defVal) {
    std::lock_guard<std::mutex> lk(g_cfgMutex);
    auto it = g_cfg.find(key);
    if (it == g_cfg.end()) return defVal;
    return it->second == "true" || it->second == "1";
}

float cfgFloat(const char* key, float defVal) {
    std::lock_guard<std::mutex> lk(g_cfgMutex);
    auto it = g_cfg.find(key);
    if (it == g_cfg.end()) return defVal;
    char* end = nullptr;
    float v = strtof(it->second.c_str(), &end);
    return (end != it->second.c_str()) ? v : defVal;
}

void parseCfgJsonLine(const std::string& json) {
    std::lock_guard<std::mutex> lk(g_cfgMutex);
    size_t pos = 0;
    while (pos < json.size()) {
        size_t k1 = json.find('"', pos);
        if (k1 == std::string::npos) break;
        size_t k2 = json.find('"', k1 + 1);
        if (k2 == std::string::npos) break;
        std::string key = json.substr(k1 + 1, k2 - k1 - 1);
        size_t colon = json.find(':', k2 + 1);
        if (colon == std::string::npos) break;
        size_t v1 = json.find('"', colon + 1);
        if (v1 == std::string::npos) break;
        size_t v2 = json.find('"', v1 + 1);
        if (v2 == std::string::npos) break;
        std::string val = json.substr(v1 + 1, v2 - v1 - 1);
        g_cfg[key] = val;
        pos = v2 + 1;
    }
}

void handleBridgeCommand(const std::string& line) {
    if (line.rfind("CFG_JSON:", 0) == 0) {
        parseCfgJsonLine(line.substr(9));
    } else if (line.rfind("CFG:", 0) == 0) {
        std::string kv = line.substr(4);
        size_t eq = kv.find('=');
        if (eq != std::string::npos) {
            std::lock_guard<std::mutex> lk(g_cfgMutex);
            g_cfg[kv.substr(0, eq)] = kv.substr(eq + 1);
        }
    }
}

std::mutex g_sockMutex;
int g_sockFd = -1;

void sendBridgeLine(const std::string& line) {
    std::lock_guard<std::mutex> lk(g_sockMutex);
    if (g_sockFd < 0) return;
    std::string msg = line + "\n";
    ssize_t sent = send(g_sockFd, msg.data(), msg.size(), MSG_NOSIGNAL);
    if (sent <= 0) {
        close(g_sockFd);
        g_sockFd = -1;
    }
}

void* bridgeThread(void*) {
    while (true) {
        int fd = socket(AF_INET, SOCK_STREAM, 0);
        if (fd >= 0) {
            sockaddr_in addr{};
            addr.sin_family = AF_INET;
            addr.sin_port = htons(BRIDGE_PORT);
            addr.sin_addr.s_addr = inet_addr("127.0.0.1");
            if (connect(fd, reinterpret_cast<sockaddr*>(&addr), sizeof(addr)) == 0) {
                {
                    std::lock_guard<std::mutex> lk(g_sockMutex);
                    g_sockFd = fd;
                }
                sendBridgeLine("LOG:[Native] Connected from virtual process");
                char buf[2048];
                std::string pending;
                while (true) {
                    ssize_t n = recv(fd, buf, sizeof(buf), 0);
                    if (n <= 0) break;
                    pending.append(buf, n);
                    size_t nl;
                    while ((nl = pending.find('\n')) != std::string::npos) {
                        std::string line = pending.substr(0, nl);
                        pending.erase(0, nl + 1);
                        if (!line.empty() && line.back() == '\r') line.pop_back();
                        handleBridgeCommand(line);
                    }
                }
                {
                    std::lock_guard<std::mutex> lk(g_sockMutex);
                    if (g_sockFd == fd) g_sockFd = -1;
                }
            }
            close(fd);
        }
        sleep(2);
    }
    return nullptr;
}

uintptr_t findLibBase(const char* name) {
    FILE* fp = fopen("/proc/self/maps", "r");
    if (!fp) return 0;
    char line[512];
    uintptr_t base = 0;
    while (fgets(line, sizeof(line), fp)) {
        if (strstr(line, name)) {
            unsigned long start = 0;
            if (sscanf(line, "%lx-", &start) == 1) {
                base = static_cast<uintptr_t>(start);
                break;
            }
        }
    }
    fclose(fp);
    return base;
}

std::string readPkgName() {
    FILE* fp = fopen("/proc/self/cmdline", "r");
    if (!fp) return "";
    char buf[256] = {0};
    fread(buf, 1, sizeof(buf) - 1, fp);
    fclose(fp);
    return std::string(buf);
}

#ifdef __aarch64__
// ================= Gridpunk (com.NeverGames.Gridpunk) ARM64 Offsets =================
constexpr uintptr_t GP_CAMERA_GET_MAIN       = 0x4034A40;
constexpr uintptr_t GP_CAMERA_W2S            = 0x4034640;
constexpr uintptr_t GP_SCREEN_GET_WIDTH      = 0x403E3F0;
constexpr uintptr_t GP_SCREEN_GET_HEIGHT     = 0x403E418;
constexpr uintptr_t GP_COMP_GET_TRANSFORM    = 0x406292C;
constexpr uintptr_t GP_TRNS_GET_POSITION     = 0x406EF88;
constexpr uintptr_t GP_TRNS_SET_FORWARD      = 0x406F4D4;

constexpr uintptr_t GP_TEAM_GET_LOCAL_PLAYER = 0x1FD6E24;
constexpr uintptr_t GP_TARGET_AIM_ASSIST     = 0x20FAF40;

constexpr uintptr_t GP_LIVING_INIT_LOCAL     = 0x201879C;
constexpr uintptr_t GP_LIVING_UPDATE         = 0x2019D70;
constexpr uintptr_t GP_LIVING_GET_HEALTH     = 0x201568C;
constexpr uintptr_t GP_LIVING_GET_TEAM_ID    = 0x2016CE4;
constexpr uintptr_t GP_LIVING_TAKE_DAMAGE    = 0x201E160;
constexpr uintptr_t GP_LIVING_SRV_INFLICT    = 0x201E434;
constexpr uintptr_t GP_LIVING_SIM_INSTANT    = 0x201E9F0;
constexpr uintptr_t GP_LIVING_USE_ENERGY     = 0x2021000;
constexpr uintptr_t GP_ADS_AVAILABLE         = 0x1F4DEF4;

uintptr_t g_il2cppBase = 0;
void* g_localPlayer = nullptr;
bool g_loggedLocal = false;
float g_lastSentFov = -1.0f;
std::mutex g_entMutex;
std::vector<void*> g_entities;

using FnStaticPtr = void* (*)();
using FnPtrPtr = void* (*)(void*);
using FnWorldToScreen = Vec3 (*)(void* cam, Vec3 pos);
using FnScreenInt = int (*)();
using FnTrnsVec3 = Vec3 (*)(void* trns);
using FnTrnsSetVec3 = void (*)(void* trns, Vec3 val);
using FnLivingFloat = float (*)(void* living);
using FnLivingInt = int (*)(void* living);

void (*orig_InitLocalPlayer)(void* self) = nullptr;
void (*orig_LivingUpdate)(void* self) = nullptr;
void (*orig_TakeDamage)(void* self, void* dealer, float damage, Vec3 dir, int weapon, void* ccInfo) = nullptr;
void (*orig_SrvInflict)(void* self, void* dealer, float damage, Vec3 hitDir, int weapon, void* ccInfo) = nullptr;
void (*orig_SimInstant)(void* self, void* dealer, float damage) = nullptr;
void (*orig_UseEnergy)(void* self, float val, int operation) = nullptr;
bool (*orig_AdAvailable)(void* self, int adType) = nullptr;
void* (*orig_GetAimAssistTarget)(void* self, int targetType, Vec3 centerPos, int localTeamID, float range, float angleMax, Vec3 dirFW) = nullptr;

void* getLocalPlayerSafe() {
    if (g_il2cppBase) {
        auto fn = reinterpret_cast<FnStaticPtr>(g_il2cppBase + GP_TEAM_GET_LOCAL_PLAYER);
        void* lp = fn();
        if (lp) {
            g_localPlayer = lp;
            return lp;
        }
    }
    return g_localPlayer;
}

void hook_InitLocalPlayer(void* self) {
    g_localPlayer = self;
    if (orig_InitLocalPlayer) orig_InitLocalPlayer(self);
}

void* hook_GetAimAssistTarget(void* self, int targetType, Vec3 centerPos, int localTeamID, float range, float angleMax, Vec3 dirFW) {
    if (cfgBool("AIM_ASSIST", false)) {
        float customRange = cfgFloat("AIM_MAX_DIST", 45.0f);
        if (customRange > range) range = customRange;
        angleMax = 180.0f;
    }
    return orig_GetAimAssistTarget
        ? orig_GetAimAssistTarget(self, targetType, centerPos, localTeamID, range, angleMax, dirFW)
        : nullptr;
}

void hook_TakeDamage(void* self, void* dealer, float damage, Vec3 dir, int weapon, void* ccInfo) {
    void* lp = getLocalPlayerSafe();
    if (cfgBool("MULTIPLE_DMG", false) && dealer != nullptr && dealer == lp && self != lp) {
        float mult = cfgFloat("DAMAGE_MULT", 2.0f);
        if (mult > 1.0f && mult <= 50.0f) damage *= mult;
    }
    if (orig_TakeDamage) orig_TakeDamage(self, dealer, damage, dir, weapon, ccInfo);
}

void hook_SrvInflict(void* self, void* dealer, float damage, Vec3 hitDir, int weapon, void* ccInfo) {
    void* lp = getLocalPlayerSafe();
    if (cfgBool("MULTIPLE_DMG", false) && dealer != nullptr && dealer == lp && self != lp) {
        float mult = cfgFloat("DAMAGE_MULT", 2.0f);
        if (mult > 1.0f && mult <= 50.0f) damage *= mult;
    }
    if (orig_SrvInflict) orig_SrvInflict(self, dealer, damage, hitDir, weapon, ccInfo);
}

void hook_SimInstant(void* self, void* dealer, float damage) {
    void* lp = getLocalPlayerSafe();
    if (cfgBool("MULTIPLE_DMG", false) && dealer != nullptr && dealer == lp && self != lp) {
        float mult = cfgFloat("DAMAGE_MULT", 2.0f);
        if (mult > 1.0f && mult <= 50.0f) damage *= mult;
    }
    if (orig_SimInstant) orig_SimInstant(self, dealer, damage);
}

void hook_UseEnergy(void* self, float val, int operation) {
    void* lp = getLocalPlayerSafe();
    if (cfgBool("UNLI_ENERGY", false) && self != nullptr && self == lp && val > 0.0f) {
        val = 0.0f;
    }
    if (orig_UseEnergy) orig_UseEnergy(self, val, operation);
}

bool hook_AdAvailable(void* self, int adType) {
    if (cfgBool("SKIP_ADS", false)) return true;
    return orig_AdAvailable ? orig_AdAvailable(self, adType) : false;
}

uint64_t g_lastEspMs = 0;

uint64_t nowMs() {
    struct timespec ts{};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<uint64_t>(ts.tv_sec) * 1000ULL + static_cast<uint64_t>(ts.tv_nsec) / 1000000ULL;
}

Vec3 getEntityPos(void* living, void** outTrns = nullptr) {
    auto fnTrns = reinterpret_cast<FnPtrPtr>(g_il2cppBase + GP_COMP_GET_TRANSFORM);
    auto fnPos = reinterpret_cast<FnTrnsVec3>(g_il2cppBase + GP_TRNS_GET_POSITION);
    void* trns = fnTrns(living);
    if (outTrns) *outTrns = trns;
    if (!trns) return {0, 0, 0};
    return fnPos(trns);
}

void hook_LivingUpdate(void* self) {
    if (orig_LivingUpdate) orig_LivingUpdate(self);
    if (!self || !g_il2cppBase) return;

    {
        std::lock_guard<std::mutex> lk(g_entMutex);
        bool found = false;
        for (void* e : g_entities) {
            if (e == self) { found = true; break; }
        }
        if (!found && g_entities.size() < 48) {
            g_entities.push_back(self);
        }
    }

    void* lp = getLocalPlayerSafe();
    if (!lp || self != lp) return;

    if (!g_loggedLocal) {
        g_loggedLocal = true;
        sendBridgeLine("LOG:[Gridpunk] LocalPlayer active!");
    }

    uint64_t t = nowMs();
    if (t - g_lastEspMs < 16) return; // ~60 FPS smooth ESP
    g_lastEspMs = t;

    bool aimOn = cfgBool("AIM_ASSIST", false);
    float aimFov = aimOn ? cfgFloat("AIM_FOV", 0.30f) : 0.0f;
    if (fabsf(aimFov - g_lastSentFov) > 0.002f) {
        g_lastSentFov = aimFov;
        char fbuf[32];
        snprintf(fbuf, sizeof(fbuf), "FOV:%.3f", aimFov);
        sendBridgeLine(fbuf);
    }

    bool espOn = cfgBool("ESP_OVERLAY", true) && cfgBool("ESP_PLAYER", true);
    if (!espOn && !aimOn) {
        sendBridgeLine("ESP:[]");
        return;
    }

    auto fnCamMain = reinterpret_cast<FnStaticPtr>(g_il2cppBase + GP_CAMERA_GET_MAIN);
    auto fnW2S = reinterpret_cast<FnWorldToScreen>(g_il2cppBase + GP_CAMERA_W2S);
    auto fnScrW = reinterpret_cast<FnScreenInt>(g_il2cppBase + GP_SCREEN_GET_WIDTH);
    auto fnScrH = reinterpret_cast<FnScreenInt>(g_il2cppBase + GP_SCREEN_GET_HEIGHT);
    auto fnHp = reinterpret_cast<FnLivingFloat>(g_il2cppBase + GP_LIVING_GET_HEALTH);
    auto fnTeam = reinterpret_cast<FnLivingInt>(g_il2cppBase + GP_LIVING_GET_TEAM_ID);

    void* cam = fnCamMain();
    if (!cam) return;
    int sw = fnScrW();
    int sh = fnScrH();
    if (sw <= 0 || sh <= 0) return;

    void* myTrns = nullptr;
    Vec3 myPos = getEntityPos(lp, &myTrns);
    int myTeam = fnTeam(lp);
    bool skipTeam = cfgBool("ESP_SKIP_TEAM", true);
    float maxDist = cfgFloat("ESP_MAX_DISTANCE", 120.0f);
    float aimMaxDist = cfgFloat("AIM_MAX_DIST", 45.0f);

    std::vector<void*> snap;
    {
        std::lock_guard<std::mutex> lk(g_entMutex);
        snap = g_entities;
    }

    float bestAimScore = 9999.0f;
    Vec3 bestAimPos{0, 0, 0};
    bool hasAimTarget = false;

    std::string out = "ESP:[";
    bool first = true;
    char item[224];
    for (void* ent : snap) {
        if (!ent || ent == lp) continue;
        float hp = fnHp(ent);
        if (hp <= 0.0f || hp > 1000000.0f) continue;
        int team = fnTeam(ent);
        if (skipTeam && team == myTeam) continue;

        Vec3 feet = getEntityPos(ent);
        float dx = feet.x - myPos.x;
        float dy = feet.y - myPos.y;
        float dz = feet.z - myPos.z;
        float dist = sqrtf(dx * dx + dy * dy + dz * dz);
        if (dist > maxDist || dist < 0.2f) continue;

        Vec3 head{feet.x, feet.y + 1.85f, feet.z};
        Vec3 sFeet = fnW2S(cam, feet);
        Vec3 sHead = fnW2S(cam, head);
        if (sFeet.z <= 0.1f || sHead.z <= 0.1f) continue;

        float fSw = static_cast<float>(sw);
        float fSh = static_cast<float>(sh);
        float feetNx = sFeet.x / fSw;
        float feetNy = 1.0f - (sFeet.y / fSh);
        float headNy = 1.0f - (sHead.y / fSh);

        float boxH = fabsf(feetNy - headNy);
        if (boxH < 0.05f) boxH = 0.05f;
        if (boxH > 0.30f) boxH = 0.30f;
        float boxW = boxH * 0.55f;
        float cx = feetNx;
        float cy = (feetNy + headNy) * 0.5f;

        if (aimOn && dist <= aimMaxDist) {
            float dcx = cx - 0.5f;
            float dcy = (cy - 0.5f) * (fSh / fSw);
            float fovDist = sqrtf(dcx * dcx + dcy * dcy);
            if (fovDist <= aimFov && fovDist < bestAimScore) {
                bestAimScore = fovDist;
                bestAimPos = feet;
                hasAimTarget = true;
            }
        }

        if (espOn && cx >= -0.1f && cx <= 1.1f && cy >= -0.1f && cy <= 1.1f) {
            int n = snprintf(item, sizeof(item),
                "%s{\"norm\":true,\"x\":%.4f,\"y\":%.4f,\"w\":%.4f,\"h\":%.4f,\"color\":\"#EF4444\",\"label\":\"HP %d [%dm]\"}",
                first ? "" : ",", cx, cy, boxW, boxH, static_cast<int>(hp), static_cast<int>(dist));
            if (n > 0) out.append(item, n);
            first = false;
        }
    }
    out += "]";
    if (espOn) sendBridgeLine(out);

    if (hasAimTarget && myTrns) {
        float ax = bestAimPos.x - myPos.x;
        float az = bestAimPos.z - myPos.z;
        float len = sqrtf(ax * ax + az * az);
        if (len > 0.05f) {
            auto fnSetFwd = reinterpret_cast<FnTrnsSetVec3>(g_il2cppBase + GP_TRNS_SET_FORWARD);
            fnSetFwd(myTrns, {ax / len, 0.0f, az / len});
        }
    }
}

void installGridpunkHooks(uintptr_t base) {
    g_il2cppBase = base;
    DobbyHook(reinterpret_cast<void*>(base + GP_LIVING_INIT_LOCAL),
              reinterpret_cast<void*>(hook_InitLocalPlayer),
              reinterpret_cast<void**>(&orig_InitLocalPlayer));
    DobbyHook(reinterpret_cast<void*>(base + GP_LIVING_UPDATE),
              reinterpret_cast<void*>(hook_LivingUpdate),
              reinterpret_cast<void**>(&orig_LivingUpdate));
    DobbyHook(reinterpret_cast<void*>(base + GP_TARGET_AIM_ASSIST),
              reinterpret_cast<void*>(hook_GetAimAssistTarget),
              reinterpret_cast<void**>(&orig_GetAimAssistTarget));
    DobbyHook(reinterpret_cast<void*>(base + GP_LIVING_TAKE_DAMAGE),
              reinterpret_cast<void*>(hook_TakeDamage),
              reinterpret_cast<void**>(&orig_TakeDamage));
    DobbyHook(reinterpret_cast<void*>(base + GP_LIVING_SRV_INFLICT),
              reinterpret_cast<void*>(hook_SrvInflict),
              reinterpret_cast<void**>(&orig_SrvInflict));
    DobbyHook(reinterpret_cast<void*>(base + GP_LIVING_SIM_INSTANT),
              reinterpret_cast<void*>(hook_SimInstant),
              reinterpret_cast<void**>(&orig_SimInstant));
    DobbyHook(reinterpret_cast<void*>(base + GP_LIVING_USE_ENERGY),
              reinterpret_cast<void*>(hook_UseEnergy),
              reinterpret_cast<void**>(&orig_UseEnergy));
    DobbyHook(reinterpret_cast<void*>(base + GP_ADS_AVAILABLE),
              reinterpret_cast<void*>(hook_AdAvailable),
              reinterpret_cast<void**>(&orig_AdAvailable));
    sendBridgeLine("LOG:[Gridpunk] Hooks v3 (60fps ESP + AimAssist) installed");
    LOGI("Gridpunk hooks v3 installed at base=0x%lx", static_cast<unsigned long>(base));
}
#endif

void* initThread(void*) {
    std::string pkg = readPkgName();
    LOGI("MaximMod init for pkg=%s", pkg.c_str());

#ifdef __aarch64__
    if (pkg.find("com.NeverGames.Gridpunk") != std::string::npos) {
        uintptr_t base = 0;
        for (int i = 0; i < 60; i++) {
            base = findLibBase("libil2cpp.so");
            if (base != 0) break;
            usleep(250000);
        }
        if (base != 0) {
            sleep(2);
            installGridpunkHooks(base);
        } else {
            sendBridgeLine("LOG:[Gridpunk] libil2cpp.so not found");
        }
    }
#endif
    return nullptr;
}

__attribute__((constructor))
void onMaximModLoad() {
    pthread_t t1{}, t2{};
    pthread_create(&t1, nullptr, bridgeThread, nullptr);
    pthread_detach(t1);
    pthread_create(&t2, nullptr, initThread, nullptr);
    pthread_detach(t2);
}

} // namespace
