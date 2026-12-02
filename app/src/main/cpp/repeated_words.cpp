// SPDX-License-Identifier: Apache-2.0
#include "repeated_words.h"
#include "keyboard_typo.h"
#include <algorithm>
#include <cmath>
#include <limits>

namespace {
// Distance zero, one substitution, one insertion/deletion, or one adjacent swap.
// This only locates a possible repeat. Each block must later match the same
// complete dictionary word and reading through the normal keyboard error model.
int difference(std::string_view a, std::string_view b) {
    if (a.size() > b.size()) std::swap(a, b);
    if (b.size() > a.size() + 1) return 2;
    std::size_t i = 0;
    while (i < a.size() && a[i] == b[i]) ++i;
    if (i == a.size()) return static_cast<int>(b.size() - a.size());
    if (a.size() < b.size()) return a.substr(i) == b.substr(i + 1) ? 1 : 2;
    if (a.substr(i + 1) == b.substr(i + 1)) return 1;
    return i + 1 < a.size() && a[i] == b[i+1] && a[i+1] == b[i] && a.substr(i+2) == b.substr(i+2) ? 1 : 2;
}
}

RepeatedWords::RepeatedWords(std::string_view input) {
    // Restrict the partition search to near-equal blocks. At 48 keys there
    // are still at most three candidate widths for each internal boundary.
    const auto length = static_cast<int>(input.size());
    if (length < 6 || length > 48) return;
    int best = 3;
    for (int count : {3, 2}) {
        int width = length / count;
        for (int a = std::max(3, width-1); a <= width+1; ++a) {
            int minB = count == 2 ? length-a : std::max(3, width-1);
            int maxB = count == 2 ? length-a : width+1;
            for (int b = minB; b <= maxB; ++b) {
                int c = length-a-b;
                if (b < 3 || std::abs(a-b) > 1 || (count == 3 && (c < 3 || std::abs(a-c) > 1))) continue;
                auto first = input.substr(0, a), second = input.substr(a, b), third = input.substr(a+b);
                int diff = difference(first, second);
                if (diff > 1) continue;
                if (count == 3) {
                    int last = difference(first, third);
                    if (last > 1) continue;
                    diff += last;
                }
                if (diff < best) {
                    best = diff;
                    blocks_ = {first, second, third};
                    if (diff == 0) return;
                }
            }
        }
    }
}

std::string_view RepeatedWords::distinctBlockAt(std::size_t offset) const {
    std::size_t start = 0;
    for (auto it = blocks_.begin(); it != blocks_.end() && !it->empty(); ++it) {
        if (start == offset && std::find(blocks_.begin(), it, *it) == it) return *it;
        start += it->size();
    }
    return {};
}

void RepeatedWords::observe(std::string_view block, sime::TokenID token, const char* reading, float penalty) {
    std::string_view pronunciation(reading);
    if (pronunciation.find('\'') == pronunciation.npos) return;
    auto word = std::find_if(words_.begin(), words_.end(), [&](const Word& w) {
        return w.token == token && w.reading == pronunciation;
    });
    if (word == words_.end()) {
        constexpr float missing = std::numeric_limits<float>::infinity();
        words_.push_back({token, pronunciation, {missing, missing, missing}});
        word = words_.end() - 1;
    }
    for (std::size_t i = 0; i < blocks_.size(); ++i)
        if (blocks_[i] == block) word->costs[i] = std::min(word->costs[i], penalty);
}

void RepeatedWords::append(const sime::Sime& engine, sime::Scorer::Pos context,
        std::vector<sime::DecodeResult>& out) const {
    const auto& scorer = engine.KeyboardScorer();
    const std::size_t count = blocks_.back().empty() ? 2 : 3;
    for (const auto& word : words_) {
        auto pos = context;
        double cost = 0, error = 0;
        for (std::size_t i = 0; i < count; ++i) {
            if (!std::isfinite(word.costs[i])) { error = 0; break; }
            // Identical misspellings of the same word in one utterance are
            // correlated. Unrelated slips still pay their own full cost.
            auto end = blocks_.begin() + static_cast<std::ptrdiff_t>(i);
            bool sameInput = std::find(blocks_.begin(), end, blocks_[i]) != end;
            bool localError = word.costs[i] < sime::typing::DistantLetterReplacement;
            error += word.costs[i] * (sameInput && localError ? 0.35 : 1.0);
            sime::Scorer::Pos next{};
            cost += scorer.ScoreMove(pos, word.token, next);
            scorer.Back(next); pos = next;
        }
        if (error == 0) continue;
        sime::Scorer::Pos stop{};
        sime::DecodeResult candidate;
        candidate.repair_kind = sime::RepairKind::Repetition;
        candidate.score = -(cost + scorer.ScoreMove(pos, sime::NotToken, stop) + error);
        std::string text = engine.TokenText(word.token);
        for (std::size_t i = 0; i < count; ++i) {
            if (i) candidate.units += '\'';
            candidate.text += text;
            candidate.units += word.reading;
            candidate.tokens.push_back(word.token);
            candidate.cnt += blocks_[i].size();
        }
        out.push_back(std::move(candidate));
    }
}
