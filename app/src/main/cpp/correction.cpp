// SPDX-License-Identifier: Apache-2.0
#include "correction.h"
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
    static constexpr std::string_view rows[] = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    auto position = [](char key) {
        for (int i = 0; i < 3; ++i) {
            auto p = rows[i].find(key);
            if (p != std::string_view::npos) return std::pair<float,int>{float(p) + i * 0.38f, i};
        }
        return std::pair<float,int>{-10, -10};
    };
    auto x = position(a), y = position(b);
    return std::abs(x.first - y.first) <= 1.15f && std::abs(x.second - y.second) <= 1 ? 3.5f : 6.f;
}

struct Edge { int reading, end; float penalty, estimate; };
struct Hypothesis {
    float cost; sime::Scorer::Pos pos; int edits, start, parent, reading;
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
    const int maxEdits = length >= 8 ? 2 : 1;
    constexpr int Beam = 10, SpanLimit = 14;
    std::vector<std::vector<Hypothesis>> beam(length + 1);
    auto pos = scorer.StartPos();
    for (auto id : context) { sime::Scorer::Pos next{}; scorer.ScoreMove(pos, id, next); scorer.Back(next); pos = next; }
    beam[0].push_back({0, pos, 0, -1, -1, -1});
    for (int start = 0; start < length; ++start) {
        if (beam[start].empty()) continue;
        std::vector<std::vector<Edge>> edges(length + 1);
        auto walk = [&](auto&& self, int node, int at, float penalty) -> void {
            if (at > start && node && (penalty == 0 || at - start >= 2)) {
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
                    group.insert(where, {r, at, penalty, estimate});
                    if (group.size() > SpanLimit) group.pop_back();
                }
            }
            if (at < length) {
                if (int exact = index.child(node, input[at])) self(self, exact, at + 1, penalty);
            }
            if (penalty != 0 || at < fixed) return;
            if (at + 1 < length && input[at] != input[at + 1]) {
                int a = index.child(node, input[at + 1]);
                if (a) if (int b = index.child(a, input[at])) self(self, b, at + 2, 2.1f);
            }
            if (at < length) {
                bool duplicate = (at > start && input[at - 1] == input[at]) || (at + 1 < length && input[at + 1] == input[at]);
                self(self, node, at + 1, duplicate ? 1.9f : 4.3f);
            }
            for (int n = index.nodes[node].child; n; n = index.nodes[n].sibling) {
                char key = index.nodes[n].key;
                self(self, n, at, 4.1f);
                if (at < length && key != input[at]) self(self, n, at + 1, replacement(key, input[at], numeric));
            }
        };
        walk(walk, 0, start, 0);
        for (int end = start + 1; end <= length; ++end) for (const auto& edge : edges[end]) {
            const auto& reading = index.readings[edge.reading];
            auto& out = beam[end];
            for (int p = 0; p < static_cast<int>(beam[start].size()); ++p) {
                const auto& previous = beam[start][p];
                int edits = previous.edits + (edge.penalty != 0);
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
                out.insert(where, {cost, next, edits, start, p, edge.reading});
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
        result.push_back(std::move(c));
    }
    std::stable_sort(result.begin(), result.end(), [](const auto& a, const auto& b) { return a.score > b.score; });
    return result;
}
