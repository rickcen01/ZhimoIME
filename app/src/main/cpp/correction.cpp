// SPDX-License-Identifier: Apache-2.0
#include "correction.h"
#include "fuzzy_pinyin.h"
#include "keyboard_typo.h"
#include "repeated_words.h"
#include "syllable_prefix.h"
#include <algorithm>
#include <cmath>
#include <cstring>
#include <string_view>
#include <unordered_set>

namespace {
char digit(char c) { return "22233344455566677778889999"[c - 'a']; }

float replacement(char a, char b, bool numeric) {
    if (numeric) {
        int x = a - '1', y = b - '1';
        return std::abs(x % 3 - y % 3) + std::abs(x / 3 - y / 3) == 1 ? 3.9f : 6.4f;
    }
    return sime::typing::Neighbors(a, b) ? 3.5f : sime::typing::DistantLetterReplacement;
}

struct Edge { int reading, edits; float penalty, estimate; };
struct Hypothesis {
    float cost; sime::Scorer::Pos pos; int edits, start, parent, reading;
    float typingCost;
};
}

int KeyboardEngine::Index::child(int parent, char key) const {
    for (int n = nodes[parent].child; n; n = nodes[n].sibling)
        if (nodes[n].key == key) return n;
    return 0;
}

void KeyboardEngine::Index::add(sime::TokenID id, const char* units, float prior, bool numeric) {
    int n = 0;
    for (auto p = units; *p; ++p) {
        if (*p == '\'') continue;
        char key = numeric ? digit(*p) : *p;
        int next = child(n, key);
        if (!next) {
            next = static_cast<int>(nodes.size());
            nodes.push_back({0, nodes[n].child, -1, key});
            nodes[n].child = next;
        }
        n = next;
    }
    readings.push_back({id, units, prior, nodes[n].first});
    nodes[n].first = static_cast<int>(readings.size()) - 1;
}

void KeyboardEngine::prepareCorrections() {
    auto& dict = KeyboardDictionary();
    const auto& scorer = KeyboardScorer();
    for (std::size_t i = 0; i < dict.EntryCount(sime::Dict::LetterPinyin); ++i) {
        auto entry = dict.GetEntry(sime::Dict::LetterPinyin, i);
        for (unsigned j = 0; j < entry.count; ++j) {
            auto [id, units] = entry.items[j];
            std::string_view code(units);
            if (code.empty() || code.size() > 48 || code.find_first_not_of("abcdefghijklmnopqrstuvwxyz'") != code.npos) continue;
            sime::Scorer::Pos next{};
            float prior = scorer.ScoreMove({}, id, next);
            letters_.add(id, units, prior, false);
            digits_.add(id, units, prior, true);
        }
    }
    // Children have higher node indices, so each subtree's depth is known in one reverse pass.
    for (auto it = letters_.nodes.rbegin(); it != letters_.nodes.rend(); ++it)
        for (int n = it->child; n; n = letters_.nodes[n].sibling)
            it->maxTail = std::max<int>(it->maxTail, letters_.nodes[n].maxTail + 1);
}

