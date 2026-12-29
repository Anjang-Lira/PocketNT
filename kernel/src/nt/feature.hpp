#pragma once
#include "../nt.hpp"

namespace pn {
// The configuration does not change while Windows runs: one stamp, which says that there is one (KUSER_SHARED_DATA has it too).
constexpr u64 kFeatureStamp = 1;
constexpr u32 kFeatureBuild = 26300;  // the first one with this layout that was seen: 26H2
NTSTATUS feature_query(u32 cls, u64 in, u32 in_len, u64 out, u32 len, u32* ret);
}  // namespace pn
