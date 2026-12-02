// SPDX-License-Identifier: Apache-2.0
#include "syllable_prefix.h"
#include <algorithm>
#include <cstring>

namespace sime {

SyllablePrefixIndex::SyllablePrefixIndex(const Dict& dict, const Scorer& scorer) {
    for (uint32_t i = 0; i < dict.EntryCount(Dict::LetterPinyin); ++i) {
        auto entry = dict.GetEntry(Dict::LetterPinyin, i);
        for (uint32_t j = 0; j < entry.count; ++j) {
            auto [id, pieces] = entry.items[j];
            std::string_view code(pieces);
            if (code.empty() || code.size() > 80 || code.front() == '\'' || code.back() == '\'' ||
                code.find("''") != code.npos || code.find_first_not_of("abcdefghijklmnopqrstuvwxyz'") != code.npos) continue;
            Scorer::Pos next{};
            readings_.push_back({pieces, id, static_cast<float>(scorer.ScoreMove({}, id, next))});
        }
    }
    std::sort(readings_.begin(), readings_.end(), [](const Reading& a, const Reading& b) {
        int order = std::strcmp(a.pieces, b.pieces);
        if (order != 0) return order < 0;
        if (a.prior != b.prior) return a.prior < b.prior;
        return a.id < b.id;
    });
    readings_.erase(std::unique(readings_.begin(), readings_.end(), [](const Reading& a, const Reading& b) {
        return a.id == b.id && std::strcmp(a.pieces, b.pieces) == 0;
    }), readings_.end());
    readings_.shrink_to_fit();
    nodes_.reserve(readings_.size());
    nodes_.push_back({{}, 0, static_cast<uint32_t>(readings_.size())});
    BuildChildren(0, 0);
}

void SyllablePrefixIndex::BuildChildren(uint32_t parent, std::size_t offset) {
    uint32_t begin = nodes_[parent].first_word;
    const uint32_t end = nodes_[parent].end_word;
    while (begin < end && readings_[begin].pieces[offset] == '\0') ++begin;
    nodes_[parent].end_word = begin;
    if (begin == end) return;
    if (parent != 0) ++offset;  // skip the mapped apostrophe between syllables
    const auto first = static_cast<uint32_t>(nodes_.size());
    while (begin < end) {
        const char* head = readings_[begin].pieces + offset;
        const std::size_t length = std::strcspn(head, "'");
        uint32_t next = begin + 1;
        while (next < end) {
            const char* other = readings_[next].pieces + offset;
            if (std::strncmp(head, other, length) != 0 || (other[length] != '\0' && other[length] != '\'')) break;
            ++next;
        }
        nodes_.push_back({{head, length}, begin, next});
        begin = next;
    }
    const auto last = static_cast<uint32_t>(nodes_.size());
    nodes_[parent].first_child = first;
    nodes_[parent].end_child = last;
    for (uint32_t child = first; child < last; ++child)
        BuildChildren(child, offset + nodes_[child].syllable.size());
}

std::vector<std::vector<SyllablePrefixIndex::Match>>
SyllablePrefixIndex::MatchPrefixes(std::string_view input) const {
    constexpr unsigned homophones = 32, per_span = 32;
    constexpr unsigned node_budget = 4096;
    std::vector<std::vector<Match>> spans(input.size() + 1);
    unsigned visited = 0;
    auto visit = [&](auto&& self, const Node& parent, std::size_t at, float cost) -> void {
        if (at == input.size() || parent.first_child == parent.end_child || visited >= node_budget) return;
        if (input[at] == '\'') {
            if (at == 0 || ++at == input.size()) return;
        }
        const auto end = nodes_.begin() + parent.end_child;
        auto first = std::lower_bound(nodes_.begin() + parent.first_child, end, input[at],
                [](const Node& node, char c) { return node.syllable.front() < c; });
        for (auto it = first; it != end && it->syllable.front() == input[at] && visited < node_budget; ++it) {
            ++visited;
            const auto syl = it->syllable;
            for (std::size_t n = 1; n <= syl.size() && at + n <= input.size(); ++n) {
                if (syl[n-1] != input[at+n-1]) break;
                const std::size_t tail = at + n;
                float mismatch = cost;
                if (n < syl.size()) {
                    // Compressing initials is intentional. Moderately favor better-specified syllables.
                    mismatch += (cost == 0 ? 2.0f : 0.45f) + 0.16f * static_cast<float>(syl.size() - n);
                }
                if (mismatch != 0) {
                    auto& out = spans[tail];
                    const auto limit = std::min(it->end_word, it->first_word + homophones);
                    for (auto w = it->first_word; w < limit; ++w) {
                        const auto& reading = readings_[w];
                        out.push_back({reading.id, reading.pieces, mismatch, reading.prior + mismatch});
                    }
                }
                self(self, *it, tail, mismatch);
            }
        }
    };
    visit(visit, nodes_.front(), 0, 0);
    for (auto& span : spans) {
        std::sort(span.begin(), span.end(), [](const Match& a, const Match& b) {
            if (a.estimate != b.estimate) return a.estimate < b.estimate;
            return a.id < b.id;
        });
        std::size_t count = 0;
        for (auto match : span) {
            auto stop = span.begin() + static_cast<std::ptrdiff_t>(count);
            if (std::any_of(span.begin(), stop, [&](const Match& other) { return other.id == match.id; })) continue;
            span[count++] = match;
            if (count == per_span) break;
        }
        span.resize(count);
    }
    return spans;
}

}  // namespace sime
