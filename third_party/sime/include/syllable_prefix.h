#pragma once

#include "dict.h"
#include "score.h"
#include <string_view>
#include <vector>

namespace sime {

// A trie over whole syllables, with reading strings borrowed from the mapped dictionary.
// A key can stop anywhere within each syllable, including before its normal final.
class SyllablePrefixIndex {
public:
    struct Match {
        TokenID id;
        const char* pieces;
        float penalty;
        float estimate;
    };
    explicit SyllablePrefixIndex(const Dict& dict, const Scorer& scorer);
    std::vector<std::vector<Match>> MatchPrefixes(std::string_view input) const;
    std::vector<Match> MatchCorrectedPrefixes(std::string_view input) const;
    std::vector<Match> MatchFuzzyReadings(std::string_view input) const;

private:
    struct Reading { const char* pieces; TokenID id; float prior; };
    struct Node {
        std::string_view syllable;
        uint32_t first_word, end_word;
        uint32_t first_child = 0, end_child = 0;
    };
    std::vector<Reading> readings_;
    std::vector<Node> nodes_;
    void BuildChildren(uint32_t parent, std::size_t offset);
};

}  // namespace sime
