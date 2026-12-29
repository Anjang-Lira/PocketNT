// Windows' feature configuration: which of the features that its programs carry are on.
//
// A component has a built-in state for each of its features. What an edition of Windows ships with is in the registry, under
// Control\FeatureManagement\Overrides\<priority>\<name>, and the highest priority wins. The kernel merges this once and hands
// it out as sections with a sorted table, which ntdll searches (RtlQueryFeatureConfiguration). Without it every component
// falls back to its built-in states, and two of them may disagree about a feature that they share.
#include <sys/mman.h>
#include <sys/syscall.h>
#include <unistd.h>

#include <algorithm>
#include <bit>
#include <chrono>
#include <map>

#include "../image.hpp"
#include "../nt.hpp"
#include "../log.hpp"
#include "../registry.hpp"
#include "../syscall.hpp"
#include "feature.hpp"

namespace pn {

namespace {

struct Feature {  // RTL_FEATURE_CONFIGURATION as of 26H2; before, it had 12 bytes
    u32 id;
    u32 flags;  // Priority:4, EnabledState:2, IsWexpConfiguration:1, HasSubscriptions:1, Variant:6, VariantPayloadKind:2
    u32 payload;
    u32 more;  // 0
};
static_assert(sizeof(Feature) == 16);

// The keys are not named after the number of the feature itself.
u32 number_of(u32 name) {
    return __builtin_bswap32(std::rotr(name ^ 0x833EA8FFu, 1) ^ 0x8FB23D4Fu) ^ 0x74161A4Eu;
}

bool number(const std::u16string& s, u32& out) {
    u64 v = 0;
    if (s.empty() || s.size() > 10) return false;
    for (char16_t c : s) {
        if (c < u'0' || c > u'9') return false;
        v = v * 10 + (c - u'0');
    }
    out = static_cast<u32>(v);
    return v <= 0xFFFFFFFFu;
}

std::vector<Feature> read() {
    RegistryLock lk;
    std::map<u32, Feature> all;
    std::shared_ptr<RegNode> top;
    if (!nt_success(reg_open(u"\\REGISTRY\\MACHINE\\SYSTEM\\CurrentControlSet\\Control\\FeatureManagement\\Overrides", false, top))) return {};
    reg_load(*top);
    for (auto& level : top->kids) {
        u32 priority;
        if (level->deleted || !number(level->name, priority) || priority > 15) continue;
        reg_load(*level);
        for (auto& key : level->kids) {
            u32 name;
            if (key->deleted || !number(key->name, name)) continue;
            auto value = [&](const char16_t* what) -> u32 {
                const RegValue* v = reg_value(*key, what);
                return v && v->type == reg::REG_DWORD && v->data.size() == 4 ? *reinterpret_cast<const u32*>(v->data.data()) : 0;
            };
            Feature f{number_of(name), 0, value(u"VariantPayload"), 0};
            f.flags = priority | (value(u"EnabledState") & 3) << 4 | (value(u"EnabledStateOptions") & 1) << 6 | (value(u"Variant") & 63) << 8 |
                      (value(u"VariantPayloadKind") & 3) << 14;
            auto [at, fresh] = all.try_emplace(f.id, f);
            if (!fresh && (at->second.flags & 15) < priority) at->second = f;
        }
    }
    std::vector<Feature> out;
    out.reserve(all.size());
    for (auto& [id, f] : all) out.push_back(f);
    return out;
}

struct Table {
    std::vector<Feature> features;
    std::shared_ptr<Section> section;
    u64 size = 0;
};

const Table& table() {
    static const Table t = [] {
        Table t;
        const auto began = std::chrono::steady_clock::now();
        t.features = read();
        const u32 n = static_cast<u32>(t.features.size());
        const size_t bytes = sizeof(Feature) * n;
        t.size = 4 + bytes;
        auto sec = std::make_shared<Section>();
        sec->size = align_up(t.size, 0x1000);
        sec->prot = PAGE_READONLY;
        sec->attrs = SEC_COMMIT;
        sec->fd = static_cast<int>(syscall(SYS_memfd_create, "features", MFD_CLOEXEC));
        if (sec->fd < 0 || ftruncate(sec->fd, static_cast<off_t>(sec->size)) != 0 || pwrite(sec->fd, &n, 4, 0) != 4 ||
            pwrite(sec->fd, t.features.data(), bytes, 4) != static_cast<ssize_t>(bytes))
            return Table{};
        t.section = sec;
        PN_INFO("[feature] %u configured, read in %lld us", n,
                static_cast<long long>(std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now() - began).count()));
        return t;
    }();
    return t;
}

}  // namespace

NTSTATUS feature_query(u32 cls, u64 in, u32 in_len, u64 out, u32 len, u32* ret) {
    const Table& t = table();
    if (cls == 0xD2) {  // SystemFeatureConfigurationInformation: {type, id} -> {change stamp, RTL_FEATURE_CONFIGURATION}
        if (in_len < 8) return st::INFO_LENGTH_MISMATCH;
        if (ret) *ret = 24;
        if (len < 24) return st::INFO_LENGTH_MISMATCH;
        const u32 id = *gp<u32>(in + 4);
        const auto at = std::lower_bound(t.features.begin(), t.features.end(), id, [](const Feature& f, u32 want) { return f.id < want; });
        if (at == t.features.end() || at->id != id) return st::NOT_FOUND;
        *gp<u64>(out) = kFeatureStamp;
        std::memcpy(gp<void>(out + 8), &*at, 16);
        return st::SUCCESS;
    }
    // SystemFeatureConfigurationSectionInformation: the change stamps that the caller has -> the overall stamp, and
    // {stamp, section, size} for each kind of configuration (that of the start, that of now, and two that are
    // empty here: features that belong to a group, and those that an organization holds back).
    const u32 kinds = len >= 8 ? (len - 8) / 24 : 0;
    if (kinds != 4) return st::INFO_LENGTH_MISMATCH;
    if (!t.section) return st::NOT_SUPPORTED;
    std::memset(gp<void>(out), 0, len);
    *gp<u64>(out) = kFeatureStamp;
    for (u32 k = 0; k < 2; ++k) {
        const u64 at = out + 8 + 24 * k;
        if (in_len >= 8 * (k + 1) && *gp<u64>(in + 8 * k) == kFeatureStamp) continue;  // it has this one
        *gp<u64>(at) = kFeatureStamp;
        *gp<u64>(at + 8) = handles().insert(t.section, 4);  // SECTION_MAP_READ
        *gp<u64>(at + 16) = t.size;
    }
    if (ret) *ret = len;
    return st::SUCCESS;
}

}  // namespace pn
