// SPDX-License-Identifier: Apache-2.0
#pragma once
#include <array>
#include <cstdlib>
#include <string_view>
#include <utility>

namespace sime::typing {
inline constexpr float DistantLetterReplacement = 6.0f;
// Positions in hundredths of one QWERTY key width, including row offsets.
inline bool Neighbors(char a, char b) {
    static constexpr auto positions = [] {
        constexpr std::string_view rows[]{"qwertyuiop", "asdfghjkl", "zxcvbnm"};
        std::array<std::pair<int,int>,26> keys{};
        for (std::size_t i = 0; i < 3; ++i)
            for (std::size_t j = 0; j < rows[i].size(); ++j)
                keys[static_cast<std::size_t>(rows[i][j] - 'a')] =
                    {static_cast<int>(100 * j + 38 * i), static_cast<int>(i)};
        return keys;
    }();
    auto x = positions[static_cast<std::size_t>(a - 'a')];
    auto y = positions[static_cast<std::size_t>(b - 'a')];
    return std::abs(x.first - y.first) <= 115 && std::abs(x.second - y.second) <= 1;
}

inline float Omitted(char previous, char key) {
    if (previous == key) return 2.4f;
    if ((key == 'h' && (previous == 'z' || previous == 'c' || previous == 's')) ||
            (key == 'g' && previous == 'n')) return 3.3f;
    return 4.1f;
}
}  // namespace sime::typing
