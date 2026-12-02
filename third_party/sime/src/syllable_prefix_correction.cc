// SPDX-License-Identifier: Apache-2.0
#include "syllable_prefix.h"
#include "keyboard_typo.h"
#include <algorithm>

namespace sime {
std::vector<SyllablePrefixIndex::Match>
SyllablePrefixIndex::MatchCorrectedPrefixes(std::string_view input) const {
    if (input.size() < 6 || input.size() > 32 ||
            input.find_first_not_of("abcdefghijklmnopqrstuvwxyz") != input.npos) return {};
    constexpr unsigned budget = 1536, homophones = 12, keep = 16;
    unsigned visited = 0;
    std::vector<Match> best;
    best.reserve(keep + 1);
    // Require evidence of both operations in separate syllables. The mistyped syllable
    // has a correct first letter and at least three typed letters. No edits to initials.
    auto visit = [&](auto&& self, const Node& parent, std::size_t at, float short_cost, float typo_cost) -> void {
        if (at == input.size()) {
            if (short_cost == 0 || typo_cost == 0) return;
            float penalty = short_cost + typo_cost + 1.25f;
            for (auto w = parent.first_word; w < std::min(parent.end_word, parent.first_word + homophones); ++w) {
                const auto& r = readings_[w];
                Match hit{r.id, r.pieces, penalty, r.prior + penalty};
                // Homophones at this terminal are ordered by prior, so later hits cannot
                // enter the shortlist once even this hit is below the cutoff.
                if (best.size() == keep && hit.estimate >= best.back().estimate) break;
                auto same = std::find_if(best.begin(), best.end(), [&](const Match& old) { return old.id == hit.id; });
                if (same != best.end()) {
                    if (same->estimate <= hit.estimate) continue;
                    best.erase(same);
                }
                auto rank = std::lower_bound(best.begin(), best.end(), hit.estimate,
                        [](const Match& old, float score) { return old.estimate < score; });
                best.insert(rank, hit);
                if (best.size() > keep) best.pop_back();
            }
            return;
        }
        const auto rest = input.substr(at);
        const auto end = nodes_.begin() + parent.end_child;
        auto child = std::lower_bound(nodes_.begin() + parent.first_child, end, rest.front(),
                [](const Node& node, char c) { return node.syllable.front() < c; });
        for (; child != end && child->syllable.front() == rest.front() && visited < budget; ++child) {
            ++visited;
            auto syllable = child->syllable;
            const std::size_t n = syllable.size();
            std::size_t common = 1;
            while (common < n && common < rest.size() && syllable[common] == rest[common]) ++common;
            if (typo_cost == 0 && n >= 3 && rest.size() >= 3 && common < n) {
                auto after = syllable.substr(common + 1);
                if (rest.size() >= n) {
                    if (common + 1 < n && rest[common] == syllable[common+1] &&
                            rest[common+1] == syllable[common] && rest.substr(common+2).starts_with(syllable.substr(common+2)))
                        self(self, *child, at + n, short_cost, 2.1f);
                    if (typing::Neighbors(syllable[common], rest[common]) && rest.substr(common+1).starts_with(after))
                        self(self, *child, at + n, short_cost, 3.5f);
                }
                if (n >= 4 && common + 1 < n && rest.substr(common).starts_with(after))
                    self(self, *child, at + n - 1, short_cost, typing::Omitted(syllable[common-1], syllable[common]));
                if (rest.size() > n && rest[common] == rest[common-1] &&
                        rest.substr(common+1).starts_with(syllable.substr(common)))
                    self(self, *child, at + n + 1, short_cost, 1.9f);
            }
            for (std::size_t k = common; k > 0; --k) {
                float cost = short_cost;
                if (k < n) cost += (cost == 0 ? 2.0f : 0.45f) + 0.16f * static_cast<float>(n - k);
                self(self, *child, at + k, cost, typo_cost);
            }
        }
    };
    visit(visit, nodes_.front(), 0, 0, 0);
    return best;
}
}  // namespace sime
