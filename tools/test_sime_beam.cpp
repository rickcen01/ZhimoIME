// SPDX-License-Identifier: Apache-2.0
// From the repository root on a C++20 host, compile state.cc with this file:
// c++ -std=c++20 -O2 -Ithird_party/sime/include third_party/sime/src/state.cc tools/test_sime_beam.cpp -o /path/to/work/test_sime_beam
// Run the resulting test_sime_beam executable. No model files are needed.
#include "state.h"

#include <algorithm>
#include <cstdint>
#include <iostream>
#include <map>
#include <random>
#include <utility>
#include <vector>

int main() {
    constexpr std::size_t beam_size = 48;
    std::mt19937 rng(13843917);
    unsigned checks = 0;
    for (const unsigned per_bucket : {1u, 2u, 5u, 10u, 48u}) {
        for (unsigned run = 0; run < 10; ++run) {
            sime::NetStates beam;
            beam.SetMaxTop(per_bucket);
            using Item = std::pair<double, std::uint32_t>;  // cost, language-model state
            std::map<std::uint32_t, std::vector<Item>> buckets;
            for (unsigned step = 0; step < 500; ++step) {
                const auto index = static_cast<std::uint32_t>(rng() % 71);
                // Unique costs make the reference independent of equal-score tie order.
                const double cost = static_cast<double>(rng() % 10000) + step / 1024.0;
                beam.Insert({cost, 0, {1, index}, nullptr, 0});
                auto& bucket = buckets[index];
                bucket.emplace_back(cost, index);
                std::sort(bucket.begin(), bucket.end());
                if (bucket.size() > per_bucket) bucket.pop_back();

                std::vector<Item> expected;
                for (const auto& [_, entries] : buckets) {
                    expected.insert(expected.end(), entries.begin(), entries.end());
                }
                std::sort(expected.begin(), expected.end());
                if (expected.size() > beam_size) expected.resize(beam_size);
                std::vector<Item> actual;
                for (const auto& state : beam.GetStates()) {
                    actual.emplace_back(state.score, state.pos.index);
                }
                if (actual != expected) {
                    std::cerr << "Beam mismatch at capacity " << per_bucket
                              << ", run " << run << ", insertion " << step << '\n';
                    return 1;
                }
                ++checks;
            }
        }
    }
    std::cout << checks << " beam states matched the sorted reference\n";
}