std::vector<sime::DecodeResult> KeyboardEngine::corrections(const std::string& input, bool numeric,
        const std::string& locked, const std::vector<sime::TokenID>& context) const {
    const int length = static_cast<int>(input.size());
    if (length < 4 || length > 48 || input.find_first_not_of(numeric ? "23456789" : "abcdefghijklmnopqrstuvwxyz") != input.npos) return {};
    // Map each digit to its letter in the explicitly confirmed syllables, including boundaries.
    std::vector<int> lockOffsets;
    std::string lockedDigits;
    for (int i = 0; i < static_cast<int>(locked.size()); ++i) {
        char c = locked[i];
        if (c == '\'') continue;
        if (!numeric || c < 'a' || c > 'z') return {};
        lockOffsets.push_back(i); lockedDigits += digit(c);
    }
    if (!input.starts_with(lockedDigits) || lockedDigits.size() >= input.size()) return {};
    int fixed = static_cast<int>(lockedDigits.size());
    const auto& index = numeric ? digits_ : letters_;
    const auto& scorer = KeyboardScorer();
    // For alphabetic input two mistakes can occur inside a single dictionary word.
    // Require at least six observed letters before considering that much ambiguity.
    bool doubleWord = !numeric && length >= 6;
    const int maxEdits = length >= 8 || doubleWord ? 2 : 1;
    constexpr int Beam = 10, SpanLimit = 14;
    // Once a word spends both edits, every following word must consume its exact spelling.
    // Mark those suffixes first so the typo search never branches into an unrepairable tail.
    std::vector<int> nextExactSuffix(length + 1, length);
    if (doubleWord) {
        for (int start = length - 1; start >= 0; --start) {
            nextExactSuffix[start] = nextExactSuffix[start + 1];
            int node = 0;
            for (int end = start + 1; end <= length; ++end) {
                node = index.child(node, input[end - 1]);
                if (!node) break;
                if (index.nodes[node].first >= 0 && nextExactSuffix[end] == end) {
                    nextExactSuffix[start] = start;
                    break;
                }
            }
        }
    }
    int interiorBudget = 1536;
    std::vector<std::vector<Hypothesis>> beam(length + 1);
    auto pos = scorer.StartPos();
    for (auto id : context) { sime::Scorer::Pos next{}; scorer.ScoreMove(pos, id, next); scorer.Back(next); pos = next; }
    beam[0].push_back({0, pos, 0, -1, -1, -1, 0});
    RepeatedWords repeats(numeric ? std::string_view{} : std::string_view(input));
    auto prefixes = KeyboardPrefixes();
    for (int start = 0; start < length; ++start) {
        if (beam[start].empty()) continue;
        std::vector<std::vector<Edge>> edges(length + 1);
        bool exactPrefix = std::any_of(beam[start].begin(), beam[start].end(),
                [](const Hypothesis& h) { return h.edits == 0; });
        auto record = [&](int node, int at, float penalty, int edits) {
            if (at <= start || !node || (edits && at - start < 2)) return;
            for (int r = index.nodes[node].first; r >= 0; r = index.readings[r].next) {
                const auto& reading = index.readings[r];
                if (start < fixed) {
                    std::string_view remaining(locked.data() + lockOffsets[start], locked.size() - lockOffsets[start]);
                    std::string_view units(reading.units);
                    // Both token boundaries and locked syllable boundaries must agree.
                    if (at <= fixed) {
                        if (!remaining.starts_with(units) || remaining.size() <= units.size() || remaining[units.size()] != '\'') continue;
                    } else if (!units.starts_with(remaining)) continue;
                }
                auto& group = edges[at];
                float estimate = reading.prior + penalty;
                if (group.size() == SpanLimit && estimate >= group.back().estimate) continue;
                auto old = std::find_if(group.begin(), group.end(), [&](const Edge& e) { return e.reading == r; });
                if (old != group.end()) { if (old->penalty <= penalty) continue; group.erase(old); }
                auto where = std::lower_bound(group.begin(), group.end(), estimate, [](const Edge& e, float x) { return e.estimate < x; });
                group.insert(where, {r, edits, penalty, estimate});
                if (group.size() > SpanLimit) group.pop_back();
            }
        };
        auto walk = [&](auto&& self, int node, int at, float penalty, int edits) -> void {
            if (edits == 2) {
                int minEnd = std::max(at, start + 6);
                bool whole = start == 0 && length - at <= index.nodes[node].maxTail;
                bool interior = minEnd <= length && exactPrefix && interiorBudget && penalty <= 8.4f &&
                        nextExactSuffix[minEnd] - at <= index.nodes[node].maxTail &&
                        (start > 0 || nextExactSuffix[minEnd] < length);
                if (!whole && !interior) return;
                if (interior) --interiorBudget;
                for (;;) {
                    if (at >= minEnd && ((whole && at == length) || (interior && nextExactSuffix[at] == at)))
                        record(node, at, penalty, edits);
                    if (at == length) return;
                    node = index.child(node, input[at++]);
                    if (!node) return;
                }
            }
            record(node, at, penalty, edits);
            if (at < length) {
                if (int exact = index.child(node, input[at])) self(self, exact, at + 1, penalty, edits);
            }
            if (at < fixed || edits == 2) return;
            if (edits == 1) {
                if (!doubleWord || start + 6 > length || !exactPrefix) return;
                int minEnd = std::max(at, start + 6);
                int earliest = interiorBudget ? nextExactSuffix[minEnd] : length;
                if ((start && !interiorBudget) || earliest - at > index.nodes[node].maxTail + 1) return;
            }
            if (at + 1 < length && input[at] != input[at + 1]) {
                int a = index.child(node, input[at + 1]);
                if (a) if (int b = index.child(a, input[at])) self(self, b, at + 2, penalty + 2.1f, edits + 1);
            }
            // A key may arrive two positions early or late as three fingers roll across
            // the keyboard. One rotation preserves all three keys in their local window.
            if (!numeric && length >= 5 && at + 2 < length && input[at] != input[at + 2]) {
                char a = input[at], b = input[at + 1], c = input[at + 2];
                if (a != b && b != c) {
                    auto rotation = [&](char first, char second, char third) {
                        int n = index.child(node, first);
                        if (n) n = index.child(n, second);
                        if (n) n = index.child(n, third);
                        if (n) self(self, n, at + 3, penalty + 3.2f, edits + 1);
                    };
                    rotation(b, c, a);
                    rotation(c, a, b);
                }
            }
            if (at < length) {
                bool duplicate = (at > start && input[at - 1] == input[at]) || (at + 1 < length && input[at + 1] == input[at]);
                self(self, node, at + 1, penalty + (duplicate ? 1.9f : 4.3f), edits + 1);
            }
            for (int n = index.nodes[node].child; n; n = index.nodes[n].sibling) {
                char key = index.nodes[n].key;
                float missing = numeric ? 4.1f : sime::typing::Omitted(index.nodes[node].key, key);
                self(self, n, at, penalty + missing, edits + 1);
                if (at < length && key != input[at]) self(self, n, at + 1,
                        penalty + replacement(key, input[at], numeric), edits + 1);
            }
        };
        walk(walk, 0, start, 0, 0);
        auto block = repeats.distinctBlockAt(start);
        if (!block.empty()) {
            for (const Edge& edge : edges[start + block.size()]) {
                if (edge.edits > 1) continue;
                const auto& word = index.readings[edge.reading];
                repeats.observe(block, word.token, word.units, edge.penalty);
            }
            if (prefixes) for (const auto& word : prefixes->MatchFuzzyReadings(block))
                repeats.observe(block, word.id, word.pieces, word.penalty);
        }
        for (int end = start + 1; end <= length; ++end) for (const auto& edge : edges[end]) {
            const auto& reading = index.readings[edge.reading];
            auto& out = beam[end];
            for (int p = 0; p < static_cast<int>(beam[start].size()); ++p) {
                const auto& previous = beam[start][p];
                int edits = previous.edits + edge.edits;
                if (edits > maxEdits) continue;
                sime::Scorer::Pos next{};
                float cost = previous.cost + scorer.ScoreMove(previous.pos, reading.token, next) + edge.penalty;
                if (out.size() == Beam && cost >= out.back().cost) continue;
                scorer.Back(next);
                auto duplicate = std::find_if(out.begin(), out.end(), [&](const Hypothesis& h) {
                    return h.start == start && h.parent == p && index.readings[h.reading].token == reading.token;
                });
                if (duplicate != out.end()) { if (duplicate->cost <= cost) continue; out.erase(duplicate); }
                auto where = std::lower_bound(out.begin(), out.end(), cost, [](const Hypothesis& h, float x) { return h.cost < x; });
                out.insert(where, {cost, next, edits, start, p, edge.reading, previous.typingCost + edge.penalty});
                if (out.size() > Beam) out.pop_back();
            }
        }
    }
    std::vector<sime::DecodeResult> result;
    for (const auto& tail : beam[length]) {
        if (!tail.edits) continue;
        std::vector<const Reading*> path;
        for (auto h = &tail; h->reading >= 0; h = &beam[h->start][h->parent]) path.push_back(&index.readings[h->reading]);
        sime::DecodeResult c; sime::Scorer::Pos next{};
        c.score = -(tail.cost + scorer.ScoreMove(tail.pos, sime::NotToken, next)); c.cnt = length;
        for (auto it = path.rbegin(); it != path.rend(); ++it) {
            c.text += TokenText((*it)->token); if (!c.units.empty()) c.units += '\'';
            c.units += (*it)->units; c.tokens.push_back((*it)->token);
        }
        // The beam can join a mistyped dictionary word to an otherwise exact
        // sentence. Validate the entire reported pronunciation, including all
        // intervening boundaries, before replacing the generic edit cost.
        if (!numeric && path.size() > 1) {
            float phoneticCost = sime::typing::FuzzyCost(input, c.units);
            if (phoneticCost > 0) {
                c.score += tail.typingCost - std::min(tail.typingCost, phoneticCost);
                c.repair_kind = sime::RepairKind::Phonetic;
            }
        }
        result.push_back(std::move(c));
    }
    if (!numeric && prefixes) {
        auto appendWord = [&](const auto& match, sime::RepairKind kind) {
            sime::Scorer::Pos word{}, stop{};
            double cost = scorer.ScoreMove(pos, match.id, word) + match.penalty;
            scorer.Back(word);
            cost += scorer.ScoreMove(word, sime::NotToken, stop);
            result.push_back({TokenText(match.id), match.pieces, {match.id}, -cost, input.size(), kind});
        };
        if (doubleWord) for (const auto& match : prefixes->MatchCorrectedPrefixes(input))
            appendWord(match, sime::RepairKind::Generic);
        for (const auto& match : prefixes->MatchFuzzyReadings(input))
            appendWord(match, sime::RepairKind::Phonetic);
    }
    repeats.append(*this, pos, result);
    std::stable_sort(result.begin(), result.end(), [](const auto& a, const auto& b) { return a.score > b.score; });
    if (!numeric) {
        // Several channels can describe exactly the same reading. Carry the best
        // score and the strongest corroborating evidence into the Java merger.
        std::size_t kept = 0;
        for (std::size_t i = 0; i < result.size(); ++i) {
            auto stop = result.begin() + static_cast<std::ptrdiff_t>(kept);
            auto old = std::find_if(result.begin(), stop, [&](const auto& c) {
                return c.text == result[i].text && c.units == result[i].units;
            });
            if (old != stop) {
                old->repair_kind = std::max(old->repair_kind, result[i].repair_kind);
            } else {
                if (kept != i) result[kept] = std::move(result[i]);
                ++kept;
            }
        }
        result.resize(kept);
        RerankTiedPinyinRepairs(result);
    }
    return result;
}
