// SPDX-License-Identifier: Apache-2.0
#pragma once

#include "sime.h"
#include <array>
#include <string_view>

// Whole-word evidence for two or three copies typed in the same composition.
class RepeatedWords {
public:
    explicit RepeatedWords(std::string_view input);
    std::string_view distinctBlockAt(std::size_t offset) const;
    void observe(std::string_view block, sime::TokenID token, const char* reading, float penalty);
    void append(const sime::Sime& engine, sime::Scorer::Pos context, std::vector<sime::DecodeResult>& out) const;

private:
    struct Word {
        sime::TokenID token;
        std::string_view reading;
        std::array<float, 3> costs;
    };
    std::array<std::string_view, 3> blocks_{};
    std::vector<Word> words_;
};
