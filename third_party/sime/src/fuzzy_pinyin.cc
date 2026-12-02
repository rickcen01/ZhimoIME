// SPDX-License-Identifier: Apache-2.0
#include "fuzzy_pinyin.h"
#include "syllable_prefix.h"
#include <algorithm>
#include <string>

namespace sime {
namespace {
enum class Change { None, AddH, DropH, AddG, DropG, NForL, LForN };
struct Alignment {
    Change change = Change::None;
    unsigned count = 0;
    float cost = 0;
};

bool nasalFinal(std::string_view s) {
    return s.ends_with("an") || s.ends_with("en") || s.ends_with("in");
}

// All transformations apply to one canonical dictionary syllable. Both
// spellings have to be real syllables, including when the result is ambiguous.
template <class Next>
void matchSyllable(std::string_view rest, std::string_view canonical, Alignment state, Next next) {
    if (canonical.empty() || canonical.size() > 6 || rest.empty()) return;
    char first = canonical.front();
    if (first != rest.front() && !((first == 'n' && rest.front() == 'l') ||
                                   (first == 'l' && rest.front() == 'n'))) return;
    std::string syllable(canonical);
    if (!Dict::IsKnownPinyin(syllable)) return;
    if (rest.starts_with(canonical)) next(canonical.size(), state);
    if (state.count == 3) return;

    auto accept = [&](const std::string& observed, Change change, float initial_cost) {
        if (state.change != Change::None && state.change != change) return;
        if (rest.starts_with(observed) && Dict::IsKnownPinyin(observed))
            next(observed.size(), Alignment{change, state.count + 1,
                    state.cost + (state.count ? 1.25f : initial_cost)});
    };
    if (first == 'c' || first == 's' || first == 'z') {
        auto observed = syllable;
        bool h = syllable.size() > 1 && syllable[1] == 'h';
        if (h) observed.erase(1, 1);
        else observed.insert(1, 1, 'h');
        accept(observed, h ? Change::DropH : Change::AddH, 2.35f);
    } else if (first == 'n' || first == 'l') {
        auto observed = syllable;
        observed[0] = first == 'n' ? 'l' : 'n';
        accept(observed, first == 'n' ? Change::LForN : Change::NForL, 3.15f);
    }
    if (nasalFinal(canonical)) {
        syllable.push_back('g');
        accept(syllable, Change::AddG, 2.65f);
    } else if (canonical.back() == 'g' && nasalFinal(canonical.substr(0, canonical.size() - 1))) {
        syllable.pop_back();
        accept(syllable, Change::DropG, 2.65f);
    }
}
}

float typing::FuzzyCost(std::string_view typed, std::string_view segmented_reading) {
    if (typed.empty() || typed.size() > 48 || segmented_reading.empty() || segmented_reading.size() > 80) return 0;
    float best = 0;
    auto visit = [&](auto&& self, std::string_view rest, std::string_view reading, Alignment state) -> void {
        auto boundary = reading.find('\'');
        matchSyllable(rest, reading.substr(0, boundary), state, [&](std::size_t length, Alignment next) {
            if (boundary != reading.npos) self(self, rest.substr(length), reading.substr(boundary + 1), next);
            else if (length == rest.size() && next.count && (!best || next.cost < best)) best = next.cost;
        });
    };
    visit(visit, typed, segmented_reading, {});
    return best;
}

std::vector<SyllablePrefixIndex::Match> SyllablePrefixIndex::MatchFuzzyReadings(std::string_view input) const {
    std::vector<Match> best;
    if (input.size() < 4 || input.size() > 48 || input.find_first_not_of("abcdefghijklmnopqrstuvwxyz") != input.npos)
        return best;
    constexpr unsigned budget = 640, homophones = 16, keep = 16;
    unsigned visited = 0;
    auto visit = [&](auto&& self, const Node& parent, std::size_t at, unsigned depth, Alignment state) -> void {
        if (at == input.size()) {
            if (depth < 2 || state.count == 0) return;
            for (auto w = parent.first_word; w < std::min(parent.end_word, parent.first_word + homophones); ++w) {
                const auto& r = readings_[w];
                Match hit{r.id, r.pieces, state.cost, r.prior + state.cost};
                if (best.size() == keep && hit.estimate >= best.back().estimate) break;
                auto same = std::find_if(best.begin(), best.end(), [&](const Match& old) { return old.id == hit.id; });
                if (same != best.end()) {
                    if (same->estimate <= hit.estimate) continue;
                    best.erase(same);
                }
                auto place = std::lower_bound(best.begin(), best.end(), hit.estimate,
                        [](const Match& old, float score) { return old.estimate < score; });
                best.insert(place, hit);
                if (best.size() > keep) best.pop_back();
            }
            return;
        }
        if (parent.first_child == parent.end_child || visited >= budget) return;
        const auto rest = input.substr(at);
        const auto end = nodes_.begin() + parent.end_child;
        auto visitInitial = [&](char initial) {
            auto child = std::lower_bound(nodes_.begin() + parent.first_child, end, initial,
                    [](const Node& node, char c) { return node.syllable.front() < c; });
            for (; child != end && child->syllable.front() == initial && visited < budget; ++child) {
                ++visited;
                matchSyllable(rest, child->syllable, state, [&](std::size_t length, Alignment next) {
                    self(self, *child, at + length, depth + 1, next);
                });
            }
        };
        visitInitial(rest.front());
        if (rest.front() == 'n' && (state.change == Change::None || state.change == Change::NForL)) visitInitial('l');
        if (rest.front() == 'l' && (state.change == Change::None || state.change == Change::LForN)) visitInitial('n');
    };
    visit(visit, nodes_.front(), 0, 0, {});
    return best;
}
}  // namespace sime
